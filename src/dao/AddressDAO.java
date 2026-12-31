package dao;

import database.DatabaseConnection;
import model.SavedAddress;
import util.I18n;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Database access for saved user delivery addresses (address book).
 */
public class AddressDAO {

    /** Lists all saved addresses for the user, newest first. */
    public List<SavedAddress> listByUser(int userId) throws SQLException {
        List<SavedAddress> list = new ArrayList<>();
        if (userId <= 0) return list;
        String sql = "SELECT address_id, user_id, label, full_address FROM saved_addresses "
                + "WHERE user_id = ? ORDER BY address_id DESC";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    list.add(new SavedAddress(
                            rs.getInt("address_id"),
                            rs.getInt("user_id"),
                            rs.getString("label"),
                            rs.getString("full_address")));
                }
            }
        }
        return list;
    }

    /** Saves a new address and returns its generated ID. */
    public int add(int userId, String label, String fullAddress) throws SQLException {
        new UserDAO().requireActive(userId);
        String cleanLabel = label == null ? "" : label.trim();
        String cleanAddr = fullAddress == null ? "" : fullAddress.trim().replaceAll("\\s+", " ");
        if (cleanLabel.isEmpty() || cleanLabel.length() > 40) {
            throw new IllegalArgumentException(I18n.t("address.error.label"));
        }
        if (cleanAddr.isEmpty()) throw new IllegalArgumentException(I18n.t("err.address.empty"));
        if (cleanAddr.length() > 500) throw new IllegalArgumentException(I18n.t("err.address.long"));
        String sql = "INSERT INTO saved_addresses (user_id, label, full_address) VALUES (?, ?, ?)";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            s.setInt(1, userId);
            s.setString(2, cleanLabel);
            s.setString(3, cleanAddr);
            s.executeUpdate();
            try (ResultSet keys = s.getGeneratedKeys()) {
                return keys.next() ? keys.getInt(1) : 0;
            }
        }
    }

    /** Deletes a saved address belonging to the user. */
    public boolean delete(int userId, int addressId) throws SQLException {
        new UserDAO().requireActive(userId);
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(
                     "DELETE FROM saved_addresses WHERE address_id = ? AND user_id = ?")) {
            s.setInt(1, addressId);
            s.setInt(2, userId);
            return s.executeUpdate() == 1;
        }
    }
}
