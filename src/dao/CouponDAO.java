package dao;

import database.DatabaseConnection;
import database.Transaction;
import model.Coupon;
import model.UserCoupon;
import util.I18n;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Database access for coupons, user coupon wallets, post-purchase coupon rewards, and Game Center point purchases.
 */
public class CouponDAO {

    private static final String COUPON_COLS =
            "c.coupon_id, c.coupon_code, c.discount_type, c.discount_value, c.min_order_amount, "
            + "c.points_cost, c.wheel_weight, c.is_active";

    private static final String USER_COUPON_SELECT =
            "SELECT uc.user_coupon_id, uc.user_id, uc.source_order_id, uc.is_used, uc.won_at, uc.used_at, "
            + COUPON_COLS + " FROM user_coupons uc JOIN coupons c ON c.coupon_id = uc.coupon_id ";

    private final Random random = new Random();

    /**
     * Lists unused, active coupons owned by the user.
     */
    public List<UserCoupon> getAvailableUserCoupons(Connection conn, int userId) throws SQLException {
        String sql = USER_COUPON_SELECT
                + "WHERE uc.user_id = ? AND uc.is_used = FALSE AND c.is_active = TRUE ORDER BY uc.user_coupon_id DESC";
        return queryUserCoupons(conn, sql, userId);
    }

