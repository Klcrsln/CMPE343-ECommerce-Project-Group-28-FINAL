package dao;

import database.DatabaseConnection;
import database.Transaction;
import model.Story;
import util.I18n;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

/**
 * Database access for the stories of the sellers. A story is visible for one day; highlights stay on the profile.
 */
public class StoryDAO {

    /** A seller can have this many stories at the same time. */
    public static final int MAX_STORIES = 10;
    public static final int MAX_CAPTION = 120;

    private static final String CURRENT = "st.expires_at > CURRENT_TIMESTAMP";

    /** Lists the current stories of the viewer and of the sellers the viewer follows. */
    public List<Story> listFollowed(int viewerId) throws SQLException {
        return list(viewerId, viewerId, CURRENT + " AND (st.seller_id = ? "
                + "OR st.seller_id IN (SELECT seller_id FROM follows WHERE follower_id = v.viewer_id))");
    }

    /** Lists the current stories of one seller. */
    public List<Story> listCurrent(int viewerId, int sellerId) throws SQLException {
        return list(viewerId, sellerId, CURRENT + " AND st.seller_id = ?");
    }

    /** Lists the stories a seller keeps on the profile; they stay there after their day is over. */
    public List<Story> listHighlights(int viewerId, int sellerId) throws SQLException {
        return list(viewerId, sellerId, "st.is_highlight = TRUE AND st.seller_id = ?");
    }

    /**
     * Reads stories that are not deleted. The stories of one seller follow each other from old to new; sellers with
     * something new for the viewer come first.
     *
     * @param condition SQL condition with one parameter for {@code sellerId}
     */
    private static List<Story> list(int viewerId, int sellerId, String condition) throws SQLException {
        List<Story> list = new ArrayList<>();
        String sql = "SELECT st.story_id, st.seller_id, CONCAT(u.name, ' ', u.surname) AS seller_name, st.caption, "
                + "p.product_id, st.created_at, st.is_highlight, w.user_id IS NOT NULL AS seen, "
                + "MIN(w.user_id IS NOT NULL) OVER (PARTITION BY st.seller_id) AS all_seen "
                + "FROM stories st JOIN users u ON u.user_id = st.seller_id "
                + "JOIN (SELECT ? AS viewer_id) v "
                + "LEFT JOIN products p ON p.product_id = st.product_id AND p.is_active = TRUE "
                + "LEFT JOIN story_views w ON w.story_id = st.story_id AND w.user_id = v.viewer_id "
                + "WHERE st.is_active = TRUE AND u.role = 'SELLER' AND u.is_banned = FALSE AND " + condition
                + " ORDER BY all_seen, st.seller_id, st.created_at, st.story_id";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, viewerId);
            s.setInt(2, sellerId);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    int product = rs.getInt("product_id");
                    Integer productId = rs.wasNull() ? null : product;
                    list.add(new Story(rs.getInt("story_id"), rs.getInt("seller_id"), rs.getString("seller_name"),
                            rs.getString("caption"), productId, rs.getTimestamp("created_at").toLocalDateTime(),
                            rs.getBoolean("seen"), rs.getBoolean("is_highlight")));
                }
            }
        }
        return list;
    }

    /** @return picture of a story, or null if the story is no longer visible */
    public byte[] readImage(int storyId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(
                     "SELECT st.image_blob FROM stories st JOIN users u ON u.user_id = st.seller_id "
                             + "WHERE st.story_id = ? AND st.is_active = TRUE AND u.role = 'SELLER' AND u.is_banned = FALSE "
                             + "AND (st.is_highlight = TRUE OR " + CURRENT + ")")) {
            s.setInt(1, storyId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getBytes(1) : null;
            }
        }
    }

    /**
     * Shares a story for one day.
     *
     * @param productId own product that the story shows, or null
     * @return ID of the new story
     */
    public int share(int sellerId, byte[] image, String caption, Integer productId) throws SQLException {
        String text = caption.trim();
        if (text.length() > MAX_CAPTION) throw new IllegalArgumentException(I18n.t("err.story.caption", MAX_CAPTION));
        UserDAO users = new UserDAO();
        users.requireSeller(sellerId);
        return Transaction.get(c -> {
            // Two windows share one after the other, so both count the same stories.
            users.lockActive(c, sellerId);
            if (count(c, "SELECT COUNT(*) FROM stories st WHERE st.seller_id = ? AND st.is_active = TRUE AND "
                    + CURRENT, sellerId) >= MAX_STORIES) {
                throw new IllegalStateException(I18n.t("err.story.many", MAX_STORIES));
            }
            // The product is saved only if it belongs to the seller.
            String sql = "INSERT INTO stories (seller_id, image_blob, caption, product_id, expires_at) VALUES (?, ?, ?, "
                    + "(SELECT product_id FROM products WHERE product_id = ? AND seller_id = ?), CURRENT_TIMESTAMP + INTERVAL 1 DAY)";
            try (PreparedStatement s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                s.setInt(1, sellerId);
                s.setBytes(2, image);
                s.setString(3, text);
                if (productId == null) s.setNull(4, Types.INTEGER);
                else s.setInt(4, productId);
                s.setInt(5, sellerId);
                s.executeUpdate();
                try (ResultSet keys = s.getGeneratedKeys()) {
                    keys.next();
                    return keys.getInt(1);
                }
            }
        });
    }

    /** Hides a story of the seller, or shows it again when that is undone. */
    public boolean setActive(int sellerId, int storyId, boolean active) throws SQLException {
        new UserDAO().requireSeller(sellerId);
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(
                     "UPDATE stories SET is_active = ? WHERE story_id = ? AND seller_id = ? AND is_active <> ?")) {
            s.setBoolean(1, active);
            s.setInt(2, storyId);
            s.setInt(3, sellerId);
            s.setBoolean(4, active);
            return s.executeUpdate() == 1;
        }
    }

    /** Keeps a story on the profile of its seller, or takes it off the profile. */
    public boolean setHighlight(int sellerId, int storyId, boolean highlight) throws SQLException {
        new UserDAO().requireSeller(sellerId);
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(
                     "UPDATE stories SET is_highlight = ? WHERE story_id = ? AND seller_id = ? AND is_highlight <> ?")) {
            s.setBoolean(1, highlight);
            s.setInt(2, storyId);
            s.setInt(3, sellerId);
            s.setBoolean(4, highlight);
            return s.executeUpdate() == 1;
        }
    }

    /** Remembers that a user has opened a story. */
    public void markSeen(int storyId, int userId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("INSERT IGNORE INTO story_views (story_id, user_id) VALUES (?, ?)")) {
            s.setInt(1, storyId);
            s.setInt(2, userId);
            s.executeUpdate();
        }
    }

    /** @return number of other users who have opened a story */
    public int countViews(int storyId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection()) {
            return count(c, "SELECT COUNT(*) FROM story_views v JOIN stories st ON st.story_id = v.story_id "
                    + "WHERE v.story_id = ? AND v.user_id <> st.seller_id", storyId);
        }
    }

    private static int count(Connection c, String sql, int id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, id);
            try (ResultSet rs = s.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }
}
