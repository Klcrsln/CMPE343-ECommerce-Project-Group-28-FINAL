package dao;

import database.DatabaseConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;

/**
 * Database access for customer favorites / wishlist items.
 */
public class FavoritesDAO {

    /** Returns the set of product IDs favorited by the user. */
    public Set<Integer> listProductIds(int userId) throws SQLException {
        Set<Integer> ids = new HashSet<>();
        if (userId <= 0) return ids;
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT product_id FROM favorites WHERE user_id = ?")) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) ids.add(rs.getInt(1));
            }
        }
        return ids;
    }

    /**
     * Adds a product to the favorites of the user or removes it.
     *
     * @return false if nothing has changed, for example because another window was faster
     */
    public boolean setFavorite(int userId, int productId, boolean favorite) throws SQLException {
        new UserDAO().requireActive(userId);
        String sql = favorite ? "INSERT IGNORE INTO favorites (user_id, product_id) VALUES (?, ?)"
                : "DELETE FROM favorites WHERE user_id = ? AND product_id = ?";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            s.setInt(2, productId);
            return s.executeUpdate() == 1;
        }
    }
}
