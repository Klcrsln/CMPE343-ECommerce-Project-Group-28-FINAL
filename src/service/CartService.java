package service;

import dao.CartDAO;
import dao.UserDAO;
import database.DatabaseConnection;
import database.Transaction;
import model.CartItem;

import util.I18n;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Business logic for managing a user's shopping cart and calculating item totals, VAT and shipping fees.
 */
public class CartService {

    private final CartDAO cartDAO = new CartDAO();
    public static final BigDecimal FREE_SHIPPING_THRESHOLD = new BigDecimal("500.00");
    private static final BigDecimal STANDARD_SHIPPING_FEE = new BigDecimal("49.90");

    private void validateIds(int userId, int productId) {
        if (userId <= 0) {
            throw new IllegalArgumentException("Invalid user ID.");
        }
        if (productId <= 0) {
            throw new IllegalArgumentException("Invalid product ID.");
        }
    }

    /**
     * Adds the requested quantity of an active product to the user's cart after checking available stock.
     *
     * @param userId ID of the signed-in user
     * @param productId ID of the product to add
     * @param quantity positive quantity to add
     * @throws Exception if validation fails, stock is insufficient, or a database error occurs
     */
    public void addToCart(int userId, int productId, int quantity) throws Exception {
        addToCart(userId, productId, quantity, null);
    }

    /**
     * Adds the requested quantity (and optional clothing size) of an active product to the user's cart.
     */
    public void addToCart(int userId, int productId, int quantity, String size) throws Exception {
        validateIds(userId, productId);
        if (quantity <= 0) {
            throw new IllegalArgumentException(I18n.t("err.quantity"));
        }
        Transaction.run(conn -> {
            // The cart of a user changes in one window at a time, so the quantity stays within the stock.
            new UserDAO().lockActive(conn, userId);
            int stock = getStock(conn, userId, productId, size);
            int currentInCart = quantityOfSize(conn, userId, productId, size);

            long totalRequested = (long) currentInCart + (long) quantity;
            if (totalRequested > Integer.MAX_VALUE || totalRequested > stock) {
                throw new IllegalStateException(I18n.t("err.stock.left", stock));
            }

            boolean affected = cartDAO.addOrUpdateItem(conn, userId, productId, quantity, size);
            if (!affected) {
                throw new SQLException("Failed to add item to cart.");
            }
        });
    }

    /**
     * Updates the quantity of an item in the cart, or removes it when {@code newQuantity} is zero.
     *
     * @param userId ID of the signed-in user
     * @param productId ID of the product to update
     * @param newQuantity new quantity (0 removes the item)
     * @throws Exception if validation fails, stock is insufficient, or a database error occurs
     */
    public void updateItemQuantity(int userId, int productId, String size, int newQuantity) throws Exception {
        validateIds(userId, productId);

        if (newQuantity < 0) {
            throw new IllegalArgumentException(
                I18n.t("err.quantity")
            );
        }

        Transaction.run(conn -> {
            new UserDAO().lockActive(conn, userId);
            if (!cartDAO.itemExists(conn, userId, productId, size)) {
                throw new IllegalArgumentException(
                    I18n.t("err.notincart")
                );
            }

            if (newQuantity == 0) {
                boolean removed = cartDAO.removeItem(conn, userId, productId, size);
                if (!removed) {
                    throw new SQLException("Failed to remove item from cart.");
                }
                return;
            }

            int stock = getStock(conn, userId, productId, size);
            if (newQuantity > stock) {
                throw new IllegalStateException(
                    I18n.t("err.stock.left", stock)
                );
            }

            boolean updated = cartDAO.updateQuantity(conn, userId, productId, size, newQuantity);
            if (!updated) {
                throw new SQLException("Failed to update cart item quantity.");
            }
        });
    }

    /**
     * Returns all items currently in the user's cart.
     *
     * @param userId ID of the signed-in user
     * @return list of cart items
     * @throws SQLException on database failure
     */
    public List<CartItem> getCartItems(int userId) throws SQLException {
        if (userId <= 0) {
            throw new IllegalArgumentException("Invalid user ID.");
        }
        try (Connection conn = DatabaseConnection.getConnection()) {
            return cartDAO.getCartItemsByUserId(conn, userId);
        }
    }

