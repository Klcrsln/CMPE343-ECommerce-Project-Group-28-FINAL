package dao;

import database.DatabaseConnection;
import database.Transaction;
import model.Admin;
import model.Carrier;
import model.Customer;
import model.Role;
import model.Seller;
import model.SellerStatus;
import model.User;
import util.I18n;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Parameterized JDBC data access for all platform user roles, bans, Carriers, and account profiles.
 */
public class UserDAO {

    /**
     * Finds a user by primary key.
     */
    public User findById(int userId) throws SQLException {
        String sql = "SELECT * FROM users WHERE user_id = ?";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? mapUser(rs) : null;
            }
        }
    }

    /**
     * Finds a user by unique username.
     */
    public User findByUsername(String username) throws SQLException {
        String sql = "SELECT * FROM users WHERE username = ?";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, username);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? mapUser(rs) : null;
            }
        }
    }

    /**
     * Lists all users ordered by ID for Admin management and Customer reporting.
     */
    public List<User> listAll() throws SQLException {
        List<User> list = new ArrayList<>();
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT * FROM users ORDER BY user_id ASC");
             ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                list.add(mapUser(rs));
            }
        }
        return list;
    }

    public boolean usernameExists(String username) throws SQLException {
        return existsBy("username", username);
    }

    public boolean emailExists(String email) throws SQLException {
        return existsBy("email", email);
    }

    private boolean existsBy(String column, String value) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT 1 FROM users WHERE " + column + " = ?")) {
            s.setString(1, value);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next();
            }
        }
    }

    /**
     * Registers a new Customer account.
     */
    public boolean registerUser(String username, String passwordHash,
                                String name, String surname, String email) throws SQLException {
        return insertAccount(username, passwordHash, name, surname, email, "CUSTOMER") > 0;
    }

    /**
     * Creates a new Carrier account (Admin operation) and returns its generated user ID.
     */
    public int createCarrier(String username, String passwordHash,
                             String name, String surname, String email) throws SQLException {
        return insertAccount(username, passwordHash, name, surname, email, "CARRIER");
    }

    private int insertAccount(String username, String passwordHash,
                              String name, String surname, String email, String role) throws SQLException {
        String sql = "INSERT INTO users (username, password_hash, name, surname, email, role, seller_status) "
                + "VALUES (?, ?, ?, ?, ?, ?, 'NONE')";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            s.setString(1, username);
            s.setString(2, passwordHash);
            s.setString(3, name);
            s.setString(4, surname);
            s.setString(5, email);
            s.setString(6, role);
            s.executeUpdate();
            try (ResultSet keys = s.getGeneratedKeys()) {
                return keys.next() ? keys.getInt(1) : 0;
            }
        }
    }

    /**
     * Deletes a newly created account when an Admin undoes Carrier creation. A carrier who has already taken an
     * order stays, because the order would be left without a carrier.
     */
    public boolean deleteUserById(int userId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("DELETE FROM users WHERE user_id = ? AND role = 'CARRIER' "
                     + "AND NOT EXISTS (SELECT 1 FROM orders WHERE carrier_id = ?)")) {
            s.setInt(1, userId);
            s.setInt(2, userId);
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Bans or unbans a non-admin user account. Banning a carrier also returns any unfinished
     * deliveries to the shared pool so customer orders are never stranded.
     */
    public boolean setBanned(int userId, boolean banned) throws SQLException {
        return Transaction.get(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "UPDATE users SET is_banned = ? WHERE user_id = ? AND role <> 'ADMIN' AND is_banned <> ?")) {
                s.setBoolean(1, banned);
                s.setInt(2, userId);
                s.setBoolean(3, banned);
                if (s.executeUpdate() != 1) return false;
            }
            if (banned) {
                try (PreparedStatement s = c.prepareStatement(
                        "UPDATE orders SET carrier_id = NULL, status = 'PENDING', delivery_note = NULL "
                                + "WHERE carrier_id = ? AND cancelled_at IS NULL "
                                + "AND status IN ('PENDING', 'PREPARING', 'ON_THE_WAY', 'UNDELIVERED')")) {
                    s.setInt(1, userId);
                    s.executeUpdate();
                }
            }
            return true;
        });
    }

    /** @return true if the account has been banned or deleted, also while its user is signed in */
    public boolean isBanned(int userId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT 1 FROM users WHERE user_id = ? AND is_banned = FALSE")) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                return !rs.next();
            }
        }
    }

    /**
     * Stops an operation of a banned user.
     *
     * @throws IllegalStateException if the account is banned
     */
    public void requireActive(int userId) throws SQLException {
        if (isBanned(userId)) throw new IllegalStateException(I18n.t("err.banned"));
    }

    /**
     * Locks the row of a user until the transaction ends and makes sure that the user is not suspended.
     * An administrator who suspends the user meanwhile has to wait.
     */
    public void lockActive(Connection c, int userId) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT is_banned FROM users WHERE user_id = ? FOR UPDATE")) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                if (!rs.next() || rs.getBoolean(1)) throw new IllegalStateException(I18n.t("err.banned"));
            }
        }
    }

    /** Stops a change by an account that is banned or no longer a seller, although its window is still open. */
    public void requireSeller(int userId) throws SQLException {
        requireActive(userId);
        if (findById(userId).getRole() != Role.SELLER) throw new IllegalStateException(I18n.t("err.notseller"));
    }

    /**
     * Submits or cancels a customer's Seller application.
     */
    public boolean submitSellerApplication(int userId, SellerStatus expectedStatus) throws SQLException {
        String sql = "UPDATE users SET seller_status = 'PENDING' "
                + "WHERE user_id = ? AND role = 'CUSTOMER' AND seller_status = ?";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            s.setString(2, expectedStatus.name());
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Withdraws a seller application that the admin has not reviewed yet.
     *
     * @param userId   applicant
     * @param previous status before the application
     * @return {@code false} if the application has already been reviewed
     * @throws SQLException if the update fails
     */
    public boolean withdrawSellerApplication(int userId, SellerStatus previous) throws SQLException {
        String sql = "UPDATE users SET seller_status = ? WHERE user_id = ? AND role = 'CUSTOMER' AND seller_status = 'PENDING'";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, previous.name());
            s.setInt(2, userId);
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Makes a reviewed application pending again (used by Admin review undo).
     *
     * @param role   role the review has given
     * @param status status the review has given
     * @return {@code false} if the account has changed since that review, for example after a second application
     */
    public boolean reopenSellerApplication(int userId, Role role, SellerStatus status) throws SQLException {
        String sql = "UPDATE users SET role = 'CUSTOMER', seller_status = 'PENDING' WHERE role = ? AND seller_status = ? AND user_id = ?";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, role.name());
            s.setString(2, status.name());
            s.setInt(3, userId);
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Updates profile fields for any authenticated role (Customer, Seller, Carrier, or Admin).
     */
    public boolean updateProfile(User current, String name, String surname, String email) throws SQLException {
        String sql = "UPDATE users SET name = ?, surname = ?, email = ? WHERE user_id = ?";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, name);
            s.setString(2, surname);
            s.setString(3, email);
            s.setInt(4, current.getUserId());
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Replaces a user's BCrypt password hash, unless the password was changed somewhere else meanwhile.
     *
     * @param expectedHash hash that must still be stored
     * @return {@code false} if another hash is stored by now
     */
    public boolean replacePasswordHash(int userId, String expectedHash, String newHash) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("UPDATE users SET password_hash = ? WHERE user_id = ? AND password_hash = ?")) {
            s.setString(1, newHash);
            s.setInt(2, userId);
            s.setString(3, expectedHash);
            return s.executeUpdate() == 1;
        }
    }

    private User mapUser(ResultSet rs) throws SQLException {
        int id = rs.getInt("user_id");
        String username = rs.getString("username");
        String hash = rs.getString("password_hash");
        String name = rs.getString("name");
        String surname = rs.getString("surname");
        String email = rs.getString("email");
        Role role = Role.valueOf(rs.getString("role"));
        SellerStatus status = SellerStatus.valueOf(rs.getString("seller_status"));
        BigDecimal wallet = rs.getBigDecimal("wallet_balance");
        int points = rs.getInt("game_points");
        boolean banned = rs.getBoolean("is_banned");
        LocalDateTime created = rs.getTimestamp("created_at") != null
                ? rs.getTimestamp("created_at").toLocalDateTime()
                : LocalDateTime.now();

        switch (role) {
            case SELLER:
                return new Seller(id, username, hash, name, surname, email, wallet, points, banned, created);
            case CARRIER:
                return new Carrier(id, username, hash, name, surname, email, wallet, points, banned, created);
            case ADMIN:
                return new Admin(id, username, hash, name, surname, email, wallet, points, banned, created);
            case CUSTOMER:
            default:
                return new Customer(id, username, hash, name, surname, email, status, wallet, points, banned, created);
        }
    }
}
