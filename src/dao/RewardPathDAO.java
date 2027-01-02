package dao;

import database.DatabaseConnection;
import model.PathLevel;
import util.I18n;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Database operations for the free reward path (a battle pass without a paid tier).
 */
public class RewardPathDAO {

    /**
     * Counts the points a user has earned so far: all game points and one point for every 100 TL spent.
     * Points paid for coupons still count. Orders count once they are delivered: before that they can be
     * cancelled, and the customer would keep the rewards.
     */
    public int getPoints(int userId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection()) {
            return getPoints(c, userId);
        }
    }

    private int getPoints(Connection c, int userId) throws SQLException {
        String sql = "SELECT (SELECT COALESCE(SUM(points_earned), 0) FROM game_scores WHERE user_id = ?) "
                + "+ (SELECT COALESCE(FLOOR(SUM(grand_total) / 100), 0) FROM orders WHERE user_id = ? AND cancelled_at IS NULL AND status = 'DELIVERED')";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            s.setInt(2, userId);
            try (ResultSet rs = s.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    /** Lists all levels in order and marks the ones the user has claimed. */
    public List<PathLevel> listLevels(int userId) throws SQLException {
        List<PathLevel> levels = new ArrayList<>();
        String sql = "SELECT l.level_no, l.points_needed, pc.claim_id IS NOT NULL AS claimed, c.* FROM path_levels l "
                + "JOIN coupons c ON c.coupon_id = l.coupon_id "
                + "LEFT JOIN path_claims pc ON pc.level_no = l.level_no AND pc.user_id = ? ORDER BY l.level_no";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    levels.add(new PathLevel(rs.getInt("level_no"), rs.getInt("points_needed"),
                            CouponDAO.mapCoupon(rs), rs.getBoolean("claimed")));
                }
            }
        }
        return levels;
    }

    /**
     * Gives the user the coupon of a level they have reached.
     *
     * @return ID of the new user coupon, needed for undo
     */
    public int claim(int userId, PathLevel level) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection()) {
            c.setAutoCommit(false);
            try {
                new UserDAO().lockActive(c, userId);
                if (getPoints(c, userId) < level.getPointsNeeded()) throw new IllegalStateException(I18n.t("err.path"));
                // The table allows each level once per user, so IGNORE inserts nothing for a second claim.
                if (update(c, "INSERT IGNORE INTO path_claims (user_id, level_no) VALUES (?, ?)", userId, level.getNumber()) != 1) {
                    throw new IllegalStateException(I18n.t("err.path"));
                }
                int couponId;
                try (PreparedStatement s = c.prepareStatement("INSERT INTO user_coupons (user_id, coupon_id) "
                        + "SELECT ?, coupon_id FROM coupons WHERE coupon_id = ? AND is_active = TRUE", Statement.RETURN_GENERATED_KEYS)) {
                    s.setInt(1, userId);
                    s.setInt(2, level.getCoupon().getCouponId());
                    // A coupon that is switched off could not be used, so the level stays open for later.
                    if (s.executeUpdate() != 1) throw new IllegalStateException(I18n.t("err.coupon"));
                    try (ResultSet keys = s.getGeneratedKeys()) {
                        keys.next();
                        couponId = keys.getInt(1);
                    }
                }
                c.commit();
                return couponId;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    /** Undoes a claim if its coupon has not been used. */
    public void undoClaim(int userId, int levelNo, int userCouponId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection()) {
            c.setAutoCommit(false);
            try {
                if (update(c, "DELETE FROM user_coupons WHERE user_id = ? AND user_coupon_id = ? AND is_used = FALSE", userId, userCouponId) != 1) {
                    throw new IllegalStateException(I18n.t("err.coupon.spent"));
                }
                update(c, "DELETE FROM path_claims WHERE user_id = ? AND level_no = ?", userId, levelNo);
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    private static int update(Connection c, String sql, int first, int second) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, first);
            s.setInt(2, second);
            return s.executeUpdate();
        }
    }
}