    /**
     * Adapts the cart to the current stock, because other customers may have bought the same products.
     * Sold-out products are removed, larger quantities are lowered to what is left.
     *
     * @param userId ID of the signed-in user
     * @return one message for every changed product; empty if the cart is fine
     * @throws SQLException on database failure
     */
    public List<String> matchStock(int userId) throws SQLException {
        List<String> messages = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection()) {
            for (CartItem item : cartDAO.listUnavailable(conn, userId)) {
                int kept = item.isActive() ? item.getAvailableStock() : 0;
                if (kept > 0) {
                    cartDAO.updateQuantity(conn, userId, item.getProductId(), item.getSelectedSize(), kept);
                    messages.add(I18n.t("cart.reduced", item.getProductName(), kept));
                } else {
                    cartDAO.removeItem(conn, userId, item.getProductId(), item.getSelectedSize());
                    messages.add(I18n.t("cart.soldout", item.getProductName()));
                }
            }
        }
        return messages;
    }

    /**
     * Calculates the pre-VAT subtotal for a single cart line.
     *
     * @param unitPrice unit price excluding VAT
     * @param quantity item quantity
     * @return line subtotal rounded to 2 decimal places
     */
    public BigDecimal calculateLineSubtotal(BigDecimal unitPrice, int quantity) {
        return unitPrice.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Calculates the VAT amount for a single cart line.
     *
     * @param lineSubtotal line subtotal excluding VAT
     * @param vatRate VAT percentage (e.g. 20.00 for 20%)
     * @return VAT amount rounded to 2 decimal places
     */
    public BigDecimal calculateLineVat(BigDecimal lineSubtotal, BigDecimal vatRate) {
        BigDecimal vatRateDecimal = vatRate.divide(new BigDecimal("100"), 6, RoundingMode.HALF_UP);
        return lineSubtotal.multiply(vatRateDecimal).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Calculates the combined pre-VAT subtotal for all cart items.
     *
     * @param items list of cart items
     * @return total subtotal rounded to 2 decimal places
     */
    public BigDecimal calculateSubtotal(List<CartItem> items) {
        BigDecimal subtotal = BigDecimal.ZERO;
        for (CartItem item : items) {
            if (item.isActive()) {
                subtotal = subtotal.add(calculateLineSubtotal(item.getUnitPrice(), item.getQuantity()));
            }
        }
        return subtotal.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Calculates the combined VAT for all cart items.
     *
     * @param items list of cart items
     * @return total VAT rounded to 2 decimal places
     */
    public BigDecimal calculateTotalVat(List<CartItem> items) {
        BigDecimal totalVat = BigDecimal.ZERO;
        for (CartItem item : items) {
            if (item.isActive()) {
                BigDecimal lineSub = calculateLineSubtotal(item.getUnitPrice(), item.getQuantity());
                totalVat = totalVat.add(calculateLineVat(lineSub, item.getVatRate()));
            }
        }
        return totalVat.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Calculates the shipping fee based on the free-shipping threshold (500.00 TL).
     *
     * @param subtotal cart subtotal excluding VAT
     * @return 0.00 TL if empty or above threshold, otherwise standard shipping fee
     */
    public BigDecimal calculateShippingFee(BigDecimal subtotal) {
        if (subtotal.compareTo(BigDecimal.ZERO) == 0 || subtotal.compareTo(FREE_SHIPPING_THRESHOLD) >= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return STANDARD_SHIPPING_FEE;
    }

    /** @return stock the buyer can order; clothing has its own stock for every size */
    private int getStock(Connection conn, int userId, int productId, String size) throws SQLException {
        String sql = "SELECT IF(p.main_category = 'Clothing', COALESCE(ps.stock, 0), p.stock), p.seller_id FROM products p "
                + "JOIN users u ON u.user_id = p.seller_id "
                + "LEFT JOIN product_sizes ps ON ps.product_id = p.product_id AND ps.size = ? "
                + "WHERE p.product_id = ? AND p.is_active = TRUE AND u.role = 'SELLER' AND u.is_banned = FALSE";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, size);
            stmt.setInt(2, productId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException(I18n.t("err.product.gone"));
                if (rs.getInt(2) == userId) throw new IllegalStateException(I18n.t("err.ownproduct"));
                return rs.getInt(1);
            }
        }
    }

    private int quantityOfSize(Connection conn, int userId, int productId, String size) throws SQLException {
        return cartDAO.lockAndGetCartItemsByUserId(conn, userId).stream()
                .filter(i -> i.getProductId() == productId && i.getSelectedSize().equals(size == null ? "" : size))
                .mapToInt(CartItem::getQuantity).sum();
    }
}
