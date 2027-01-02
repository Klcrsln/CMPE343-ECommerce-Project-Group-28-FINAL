package dao;

import database.DatabaseConnection;
import model.Role;
import model.SellerApplication;
import model.SellerStatus;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Data access for listing pending Seller applications and saving Admin approval/rejection decisions.
 */
public class SellerApplicationDAO {

    /**
     * Lists all pending Seller applications submitted by Customers.
     */
    public List<SellerApplication> findPending() throws SQLException {
        String sql = "SELECT user_id, username, name, surname FROM users "
                + "WHERE role = 'CUSTOMER' AND seller_status = 'PENDING' AND is_banned = FALSE ORDER BY user_id ASC";
        List<SellerApplication> list = new ArrayList<>();
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql);
             ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                list.add(new SellerApplication(
                        rs.getInt("user_id"),
                        rs.getString("username"),
                        rs.getString("name") + " " + rs.getString("surname"),
                        0
                ));
            }
        }
        return list;
    }

    /**
     * Approves or rejects a pending Seller application.
     */
    public boolean review(int applicantId, boolean approve) throws SQLException {
        Role newRole = approve ? Role.SELLER : Role.CUSTOMER;
        SellerStatus newStatus = approve ? SellerStatus.APPROVED : SellerStatus.REJECTED;
        String sql = "UPDATE users SET role = ?, seller_status = ? "
                + "WHERE user_id = ? AND role = 'CUSTOMER' AND seller_status = 'PENDING' AND is_banned = FALSE";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, newRole.name());
            s.setString(2, newStatus.name());
            s.setInt(3, applicantId);
            return s.executeUpdate() == 1;
        }
    }
}