    /**
     * Lists all coupons owned by the user (both available and redeemed).
     */
    public List<UserCoupon> getAllUserCoupons(int userId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection()) {
            return queryUserCoupons(c, USER_COUPON_SELECT + "WHERE uc.user_id = ? ORDER BY uc.user_coupon_id DESC", userId);
        }
    }

    /**
     * Lists all coupons (active and inactive) for Admin management.
     */
    public List<Coupon> listAllCoupons() throws SQLException {
        List<Coupon> list = new ArrayList<>();
        String sql = "SELECT " + COUPON_COLS + " FROM coupons c ORDER BY c.coupon_id DESC";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql);
             ResultSet rs = s.executeQuery()) {
            while (rs.next()) list.add(mapCoupon(rs));
        }
        return list;
    }

    /** Creates a new coupon (Admin operation) and returns its generated ID. */
    public int createCoupon(String code, String discountType, java.math.BigDecimal value,
                            java.math.BigDecimal minOrder, int pointsCost) throws SQLException {
        String sql = "INSERT INTO coupons (coupon_code, discount_type, discount_value, min_order_amount, points_cost, wheel_weight, is_active) "
                + "VALUES (?, ?, ?, ?, ?, 10, TRUE)";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            s.setString(1, code);
            s.setString(2, discountType);
            s.setBigDecimal(3, value);
            s.setBigDecimal(4, minOrder);
            s.setInt(5, pointsCost);
            s.executeUpdate();
            try (ResultSet keys = s.getGeneratedKeys()) {
                return keys.next() ? keys.getInt(1) : 0;
            }
        } catch (SQLIntegrityConstraintViolationException e) {
            throw new IllegalArgumentException(I18n.t("admin.coupon.exists"));
        }
    }

    /** Enables or disables a coupon (Admin operation). */
    public boolean setActive(int couponId, boolean active) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("UPDATE coupons SET is_active = ? WHERE coupon_id = ? AND is_active <> ?")) {
            s.setBoolean(1, active);
            s.setInt(2, couponId);
            s.setBoolean(3, active);
            return s.executeUpdate() == 1;
        }
    }

    /** Deletes a newly created coupon (used for Admin Undo); false if a customer already has it. */
    public boolean deleteCoupon(int couponId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("DELETE FROM coupons WHERE coupon_id = ? "
                     + "AND NOT EXISTS (SELECT 1 FROM user_coupons uc WHERE uc.coupon_id = coupons.coupon_id)")) {
            s.setInt(1, couponId);
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Lists active coupons available to buy in the Game Center Coupon Shop.
     */
    public List<Coupon> listShopCoupons() throws SQLException {
        List<Coupon> list = new ArrayList<>();
        String sql = "SELECT " + COUPON_COLS + " FROM coupons c WHERE c.is_active = TRUE ORDER BY c.points_cost ASC LIMIT 12";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql);
             ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                list.add(mapCoupon(rs));
            }
        }
        return list;
    }

    /**
     * Locks a user's usable coupon inside a checkout transaction.
     */
    public UserCoupon getAndLockUserCoupon(Connection conn, int userId, int userCouponId) throws SQLException {
        String sql = USER_COUPON_SELECT
                + "WHERE uc.user_coupon_id = ? AND uc.user_id = ? AND uc.is_used = FALSE AND c.is_active = TRUE FOR UPDATE";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setInt(1, userCouponId);
            s.setInt(2, userId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? mapUserCoupon(rs) : null;
            }
        }
    }

    /**
     * Marks a user coupon as redeemed inside a checkout transaction.
     */
    public boolean markCouponAsUsedAtomically(Connection conn, int userCouponId, int userId) throws SQLException {
        String sql = "UPDATE user_coupons SET is_used = TRUE, used_at = NOW() "
                + "WHERE user_coupon_id = ? AND user_id = ? AND is_used = FALSE";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setInt(1, userCouponId);
            s.setInt(2, userId);
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Awards one weighted random coupon upon completing an order (every completed purchase grants 1 coupon).
     */
    public Coupon awardPurchaseCouponInTx(Connection conn, int userId, int orderId) throws SQLException {
        List<Coupon> pool = new ArrayList<>();
        String sql = "SELECT " + COUPON_COLS + " FROM coupons c WHERE c.is_active = TRUE AND c.wheel_weight > 0";
        try (PreparedStatement s = conn.prepareStatement(sql);
             ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                pool.add(mapCoupon(rs));
            }
        }
        if (pool.isEmpty()) return null;

        int totalWeight = pool.stream().mapToInt(Coupon::getWheelWeight).sum();
        int pick = random.nextInt(Math.max(1, totalWeight));
        Coupon chosen = pool.get(0);
        for (Coupon c : pool) {
            pick -= c.getWheelWeight();
            if (pick < 0) {
                chosen = c;
                break;
            }
        }

        addGiftCoupon(conn, userId, chosen.getCouponId(), orderId);
        return chosen;
    }

    /** Gives the user the gift coupon of an order. */
    public void addGiftCoupon(Connection conn, int userId, int couponId, int orderId) throws SQLException {
        String sql = "INSERT INTO user_coupons (user_id, coupon_id, source_order_id, is_used) VALUES (?, ?, ?, FALSE)";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setInt(1, userId);
            s.setInt(2, couponId);
            s.setInt(3, orderId);
            s.executeUpdate();
        }
    }

    /** @return coupon ID that was won with an order, or null if the order has no gift coupon */
    public Integer findGiftCoupon(Connection conn, int userId, int orderId) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement("SELECT coupon_id FROM user_coupons WHERE source_order_id = ? AND user_id = ?")) {
            s.setInt(1, orderId);
            s.setInt(2, userId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getInt(1) : null;
            }
        }
    }

    /**
     * Spends Game Center points to purchase a coupon atomically and returns the new {@code user_coupon_id}.
     */
    public int buyCouponWithPoints(int userId, Coupon coupon) throws SQLException {
        return Transaction.get(c -> {
            new UserDAO().lockActive(c, userId);
            String deduct = "UPDATE users SET game_points = game_points - ? WHERE user_id = ? AND game_points >= ?";
            try (PreparedStatement s = c.prepareStatement(deduct)) {
                s.setInt(1, coupon.getPointsCost());
                s.setInt(2, userId);
                s.setInt(3, coupon.getPointsCost());
                if (s.executeUpdate() != 1) throw new IllegalStateException(I18n.t("err.points"));
            }
            // The admin may have switched the coupon off while the page was open; then nothing is inserted.
            String ins = "INSERT INTO user_coupons (user_id, coupon_id, is_used) "
                    + "SELECT ?, coupon_id, FALSE FROM coupons WHERE coupon_id = ? AND is_active = TRUE";
            try (PreparedStatement s = c.prepareStatement(ins, Statement.RETURN_GENERATED_KEYS)) {
                s.setInt(1, userId);
                s.setInt(2, coupon.getCouponId());
                if (s.executeUpdate() != 1) throw new IllegalStateException(I18n.t("err.coupon"));
                try (ResultSet keys = s.getGeneratedKeys()) {
                    keys.next();
                    return keys.getInt(1);
                }
            }
        });
    }

    /**
     * Undoes a Game Center coupon purchase if the coupon has not yet been used.
     */
    public void undoBuyCoupon(int userId, int userCouponId, int pointsRefund) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement s = c.prepareStatement(
                        "DELETE FROM user_coupons WHERE user_coupon_id = ? AND user_id = ? AND is_used = FALSE")) {
                    s.setInt(1, userCouponId);
                    s.setInt(2, userId);
                    if (s.executeUpdate() != 1) {
                        throw new IllegalStateException(I18n.t("err.coupon.spent"));
                    }
                }
                try (PreparedStatement s = c.prepareStatement(
                        "UPDATE users SET game_points = game_points + ? WHERE user_id = ?")) {
                    s.setInt(1, pointsRefund);
                    s.setInt(2, userId);
                    s.executeUpdate();
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    private List<UserCoupon> queryUserCoupons(Connection conn, String sql, int userId) throws SQLException {
        List<UserCoupon> list = new ArrayList<>();
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    list.add(mapUserCoupon(rs));
                }
            }
        }
        return list;
    }

    static Coupon mapCoupon(ResultSet rs) throws SQLException {
        Coupon c = new Coupon();
        c.setCouponId(rs.getInt("coupon_id"));
        c.setCode(rs.getString("coupon_code"));
        c.setDiscountType(rs.getString("discount_type"));
        c.setDiscountValue(rs.getBigDecimal("discount_value"));
        c.setMinOrderAmount(rs.getBigDecimal("min_order_amount"));
        c.setPointsCost(rs.getInt("points_cost"));
        c.setWheelWeight(rs.getInt("wheel_weight"));
        c.setActive(rs.getBoolean("is_active"));
        return c;
    }

    private UserCoupon mapUserCoupon(ResultSet rs) throws SQLException {
        UserCoupon uc = new UserCoupon();
        uc.setUserCouponId(rs.getInt("user_coupon_id"));
        uc.setUserId(rs.getInt("user_id"));
        uc.setCouponId(rs.getInt("coupon_id"));
        int src = rs.getInt("source_order_id");
        if (!rs.wasNull()) uc.setSourceOrderId(src);
        uc.setUsed(rs.getBoolean("is_used"));
        Timestamp won = rs.getTimestamp("won_at");
        if (won != null) uc.setAssignedAt(won.toLocalDateTime());
        Timestamp used = rs.getTimestamp("used_at");
        if (used != null) uc.setUsedAt(used.toLocalDateTime());
        uc.setCouponDetails(mapCoupon(rs));
        return uc;
    }

    /** Gives back a coupon that was used in a cancelled order. */
    public void markCouponAsUnused(Connection conn, int userCouponId, int userId) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement("UPDATE user_coupons SET is_used = FALSE, used_at = NULL WHERE user_coupon_id = ? AND user_id = ?")) {
            s.setInt(1, userCouponId);
            s.setInt(2, userId);
            s.executeUpdate();
        }
    }

    /** Takes back the unused gift coupon of an order; false if it has already been spent. */
    public boolean removeGiftCoupon(Connection conn, int userId, int orderId) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement("DELETE FROM user_coupons WHERE source_order_id = ? AND user_id = ? AND is_used = FALSE")) {
            s.setInt(1, orderId);
            s.setInt(2, userId);
            return s.executeUpdate() == 1;
        }
    }
}
