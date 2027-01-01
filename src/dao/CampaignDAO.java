package dao;

import database.DatabaseConnection;
import model.Campaign;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Database access for Admin-scheduled promotional campaigns that start and end automatically at set timestamps.
 */
public class CampaignDAO {

    /**
     * Lists all campaigns ordered by start time descending.
     */
    public List<Campaign> listAll() throws SQLException {
        return query("SELECT * FROM campaigns ORDER BY start_at DESC, campaign_id DESC");
    }

    /**
     * Lists campaigns that are currently active based on the database clock (`NOW() BETWEEN start_at AND end_at`).
     */
    public List<Campaign> listCurrentlyRunning() throws SQLException {
        return query("SELECT * FROM campaigns WHERE is_active = TRUE AND NOW() BETWEEN start_at AND end_at "
                + "ORDER BY discount_percent DESC");
    }

    private List<Campaign> query(String sql) throws SQLException {
        List<Campaign> list = new ArrayList<>();
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql);
             ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                list.add(map(rs));
            }
        }
        return list;
    }

    /**
     * Creates a new scheduled campaign and returns its generated ID.
     */
    public int create(String title, String titleEn, String targetCategory, BigDecimal discountPercent,
                      LocalDateTime startAt, LocalDateTime endAt, boolean active, int adminId) throws SQLException {
        String sql = "INSERT INTO campaigns (title, title_en, target_category, discount_percent, start_at, end_at, is_active, created_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            s.setString(1, title);
            s.setString(2, titleEn);
            s.setString(3, targetCategory);
            s.setBigDecimal(4, discountPercent);
            s.setTimestamp(5, Timestamp.valueOf(startAt));
            s.setTimestamp(6, Timestamp.valueOf(endAt));
            s.setBoolean(7, active);
            s.setInt(8, adminId);
            s.executeUpdate();
            try (ResultSet keys = s.getGeneratedKeys()) {
                return keys.next() ? keys.getInt(1) : 0;
            }
        }
    }

    /**
     * Enables or disables a campaign (supports Admin Undo).
     */
    public boolean setActive(int campaignId, boolean active) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("UPDATE campaigns SET is_active = ? WHERE campaign_id = ? AND is_active <> ?")) {
            s.setBoolean(1, active);
            s.setInt(2, campaignId);
            s.setBoolean(3, active);
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Deletes a campaign (used when undoing campaign creation).
     */
    public boolean delete(int campaignId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("DELETE FROM campaigns WHERE campaign_id = ?")) {
            s.setInt(1, campaignId);
            return s.executeUpdate() == 1;
        }
    }

    private Campaign map(ResultSet rs) throws SQLException {
        return new Campaign(
                rs.getInt("campaign_id"),
                rs.getString("title"),
                rs.getString("title_en"),
                rs.getString("target_category"),
                rs.getBigDecimal("discount_percent"),
                rs.getTimestamp("start_at").toLocalDateTime(),
                rs.getTimestamp("end_at").toLocalDateTime(),
                rs.getBoolean("is_active")
        );
    }
}
