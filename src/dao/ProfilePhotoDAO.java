package dao;

import database.DatabaseConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Database access for profile photos. They have their own table, so that reading an account stays fast.
 */
public class ProfilePhotoDAO {

    /** @return JPEG file, or null if the user has no photo */
    public byte[] find(int userId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT image_blob FROM profile_photos WHERE user_id = ?")) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getBytes(1) : null;
            }
        }
    }

    /** Saves a photo, or removes it if {@code photo} is null. */
    public void save(int userId, byte[] photo) throws SQLException {
        new UserDAO().requireActive(userId);
        String sql = photo == null ? "DELETE FROM profile_photos WHERE user_id = ?"
                : "REPLACE INTO profile_photos (user_id, image_blob) VALUES (?, ?)";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            if (photo != null) s.setBytes(2, photo);
            s.executeUpdate();
        }
    }
}
