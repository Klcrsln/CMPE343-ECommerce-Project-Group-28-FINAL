package dao;

import database.DatabaseConnection;
import database.Transaction;
import model.Order;
import model.OrderItem;
import model.OrderStatus;
import util.I18n;
import util.PdfInvoiceGenerator;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Database access for Orders, 4-step Carrier delivery pool lifecycle, Seller sales, and CLOB invoices.
 */
public class OrderDAO {

    private static final String ORDERS_SELECT =
            "SELECT DISTINCT o.*, CONCAT(u.name, ' ', u.surname) AS buyer_name, "
            + "CONCAT(cr.name, ' ', cr.surname) AS carrier_name, i.invoice_number, i.invoice_clob "
            + "FROM orders o "
            + "JOIN users u ON u.user_id = o.user_id "
            + "LEFT JOIN users cr ON cr.user_id = o.carrier_id "
            + "LEFT JOIN invoices i ON i.order_id = o.order_id ";

    /**
     * Returns total historical spending of a user across completed orders (for Loyalty Level calculation).
     */
    public BigDecimal getUserLifetimeSpend(int userId) throws SQLException {
        String sql = "SELECT COALESCE(SUM(grand_total), 0) FROM orders WHERE user_id = ? AND cancelled_at IS NULL AND status = 'DELIVERED'";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getBigDecimal(1) : BigDecimal.ZERO;
            }
        }
    }

    /**
     * Locks a user row during checkout.
     */
    public void lockUser(Connection conn, int userId) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement("SELECT user_id FROM users WHERE user_id = ? FOR UPDATE")) {
            s.setInt(1, userId);
            s.executeQuery().close();
        }
    }

    /**
     * Inserts an order row with initial status {@code PENDING} (ready for the Carrier shared pool).
     */
    public int insertOrder(Connection conn, Order order) throws SQLException {
        String sql = "INSERT INTO orders (user_id, user_coupon_id, campaign_id, subtotal, vat_total, "
                + "shipping_fee, coupon_discount, campaign_discount, loyalty_discount, grand_total, "
                + "delivery_address, payment_method, card_id, status) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING')";
        try (PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setInt(1, order.getUserId());
            if (order.getUserCouponId() != null) stmt.setInt(2, order.getUserCouponId());
            else stmt.setNull(2, Types.INTEGER);
            if (order.getCampaignId() != null) stmt.setInt(3, order.getCampaignId());
            else stmt.setNull(3, Types.INTEGER);
            stmt.setBigDecimal(4, order.getSubtotalAmount());
            stmt.setBigDecimal(5, order.getVatAmount());
            stmt.setBigDecimal(6, order.getShippingFee());
            stmt.setBigDecimal(7, order.getCouponDiscount());
            stmt.setBigDecimal(8, order.getCampaignDiscount());
            stmt.setBigDecimal(9, order.getLoyaltyDiscount());
            stmt.setBigDecimal(10, order.getTotalAmount());
            stmt.setString(11, order.getDeliveryAddress());
            stmt.setString(12, order.getPaymentMethod());
            stmt.setObject(13, order.getCardId(), Types.INTEGER);
            stmt.executeUpdate();
            try (ResultSet keys = stmt.getGeneratedKeys()) {
                if (keys.next()) return keys.getInt(1);
                throw new SQLException("Order ID could not be generated.");
            }
        }
    }

    /**
     * Inserts order line items in a batch together with the chosen clothing size.
     */
    public void insertOrderItems(Connection conn, int orderId, List<OrderItem> items) throws SQLException {
        String sql = "INSERT INTO order_items (order_id, product_id, product_name, selected_size, quantity, unit_price, vat_rate, line_total) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (OrderItem item : items) {
                int i = 1;
                stmt.setInt(i++, orderId);
                stmt.setInt(i++, item.getProductId());
                stmt.setString(i++, item.getProductNameSnapshot());
                stmt.setString(i++, item.getSelectedSize());
                stmt.setInt(i++, item.getQuantity());
                stmt.setBigDecimal(i++, item.getUnitPriceSnapshot());
                stmt.setBigDecimal(i++, item.getVatRateSnapshot());
                stmt.setBigDecimal(i, item.getLineTotal());
                stmt.addBatch();
            }
            stmt.executeBatch();
        }
    }

    /**
     * Stores the generated Turkish invoice text in {@code invoices.invoice_clob} as a CLOB ({@code LONGTEXT}).
     */
    public void insertInvoiceClob(Connection conn, int orderId, int userId, String invoiceNo, String clobText) throws SQLException {
        String sql = "INSERT INTO invoices (order_id, user_id, invoice_number, invoice_clob) VALUES (?, ?, ?, ?)";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setInt(1, orderId);
            s.setInt(2, userId);
            s.setString(3, invoiceNo);
            s.setCharacterStream(4, new java.io.StringReader(clobText), clobText.length());
            s.executeUpdate();
        }
    }

    /**
     * Takes sold items out of the stock of a product and, for clothing, of the chosen size.
     *
     * @param size chosen size, empty or null for products without sizes
     * @return {@code false} if the stock is not enough; the caller then rolls everything back
     */
    public boolean decrementStock(Connection conn, int productId, String size, int quantity) throws SQLException {
        String sql = "UPDATE products SET stock = stock - ? WHERE product_id = ? AND is_active = TRUE AND stock >= ?";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setInt(1, quantity);
            s.setInt(2, productId);
            s.setInt(3, quantity);
            if (s.executeUpdate() != 1) return false;
        }
        if (size == null || size.isEmpty()) return true;
        sql = "UPDATE product_sizes SET stock = stock - ? WHERE product_id = ? AND size = ? AND stock >= ?";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setInt(1, quantity);
            s.setInt(2, productId);
            s.setString(3, size);
            s.setInt(4, quantity);
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Lists a customer's orders with line items and CLOB invoice data, newest first.
     */
    public List<Order> listOrdersByUser(int userId) throws SQLException {
        return loadOrdersWithItems(ORDERS_SELECT + "WHERE o.user_id = ? ORDER BY o.order_id DESC", userId);
    }

    /**
     * Lists unassigned orders waiting in the shared delivery pool ({@code carrier_id IS NULL}).
     */
    public List<Order> listSharedPoolOrders() throws SQLException {
        return loadOrdersWithItems(ORDERS_SELECT
                + "WHERE o.carrier_id IS NULL AND o.cancelled_at IS NULL AND o.status = 'PENDING' ORDER BY o.order_id ASC", null);
    }

    /** Lists all system orders for Admin management, newest first. */
    public List<Order> listAllOrders() throws SQLException {
        return loadOrdersWithItems(ORDERS_SELECT + "ORDER BY o.order_id DESC", null);
    }

    /**
     * Gives an unfinished order to a carrier, or back to the shared pool.
     *
     * @param from   carrier the admin has seen, null if the order was waiting in the pool
     * @param to     new carrier, null to return the order to the pool
     * @param status status the admin has seen; nothing changes if the order has moved on meanwhile
     */
    public boolean adminAssignCarrier(int orderId, Integer from, Integer to, OrderStatus status) throws SQLException {
        String sql = "UPDATE orders SET carrier_id = ? WHERE order_id = ? AND carrier_id <=> ? AND status = ? "
                + "AND cancelled_at IS NULL AND status NOT IN ('DELIVERED', 'REJECTED')";
        return Transaction.get(c -> {
            if (to != null) new UserDAO().lockActive(c, to);
            try (PreparedStatement s = c.prepareStatement(sql)) {
                s.setObject(1, to, Types.INTEGER);
                s.setInt(2, orderId);
                s.setObject(3, from, Types.INTEGER);
                s.setString(4, status.name());
                return s.executeUpdate() == 1;
            }
        });
    }

    /** Marks a delivered order as returned by the buyer and reverses seller payouts inside the same transaction. */
    public boolean returnDeliveredOrder(Connection conn, int orderId, int userId, String reason) throws SQLException {
        String sql = "UPDATE orders SET cancelled_at = NOW(), delivery_note = ? "
                + "WHERE order_id = ? AND user_id = ? AND status = 'DELIVERED' AND cancelled_at IS NULL";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setString(1, cleanNote(reason));
            s.setInt(2, orderId);
            s.setInt(3, userId);
            if (s.executeUpdate() != 1) return false;
        }
        settleSellerPayouts(conn, orderId, false);
        return true;
    }

    /** Undoes a post-delivery return and re-credits seller payouts. */
    public boolean restoreDeliveredReturn(Connection conn, int orderId, int userId) throws SQLException {
        String sql = "UPDATE orders SET cancelled_at = NULL, delivery_note = NULL "
                + "WHERE order_id = ? AND user_id = ? AND status = 'DELIVERED' AND cancelled_at IS NOT NULL";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setInt(1, orderId);
            s.setInt(2, userId);
            if (s.executeUpdate() != 1) return false;
        }
        settleSellerPayouts(conn, orderId, true);
        return true;
    }

    /** Admin cancels any unfinished active order so it can be refunded. */
    public boolean adminCancelOrder(Connection conn, int orderId, String note) throws SQLException {
        String sql = "UPDATE orders SET cancelled_at = NOW(), delivery_note = ? "
                + "WHERE order_id = ? AND cancelled_at IS NULL AND status NOT IN ('DELIVERED', 'REJECTED')";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setString(1, cleanNote(note));
            s.setInt(2, orderId);
            return s.executeUpdate() == 1;
        }
    }

    /** Undoes an admin cancellation; {@code oldNote} is the delivery note the order had before. */
    public boolean restoreAdminCancel(Connection conn, int orderId, String oldNote) throws SQLException {
        String sql = "UPDATE orders SET cancelled_at = NULL, delivery_note = ? "
                + "WHERE order_id = ? AND cancelled_at IS NOT NULL AND status NOT IN ('DELIVERED', 'REJECTED')";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setString(1, oldNote);
            s.setInt(2, orderId);
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Lists orders containing products sold by {@code sellerId}, newest first.
     */
    public List<Order> listSellerOrders(int sellerId) throws SQLException {
        return loadOrdersWithItems(ORDERS_SELECT
                + "JOIN order_items oi ON oi.order_id = o.order_id JOIN products p ON p.product_id = oi.product_id "
                + "WHERE p.seller_id = ? ORDER BY o.order_id DESC", sellerId);
    }

    /**
     * Checks whether every product of an order belongs to one seller, so that no seller decides about others' items.
     *
     * @param conn     open transaction
     * @param orderId  order to check
     * @param sellerId signed-in seller
     * @return {@code true} if the seller owns all items of the order
     * @throws SQLException if the query fails
     */
    public boolean ownsWholeOrder(Connection conn, int orderId, int sellerId) throws SQLException {
        String sql = "SELECT COUNT(*) > 0 AND SUM(p.seller_id <> ?) = 0 FROM order_items oi "
                + "JOIN products p ON p.product_id = oi.product_id WHERE oi.order_id = ?";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setInt(1, sellerId);
            s.setInt(2, orderId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        }
    }

    /**
     * Marks an order that no carrier has accepted yet as rejected by the seller, inside a refund transaction.
     *
     * @param conn    open transaction
     * @param orderId order to reject
     * @param reason  note for the customer, may be empty
     * @return {@code true} if the order was still waiting
     * @throws SQLException if the update fails
     */
    public boolean rejectOrder(Connection conn, int orderId, String reason) throws SQLException {
        String sql = "UPDATE orders SET status = 'REJECTED', delivery_note = ? "
                + "WHERE order_id = ? AND cancelled_at IS NULL AND carrier_id IS NULL AND status = 'PENDING'";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setString(1, cleanNote(reason));
            s.setInt(2, orderId);
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Puts a rejected order back into the shared pool (Undo).
     *
     * @param conn    open transaction
     * @param orderId rejected order
     * @return {@code true} if the order was restored
     * @throws SQLException if the update fails
     */
    public boolean restoreRejectedOrder(Connection conn, int orderId) throws SQLException {
        String sql = "UPDATE orders SET status = 'PENDING', delivery_note = NULL WHERE order_id = ? AND status = 'REJECTED'";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setInt(1, orderId);
            return s.executeUpdate() == 1;
        }
    }
}
