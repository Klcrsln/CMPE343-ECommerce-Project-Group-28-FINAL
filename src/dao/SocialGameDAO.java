package dao;

import database.DatabaseConnection;
import database.Transaction;
import model.Conversation;
import model.LeaderboardEntry;
import model.Message;
import model.UserReport;
import util.I18n;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

/**
 * Database access for Seller Messaging, User Reports/Moderation, Game Center Leaderboard,
 * and aggregated series for JavaFX Statistical Charts (Customer, Seller, and Admin).
 */
public class SocialGameDAO {

    private static final int MAX_REASON = 120;

    // ==================== DIRECT MESSAGING ====================

    /** Lists everybody the user has written with, the latest conversation first. */
    public List<Conversation> listConversations(int userId) throws SQLException {
        List<Conversation> list = new ArrayList<>();
        String sql = "SELECT u.user_id, CONCAT(u.name, ' ', u.surname) AS full_name, u.role, m.content, m.sender_id, m.created_at, "
                + "(SELECT COUNT(*) FROM messages n WHERE n.sender_id = u.user_id AND n.receiver_id = ? AND n.is_read = FALSE "
                + "AND n.hidden_by_receiver = FALSE) AS unread "
                + "FROM (SELECT IF(sender_id = ?, receiver_id, sender_id) AS other_id, MAX(message_id) AS last_id "
                + "FROM messages WHERE (sender_id = ? AND hidden_by_sender = FALSE) OR (receiver_id = ? AND hidden_by_receiver = FALSE) "
                + "GROUP BY other_id) latest "
                + "JOIN messages m ON m.message_id = latest.last_id JOIN users u ON u.user_id = latest.other_id "
                + "ORDER BY m.message_id DESC";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            for (int i = 1; i <= 4; i++) s.setInt(i, userId);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    list.add(new Conversation(rs.getInt("user_id"), rs.getString("full_name"),
                            "SELLER".equals(rs.getString("role")), rs.getString("content"),
                            rs.getInt("sender_id") == userId, rs.getTimestamp("created_at").toLocalDateTime(),
                            rs.getInt("unread")));
                }
            }
        }
        return list;
    }

    /** Counts unread direct messages received by {@code userId}. */
    public int countUnreadMessages(int userId) throws SQLException {
        if (userId <= 0) return 0;
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(
                     "SELECT COUNT(*) FROM messages WHERE receiver_id = ? AND is_read = FALSE AND hidden_by_receiver = FALSE")) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /**
     * Describes the messages the user can see. The text changes when a message arrives, is read by the user or is
     * taken back, so an open page knows when it has to read them again.
     */
    public String messageState(int userId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(
                     "SELECT CONCAT_WS('/', COUNT(*), SUM(message_id), SUM(receiver_id = ? AND is_read = FALSE)) FROM messages "
                             + "WHERE (sender_id = ? AND hidden_by_sender = FALSE) OR (receiver_id = ? AND hidden_by_receiver = FALSE)")) {
            for (int i = 1; i <= 3; i++) s.setInt(i, userId);
            try (ResultSet rs = s.executeQuery()) {
                rs.next();
                return rs.getString(1);
            }
        }
    }

    /** Marks all unread messages from {@code senderId} to {@code receiverId} as read. */
    public void markConversationRead(int receiverId, int senderId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(
                     "UPDATE messages SET is_read = TRUE WHERE receiver_id = ? AND sender_id = ? AND is_read = FALSE")) {
            s.setInt(1, receiverId);
            s.setInt(2, senderId);
            s.executeUpdate();
        }
    }

    /**
     * Loads the messages between the user and another person from old to new, without the ones the user has deleted.
     */
    public List<Message> listConversation(int userId, int otherId) throws SQLException {
        List<Message> list = new ArrayList<>();
        String sql = "SELECT m.*, CONCAT(s.name, ' ', s.surname) AS sender_name, "
                + "CONCAT(r.name, ' ', r.surname) AS receiver_name, p.name AS product_name, p.name_en "
                + "FROM messages m "
                + "JOIN users s ON s.user_id = m.sender_id "
                + "JOIN users r ON r.user_id = m.receiver_id "
                + "LEFT JOIN products p ON p.product_id = m.product_id "
                + "WHERE (m.sender_id = ? AND m.receiver_id = ? AND m.hidden_by_sender = FALSE) "
                + "OR (m.sender_id = ? AND m.receiver_id = ? AND m.hidden_by_receiver = FALSE) "
                + "ORDER BY m.created_at ASC, m.message_id ASC";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            s.setInt(2, otherId);
            s.setInt(3, otherId);
            s.setInt(4, userId);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    int pid = rs.getInt("product_id");
                    Integer prodObj = rs.wasNull() ? null : pid;
                    list.add(new Message(
                            rs.getInt("message_id"),
                            rs.getInt("sender_id"),
                            rs.getString("sender_name"),
                            rs.getInt("receiver_id"),
                            rs.getString("receiver_name"),
                            prodObj,
                            I18n.pick(rs.getString("product_name"), rs.getString("name_en")),
                            rs.getString("content"),
                            rs.getBoolean("is_read"),
                            rs.getTimestamp("created_at") != null ? rs.getTimestamp("created_at").toLocalDateTime() : null
                    ));
                }
            }
        }
        return list;
    }

    /**
     * Sends and persists a direct message, returning its generated message ID (for Undo support).
     * When a customer asks about a product, the recipient is always resolved to that product's actual seller.
     */
    public int sendMessage(int senderId, int receiverId, Integer productId, String content) throws SQLException {
        if (content.isBlank() || content.trim().length() > 800) throw new IllegalArgumentException(I18n.t("err.message"));
        new UserDAO().requireActive(senderId);
        try (Connection c = DatabaseConnection.getConnection()) {
            int targetReceiver = receiverId;
            if (productId != null) {
                try (PreparedStatement ps = c.prepareStatement("SELECT seller_id FROM products WHERE product_id = ?")) {
                    ps.setInt(1, productId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            int productSellerId = rs.getInt(1);
                            if (senderId != productSellerId) {
                                targetReceiver = productSellerId;
                            }
                        }
                    }
                }
            }
            if (new UserDAO().isBanned(targetReceiver)) throw new IllegalStateException(I18n.t("err.message.banned"));
            String sql = "INSERT INTO messages (sender_id, receiver_id, product_id, content) VALUES (?, ?, ?, ?)";
            try (PreparedStatement s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                s.setInt(1, senderId);
                s.setInt(2, targetReceiver);
                if (productId != null) s.setInt(3, productId);
                else s.setNull(3, Types.INTEGER);
                s.setString(4, content.trim());
                s.executeUpdate();
                try (ResultSet keys = s.getGeneratedKeys()) {
                    return keys.next() ? keys.getInt(1) : 0;
                }
            }
        }
    }

    /**
     * Takes a sent message back; it disappears for both people.
     */
    public boolean deleteMessage(int senderId, int messageId) throws SQLException {
        new UserDAO().requireActive(senderId);
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("DELETE FROM messages WHERE message_id = ? AND sender_id = ?")) {
            s.setInt(1, messageId);
            s.setInt(2, senderId);
            return s.executeUpdate() == 1;
        }
    }

    /** @return true if the receiver has deleted the conversation with this message */
    public boolean isHiddenByReceiver(int messageId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT hidden_by_receiver FROM messages WHERE message_id = ?")) {
            s.setInt(1, messageId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        }
    }

    /**
     * Puts a message back that was taken back (Undo).
     *
     * @param hidden true if the receiver had deleted the conversation, so that it does not appear there again
     */
    public void restoreMessage(Message message, boolean hidden) throws SQLException {
        UserDAO users = new UserDAO();
        users.requireActive(message.getSenderId());
        if (users.isBanned(message.getReceiverId())) throw new IllegalStateException(I18n.t("err.message.banned"));
        String sql = "INSERT INTO messages (message_id, sender_id, receiver_id, product_id, content, is_read, created_at, "
                + "hidden_by_receiver) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, message.getMessageId());
            s.setInt(2, message.getSenderId());
            s.setInt(3, message.getReceiverId());
            s.setObject(4, message.getProductId(), Types.INTEGER);
            s.setString(5, message.getContent());
            s.setBoolean(6, message.isRead());
            s.setTimestamp(7, Timestamp.valueOf(message.getCreatedAt()));
            s.setBoolean(8, hidden);
            s.executeUpdate();
        }
    }

    /**
     * Deletes messages of a conversation for one of the two people, or shows them again. The other person keeps them.
     *
     * @param firstId ID of the first message
     * @param lastId  ID of the last message; later ones stay as they are
     */
    public boolean setHidden(int userId, int otherId, int firstId, int lastId, boolean hidden) throws SQLException {
        new UserDAO().requireActive(userId);
        String sql = "UPDATE messages SET hidden_by_sender = IF(sender_id = ?, ?, hidden_by_sender), "
                + "hidden_by_receiver = IF(receiver_id = ?, ?, hidden_by_receiver) WHERE message_id BETWEEN ? AND ? "
                + "AND ((sender_id = ? AND receiver_id = ?) OR (sender_id = ? AND receiver_id = ?))";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            s.setBoolean(2, hidden);
            s.setInt(3, userId);
            s.setBoolean(4, hidden);
            s.setInt(5, firstId);
            s.setInt(6, lastId);
            s.setInt(7, userId);
            s.setInt(8, otherId);
            s.setInt(9, otherId);
            s.setInt(10, userId);
            return s.executeUpdate() > 0;
        }
    }

    // ==================== USER REPORTS & MODERATION ====================

    /**
     * Submits a customer report against another user and returns its report ID.
     */
    public int submitReport(int reporterId, int reportedUserId, String reason, String details) throws SQLException {
        if (details.length() > 600) throw new IllegalArgumentException(I18n.t("err.report.long"));
        new UserDAO().requireActive(reporterId);
        String sql = "INSERT INTO user_reports (reporter_id, reported_user_id, reason, details, status) "
                + "VALUES (?, ?, ?, ?, 'OPEN')";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            s.setInt(1, reporterId);
            s.setInt(2, reportedUserId);
            // The reason is often a product name, which may be longer than this column.
            s.setString(3, reason.length() > MAX_REASON ? reason.substring(0, MAX_REASON) : reason);
            s.setString(4, details);
            s.executeUpdate();
            try (ResultSet keys = s.getGeneratedKeys()) {
                return keys.next() ? keys.getInt(1) : 0;
            }
        }
    }

    public boolean deleteReport(int reporterId, int reportId) throws SQLException {
        new UserDAO().requireActive(reporterId);
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("DELETE FROM user_reports WHERE report_id = ? AND reporter_id = ?")) {
            s.setInt(1, reportId);
            s.setInt(2, reporterId);
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Lists all user moderation reports for Admin review.
     */
    public List<UserReport> listAllReports() throws SQLException {
        List<UserReport> list = new ArrayList<>();
        String sql = "SELECT r.*, u1.username AS reporter_un, u2.username AS reported_un, u2.is_banned "
                + "FROM user_reports r "
                + "JOIN users u1 ON u1.user_id = r.reporter_id "
                + "JOIN users u2 ON u2.user_id = r.reported_user_id "
                + "ORDER BY FIELD(r.status, 'OPEN', 'RESOLVED', 'DISMISSED'), r.report_id DESC";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql);
             ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                list.add(new UserReport(
                        rs.getInt("report_id"),
                        rs.getInt("reporter_id"),
                        rs.getString("reporter_un"),
                        rs.getInt("reported_user_id"),
                        rs.getString("reported_un"),
                        rs.getBoolean("is_banned"),
                        rs.getString("reason"),
                        rs.getString("details"),
                        rs.getString("status"),
                        rs.getTimestamp("created_at") != null ? rs.getTimestamp("created_at").toLocalDateTime() : null
                ));
            }
        }
        return list;
    }

    public boolean updateReportStatus(int reportId, String status) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("UPDATE user_reports SET status = ? WHERE report_id = ? AND status <> ?")) {
            s.setString(1, status);
            s.setInt(2, reportId);
            s.setString(3, status);
            return s.executeUpdate() == 1;
        }
    }

    // ==================== GAME CENTER & LEADERBOARD ====================

    /**
     * Records a finished Game Center match and awards points to the user's balance.
     */
    public void recordGameMatch(int userId, String gameName, String result, int pointsEarned) throws SQLException {
        Transaction.run(c -> {
            new UserDAO().lockActive(c, userId);
            addPoints(c, userId, pointsEarned);
            insertScore(c, userId, gameName, result, pointsEarned);
        });
    }

    private static void addPoints(Connection c, int userId, int points) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("UPDATE users SET game_points = game_points + ? WHERE user_id = ?")) {
            s.setInt(1, points);
            s.setInt(2, userId);
            s.executeUpdate();
        }
    }

    private static void insertScore(Connection c, int userId, String game, String result, int points) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(
                "INSERT INTO game_scores (user_id, game_name, result, points_earned) VALUES (?, ?, ?, ?)")) {
            s.setInt(1, userId);
            s.setString(2, game);
            s.setString(3, result);
            s.setInt(4, points);
            s.executeUpdate();
        }
    }

    /** Counts the turns of Gift Rain a user has played today. */
    public int countGiftRainTurns(int userId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection()) {
            return countGiftRainTurns(c, userId);
        }
    }

    private static int countGiftRainTurns(Connection c, int userId) throws SQLException {
        String sql = "SELECT COUNT(*) FROM game_scores WHERE user_id = ? AND game_name = 'GIFT_RAIN' AND played_at >= CURRENT_DATE";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    /**
     * Saves a turn of Gift Rain and gives its points, unless the free turns of today are used up.
     *
     * @return false if no turn was left
     */
    public boolean recordGiftRain(int userId, boolean won, int points, int dailyTurns) throws SQLException {
        return Transaction.get(c -> {
            // The user is locked first, so two windows cannot use the last turn at the same time.
            new UserDAO().lockActive(c, userId);
            if (countGiftRainTurns(c, userId) >= dailyTurns) return false;
            addPoints(c, userId, points);
            insertScore(c, userId, "GIFT_RAIN", won ? "WIN" : "LOSS", points);
            return true;
        });
    }

    public int getUserGamePoints(int userId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT game_points FROM users WHERE user_id = ?")) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /**
     * Builds the top-15 Game Center leaderboard. It ranks by all points ever earned in games, not by the balance,
     * so buying a coupon does not cost a player their rank. Lucky turns of Gift Rain are not counted as wins.
     */
    public List<LeaderboardEntry> getLeaderboard() throws SQLException {
        List<LeaderboardEntry> list = new ArrayList<>();
        String sql = "SELECT u.user_id, u.username, CONCAT(u.name, ' ', u.surname) AS full_name, "
                + "(SELECT COALESCE(SUM(gs.points_earned), 0) FROM game_scores gs WHERE gs.user_id = u.user_id) AS earned, "
                + "(SELECT COUNT(*) FROM game_scores gs WHERE gs.user_id = u.user_id AND gs.result = 'WIN' AND gs.game_name <> 'GIFT_RAIN') AS wins "
                + "FROM users u WHERE u.is_banned = FALSE ORDER BY earned DESC, wins DESC, u.user_id LIMIT 15";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql);
             ResultSet rs = s.executeQuery()) {
            int rank = 1;
            while (rs.next()) {
                list.add(new LeaderboardEntry(
                        rank++,
                        rs.getInt("user_id"),
                        rs.getString("username"),
                        rs.getString("full_name"),
                        rs.getInt("earned"),
                        rs.getInt("wins")
                ));
            }
        }
        return list;
    }

    /** Sales of a seller for table display; the amounts are after discounts, as they reach the wallet. */
    public List<String[]> sellerSalesLines(int sellerId) throws SQLException {
        List<String[]> rows = new ArrayList<>();
        String sql = "SELECT o.order_id, DATE_FORMAT(o.created_at, '%d.%m.%Y %H:%i'), u.username, "
                + "oi.product_name, oi.quantity, "
                + "ROUND(oi.line_total * (o.grand_total - o.shipping_fee) / (o.subtotal + o.vat_total), 2), o.status, IF(p.name = oi.product_name, p.name_en, '') "
                + "FROM order_items oi JOIN orders o ON o.order_id = oi.order_id "
                + "JOIN products p ON p.product_id = oi.product_id "
                + "JOIN users u ON u.user_id = o.user_id "
                + "WHERE p.seller_id = ? AND o.cancelled_at IS NULL AND o.status <> 'REJECTED' ORDER BY o.order_id DESC";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, sellerId);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    rows.add(new String[]{
                            "#" + rs.getString(1), rs.getString(2), rs.getString(3),
                            I18n.pick(rs.getString(4), rs.getString(8)), rs.getString(5), rs.getString(6) + " TL", rs.getString(7)
                    });
                }
            }
        }
        return rows;
    }
}
