package dao;

import database.DatabaseConnection;
import model.Role;
import model.User;
import util.I18n;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Database access for the sellers a user follows.
 */
public class FollowDAO {

    /** @return true if the user follows the seller */
    public boolean isFollowing(int userId, int sellerId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT 1 FROM follows WHERE follower_id = ? AND seller_id = ?")) {
            s.setInt(1, userId);
            s.setInt(2, sellerId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** @return number of users who follow the seller */
    public int countFollowers(int sellerId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM follows WHERE seller_id = ?")) {
            s.setInt(1, sellerId);
            try (ResultSet rs = s.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    /**
     * Starts or ends following a seller.
     *
     * @return false if nothing has changed
     */
    public boolean setFollowing(int userId, int sellerId, boolean follow) throws SQLException {
        UserDAO users = new UserDAO();
        users.requireActive(userId);
        if (follow) {
            User seller = users.findById(sellerId);
            if (userId == sellerId || seller == null || seller.getRole() != Role.SELLER || seller.isBanned()) {
                throw new IllegalStateException(I18n.t("err.follow"));
            }
        }
        String sql = follow ? "INSERT IGNORE INTO follows (follower_id, seller_id) VALUES (?, ?)"
                : "DELETE FROM follows WHERE follower_id = ? AND seller_id = ?";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            s.setInt(2, sellerId);
            return s.executeUpdate() == 1;
        }
    }
}
