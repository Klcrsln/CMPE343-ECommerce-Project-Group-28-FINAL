package dao;

import model.CartItem;
import util.I18n;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Database access for shopping cart items including BLOB images and low-stock dynamic pricing thresholds.
 */
public class CartDAO {

    /**
     * Loads all items in a user's shopping cart along with live product attributes.
     */
    public List<CartItem> getCartItemsByUserId(Connection conn, int userId) throws SQLException {
        List<CartItem> items = new ArrayList<>();
        String sql = "SELECT c.user_id, c.product_id, c.quantity, c.selected_size, p.main_category, "
                + "p.name, p.name_en, p.price, p.vat_rate, p.stock, p.stock_threshold, p.image_blob, (p.is_active AND NOT u.is_banned AND u.role = 'SELLER') AS on_sale "
                + "FROM cart_items c JOIN products p ON c.product_id = p.product_id JOIN users u ON u.user_id = p.seller_id "
                + "WHERE c.user_id = ? ORDER BY c.product_id ASC, c.selected_size ASC";

        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, userId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    CartItem item = new CartItem(
                            rs.getInt("user_id"),
                            rs.getInt("product_id"),
                            rs.getInt("quantity")
                    );
                    item.setSelectedSize(rs.getString("selected_size"));
                    item.setMainCategory(rs.getString("main_category"));
                    item.setProductName(I18n.pick(rs.getString("name"), rs.getString("name_en")));
                    item.setBasePrice(rs.getBigDecimal("price"));
                    item.setVatRate(rs.getBigDecimal("vat_rate"));
                    item.setAvailableStock(rs.getInt("stock"));
                    item.setStockThreshold(rs.getInt("stock_threshold"));
                    item.setImageBytes(rs.getBytes("image_blob"));
                    item.setActive(rs.getBoolean("on_sale"));
                    items.add(item);
                }
            }
        }
        return items;
    }

    /** What is left of the size in the cart; products without sizes have only their own stock. */
    private static final String LEFT = "IF(p.main_category = 'Clothing', COALESCE(ps.stock, 0), p.stock)";

    /** Lists the cart items whose size has less stock than the cart needs, or which are not sold any more. */
    public List<CartItem> listUnavailable(Connection conn, int userId) throws SQLException {
        List<CartItem> items = new ArrayList<>();
        String sql = "SELECT c.product_id, c.quantity, c.selected_size, p.name, p.name_en, " + LEFT + " AS stock_left, (p.is_active AND NOT u.is_banned AND u.role = 'SELLER') AS on_sale "
                + "FROM cart_items c JOIN products p ON p.product_id = c.product_id JOIN users u ON u.user_id = p.seller_id "
                + "LEFT JOIN product_sizes ps ON ps.product_id = c.product_id AND ps.size = c.selected_size "
                + "WHERE c.user_id = ? AND (p.is_active = FALSE OR u.is_banned = TRUE OR u.role <> 'SELLER' "
                + "OR c.quantity > " + LEFT + ") "
                + "ORDER BY c.product_id, c.selected_size";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, userId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    CartItem item = new CartItem(userId, rs.getInt("product_id"), rs.getInt("quantity"));
                    item.setSelectedSize(rs.getString("selected_size"));
                    item.setProductName(I18n.pick(rs.getString("name"), rs.getString("name_en")));
                    item.setAvailableStock(rs.getInt("stock_left"));
                    item.setActive(rs.getBoolean("on_sale"));
                    items.add(item);
                }
            }
        }
        return items;
    }

    /**
     * Locks a user's cart rows inside a checkout transaction.
     */
    public List<CartItem> lockAndGetCartItemsByUserId(Connection conn, int userId) throws SQLException {
        List<CartItem> items = new ArrayList<>();
        String sql = "SELECT user_id, product_id, quantity, selected_size "
                + "FROM cart_items WHERE user_id = ? ORDER BY product_id ASC, selected_size ASC FOR UPDATE";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, userId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    CartItem ci = new CartItem(
                            rs.getInt("user_id"),
                            rs.getInt("product_id"),
                            rs.getInt("quantity")
                    );
                    ci.setSelectedSize(rs.getString("selected_size"));
                    items.add(ci);
                }
            }
        }
        return items;
    }

    public boolean itemExists(Connection conn, int userId, int productId, String size) throws SQLException {
        String sql = "SELECT 1 FROM cart_items WHERE user_id = ? AND product_id = ? AND selected_size = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, userId);
            stmt.setInt(2, productId);
            stmt.setString(3, clean(size));
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** Adds items to the cart; every size of a product has its own line. */
    public boolean addOrUpdateItem(Connection conn, int userId, int productId, int quantityToAdd, String size) throws SQLException {
        String sql = "INSERT INTO cart_items (user_id, product_id, quantity, selected_size) VALUES (?, ?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE quantity = quantity + ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, userId);
            stmt.setInt(2, productId);
            stmt.setInt(3, quantityToAdd);
            stmt.setString(4, clean(size));
            stmt.setInt(5, quantityToAdd);
            return stmt.executeUpdate() > 0;
        }
    }

    /** Products without sizes are stored with an empty size. */
    private static String clean(String size) {
        return size == null ? "" : size;
    }

    public boolean updateQuantity(Connection conn, int userId, int productId, String size, int newQuantity) throws SQLException {
        String sql = "UPDATE cart_items SET quantity = ? WHERE user_id = ? AND product_id = ? AND selected_size = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, newQuantity);
            stmt.setInt(2, userId);
            stmt.setInt(3, productId);
            stmt.setString(4, clean(size));
            return stmt.executeUpdate() == 1;
        }
    }

    public boolean removeItem(Connection conn, int userId, int productId, String size) throws SQLException {
        String sql = "DELETE FROM cart_items WHERE user_id = ? AND product_id = ? AND selected_size = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, userId);
            stmt.setInt(2, productId);
            stmt.setString(3, clean(size));
            return stmt.executeUpdate() > 0;
        }
    }

    public boolean clearCart(Connection conn, int userId) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("DELETE FROM cart_items WHERE user_id = ?")) {
            stmt.setInt(1, userId);
            return stmt.executeUpdate() > 0;
        }
    }
}
