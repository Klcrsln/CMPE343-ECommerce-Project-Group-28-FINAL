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

    /**
     * Lists active (non-cancelled) orders assigned to a specific Carrier.
     */
    public List<Order> listCarrierOrders(int carrierId) throws SQLException {
        return loadOrdersWithItems(ORDERS_SELECT
                + "WHERE o.carrier_id = ? AND o.cancelled_at IS NULL ORDER BY o.status ASC, o.order_id DESC", carrierId);
    }

    /**
     * Gives a waiting order to the first carrier who accepts it; the {@code WHERE} clause makes this atomic.
     *
     * @param carrierId signed-in carrier
     * @param orderId   waiting order
     * @return {@code false} if another carrier was faster or the order was cancelled
     * @throws SQLException if the update fails
     */
    public boolean acceptOrderFromPool(int carrierId, int orderId) throws SQLException {
        String sql = "UPDATE orders SET carrier_id = ? "
                + "WHERE order_id = ? AND carrier_id IS NULL AND cancelled_at IS NULL AND status = 'PENDING'";
        return Transaction.get(c -> {
            new UserDAO().lockActive(c, carrierId);
            try (PreparedStatement s = c.prepareStatement(sql)) {
                s.setInt(1, carrierId);
                s.setInt(2, orderId);
                return s.executeUpdate() == 1;
            }
        });
    }

    /**
     * Returns an accepted order to the shared pool (Carrier Undo). Works only before the first status update.
     *
     * @param carrierId signed-in carrier
     * @param orderId   accepted order
     * @return {@code true} if the order is in the pool again
     * @throws SQLException if the update fails
     */
    public boolean releaseOrderToPool(int carrierId, int orderId) throws SQLException {
        new UserDAO().requireActive(carrierId);
        String sql = "UPDATE orders SET carrier_id = NULL WHERE order_id = ? AND carrier_id = ? AND status = 'PENDING' "
                + "AND cancelled_at IS NULL";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, orderId);
            s.setInt(2, carrierId);
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Moves an assigned order from one delivery status to another.
     * Reaching {@code DELIVERED} credits each seller's wallet; undoing {@code DELIVERED} reverses that payout.
     */
    public boolean updateCarrierOrderStatus(int carrierId, int orderId, OrderStatus from, OrderStatus to, String note)
            throws SQLException {
        String sql = "UPDATE orders SET status = ?, delivery_note = ? WHERE order_id = ? AND carrier_id = ? AND status = ? AND cancelled_at IS NULL";
        return Transaction.get(c -> {
            new UserDAO().lockActive(c, carrierId);
            try (PreparedStatement s = c.prepareStatement(sql)) {
                s.setString(1, to.name());
                s.setString(2, cleanNote(note));
                s.setInt(3, orderId);
                s.setInt(4, carrierId);
                s.setString(5, from.name());
                if (s.executeUpdate() != 1) return false;
            }
            if (to == OrderStatus.DELIVERED && from != OrderStatus.DELIVERED) {
                settleSellerPayouts(c, orderId, true);
            } else if (from == OrderStatus.DELIVERED && to != OrderStatus.DELIVERED) {
                settleSellerPayouts(c, orderId, false);
            }
            return true;
        });
    }

    /**
     * Credits or takes back the share of each seller when an order is delivered, undone or returned.
     * Discounts are shared in proportion, so the sellers never receive more than the customer has paid.
     * A seller who has already spent the money of a returned order gets a negative balance.
     */
    private void settleSellerPayouts(Connection c, int orderId, boolean credit) throws SQLException {
        String sumSql = "SELECT p.seller_id, "
                + "ROUND(SUM(oi.line_total) * (o.grand_total - o.shipping_fee) / (o.subtotal + o.vat_total), 2) AS payout "
                + "FROM order_items oi JOIN orders o ON o.order_id = oi.order_id JOIN products p ON p.product_id = oi.product_id "
                + "WHERE oi.order_id = ? GROUP BY p.seller_id, o.order_id ORDER BY p.seller_id";
        WalletCardDAO walletDAO = new WalletCardDAO();
        try (PreparedStatement s = c.prepareStatement(sumSql)) {
            s.setInt(1, orderId);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    int sellerId = rs.getInt("seller_id");
                    BigDecimal payout = rs.getBigDecimal("payout");
                    if (payout == null || payout.signum() <= 0) continue;
                    if (credit) {
                        try (PreparedStatement u = c.prepareStatement(
                                "UPDATE users SET wallet_balance = wallet_balance + ? WHERE user_id = ?")) {
                            u.setBigDecimal(1, payout);
                            u.setInt(2, sellerId);
                            u.executeUpdate();
                        }
                        walletDAO.insertWalletTx(c, sellerId, "TOPUP", payout, I18n.t("tx.payout", orderId));
                    } else {
                        try (PreparedStatement u = c.prepareStatement(
                                "UPDATE users SET wallet_balance = wallet_balance - ? WHERE user_id = ?")) {
                            u.setBigDecimal(1, payout);
                            u.setInt(2, sellerId);
                            u.executeUpdate();
                        }
                        walletDAO.insertWalletTx(c, sellerId, "PAYMENT", payout, I18n.t("tx.payout.undo", orderId));
                    }
                }
            }
        }
    }

    /** Cancels an undelivered order returned by the carrier so the buyer can be refunded. */
    public boolean returnUndeliveredOrder(Connection conn, int carrierId, int orderId) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement(
                "UPDATE orders SET cancelled_at = NOW() WHERE order_id = ? AND carrier_id = ? "
                        + "AND status = 'UNDELIVERED' AND cancelled_at IS NULL")) {
            s.setInt(1, orderId);
            s.setInt(2, carrierId);
            return s.executeUpdate() == 1;
        }
    }

    /** Undoes a carrier's return of an undelivered order. */
    public boolean restoreUndeliveredReturn(Connection conn, int carrierId, int orderId) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement(
                "UPDATE orders SET cancelled_at = NULL WHERE order_id = ? AND carrier_id = ? "
                        + "AND status = 'UNDELIVERED' AND cancelled_at IS NOT NULL")) {
            s.setInt(1, orderId);
            s.setInt(2, carrierId);
            return s.executeUpdate() == 1;
        }
    }

    private List<Order> loadOrdersWithItems(String sql, Integer param) throws SQLException {
        Map<Integer, Order> map = new LinkedHashMap<>();
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            if (param != null) s.setInt(1, param);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    Order o = new Order();
                    o.setOrderId(rs.getInt("order_id"));
                    o.setUserId(rs.getInt("user_id"));
                    o.setBuyerName(rs.getString("buyer_name"));
                    int cid = rs.getInt("carrier_id");
                    if (!rs.wasNull()) o.setCarrierId(cid);
                    o.setCarrierName(rs.getString("carrier_name"));
                    o.setSubtotalAmount(rs.getBigDecimal("subtotal"));
                    o.setVatAmount(rs.getBigDecimal("vat_total"));
                    o.setShippingFee(rs.getBigDecimal("shipping_fee"));
                    o.setCouponDiscount(rs.getBigDecimal("coupon_discount"));
                    o.setCampaignDiscount(rs.getBigDecimal("campaign_discount"));
                    o.setLoyaltyDiscount(rs.getBigDecimal("loyalty_discount"));
                    o.setTotalAmount(rs.getBigDecimal("grand_total"));
                    o.setDeliveryAddress(rs.getString("delivery_address"));
                    o.setDeliveryNote(rs.getString("delivery_note"));
                    o.setPaymentMethod(rs.getString("payment_method"));
                    o.setUserCouponId((Integer) rs.getObject("user_coupon_id"));
                    o.setCardId((Integer) rs.getObject("card_id"));
                    if (rs.getTimestamp("cancelled_at") != null) {
                        o.setCancelledAt(rs.getTimestamp("cancelled_at").toLocalDateTime());
                    }
                    o.setStatus(OrderStatus.valueOf(rs.getString("status")));
                    o.setInvoiceNumber(rs.getString("invoice_number"));
                    o.setInvoiceClob(rs.getString("invoice_clob"));
                    if (rs.getTimestamp("created_at") != null) {
                        o.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
                    }
                    map.put(o.getOrderId(), o);
                }
            }
            if (!map.isEmpty()) {
                String itemSql = "SELECT oi.*, u.user_id AS seller_id, CONCAT(u.name, ' ', u.surname) AS seller_name, "
                        + "IF(p.name = oi.product_name, p.name_en, '') AS name_en FROM order_items oi "
                        + "JOIN products p ON p.product_id = oi.product_id JOIN users u ON u.user_id = p.seller_id "
                        + "WHERE oi.order_id = ? ORDER BY oi.order_item_id ASC";
                try (PreparedStatement is = c.prepareStatement(itemSql)) {
                    for (Order o : map.values()) {
                        is.setInt(1, o.getOrderId());
                        try (ResultSet irs = is.executeQuery()) {
                            while (irs.next()) {
                                OrderItem oi = new OrderItem();
                                oi.setOrderItemId(irs.getInt("order_item_id"));
                                oi.setOrderId(o.getOrderId());
                                oi.setProductId(irs.getInt("product_id"));
                                oi.setProductNameSnapshot(irs.getString("product_name"));
                                oi.setProductNameEn(irs.getString("name_en"));
                                oi.setSelectedSize(irs.getString("selected_size"));
                                oi.setSellerId(irs.getInt("seller_id"));
                                oi.setSellerName(irs.getString("seller_name"));
                                oi.setQuantity(irs.getInt("quantity"));
                                oi.setUnitPriceSnapshot(irs.getBigDecimal("unit_price"));
                                oi.setVatRateSnapshot(irs.getBigDecimal("vat_rate"));
                                oi.setLineTotal(irs.getBigDecimal("line_total"));
                                o.getItems().add(oi);
                            }
                        }
                    }
                }
            }
        }
        return new ArrayList<>(map.values());
    }

    /** Deletes an order that no carrier has taken yet; its items and invoice are deleted with it. */
    public boolean deleteWaitingOrder(Connection conn, int orderId, int userId) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement("DELETE FROM orders WHERE order_id = ? AND user_id = ? AND status = 'PENDING' AND carrier_id IS NULL AND cancelled_at IS NULL")) {
            s.setInt(1, orderId);
            s.setInt(2, userId);
            return s.executeUpdate() == 1;
        }
    }

    /** Marks an order as cancelled if it has not shipped yet; the order stays in the history. */
    public boolean cancelOrder(Connection conn, int orderId, int userId) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement(
                "UPDATE orders SET cancelled_at = NOW() WHERE order_id = ? AND user_id = ? "
                        + "AND carrier_id IS NULL AND cancelled_at IS NULL AND status IN ('PENDING', 'PREPARING')")) {
            s.setInt(1, orderId);
            s.setInt(2, userId);
            return s.executeUpdate() == 1;
        }
    }

    /** Makes a cancelled order active again (undo). */
    public boolean restoreOrder(Connection conn, int orderId, int userId) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement("UPDATE orders SET cancelled_at = NULL WHERE order_id = ? AND user_id = ? "
                + "AND cancelled_at IS NOT NULL AND carrier_id IS NULL AND status IN ('PENDING', 'PREPARING')")) {
            s.setInt(1, orderId);
            s.setInt(2, userId);
            return s.executeUpdate() == 1;
        }
    }

    /** @return current delivery address; the order cannot change until the transaction ends */
    public String lockAddress(Connection conn, int orderId) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement("SELECT delivery_address FROM orders WHERE order_id = ? FOR UPDATE")) {
            s.setInt(1, orderId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    /**
     * Changes the delivery address if unshipped or undelivered.
     *
     * @param note delivery note of an undelivered order: null clears the outdated one, undo brings the old one back
     */
    public boolean updateAddress(Connection conn, int orderId, int userId, String address, String note) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement(
                "UPDATE orders SET delivery_address = ?, "
                        + "delivery_note = CASE WHEN status = 'UNDELIVERED' THEN ? ELSE delivery_note END "
                        + "WHERE order_id = ? AND user_id = ? "
                        + "AND cancelled_at IS NULL AND (carrier_id IS NULL OR status = 'UNDELIVERED')")) {
            s.setString(1, address);
            s.setString(2, note);
            s.setInt(3, orderId);
            s.setInt(4, userId);
            return s.executeUpdate() == 1;
        }
    }

    /** Writes the new delivery address into the stored invoice text (CLOB) as well. */
    public void updateInvoiceAddress(Connection conn, int orderId, String oldAddress, String newAddress) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement("UPDATE invoices SET invoice_clob = REPLACE(invoice_clob, ?, ?) WHERE order_id = ?")) {
            // The title keeps a customer name that equals the address as it is.
            s.setString(1, PdfInvoiceGenerator.ADDRESS_TITLE + oldAddress);
            s.setString(2, PdfInvoiceGenerator.ADDRESS_TITLE + newAddress);
            s.setInt(3, orderId);
            s.executeUpdate();
        }
    }

    /** Puts the products of a cancelled order back into stock, clothing into its size. */
    public void incrementStock(Connection conn, int productId, String size, int quantity) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement("UPDATE products SET stock = stock + ? WHERE product_id = ?")) {
            s.setInt(1, quantity);
            s.setInt(2, productId);
            s.executeUpdate();
        }
        try (PreparedStatement s = conn.prepareStatement("UPDATE product_sizes SET stock = stock + ? WHERE product_id = ? AND size = ?")) {
            s.setInt(1, quantity);
            s.setInt(2, productId);
            s.setString(3, size);
            s.executeUpdate();
        }
    }


    /** @return trimmed note cut to the column size, or {@code null} if it is empty */
    private static String cleanNote(String note) {
        if (note == null || note.isBlank()) return null;
        String text = note.trim();
        return text.length() > 300 ? text.substring(0, 300) : text;
    }
}
