package dao;

import database.DatabaseConnection;
import database.Transaction;
import model.Product;
import model.Rating;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Database access for products (with BLOB images and stock thresholds), recommendations, and sortable reviews.
 */
public class ProductDAO {

    private static final Map<Integer, byte[]> BLOB_CACHE = new ConcurrentHashMap<>();

    private static final String SELECT =
            "SELECT p.product_id, p.seller_id, CONCAT(u.name, ' ', u.surname) AS seller_name, "
            + "p.category_id, p.main_category, c.category_name, p.name, p.name_en, p.description, p.description_en, "
            + "p.price, p.stock_threshold, p.product_condition, p.rating_avg, p.rating_count, "
            + "p.vat_rate, p.stock, COALESCE(OCTET_LENGTH(p.image_blob), 0) AS blob_len, p.is_active, p.version "
            + "FROM products p "
            + "JOIN categories c ON c.category_id = p.category_id "
            + "JOIN users u ON u.user_id = p.seller_id ";

    /** Products of banned sellers are hidden, but stay active so that they return when the ban is lifted. */
    private static final String ON_SALE = "p.is_active = TRUE AND u.is_banned = FALSE AND u.role = 'SELLER' ";

    /**
     * Lists subcategories mapped to their parent main category.
     */
    public Map<Integer, String> listSubcategoriesByMain(String mainCategory) throws SQLException {
        Map<Integer, String> map = new LinkedHashMap<>();
        String sql = "SELECT category_id, category_name FROM categories "
                + (mainCategory == null ? "" : "WHERE main_category = ? ")
                + "ORDER BY category_id";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            if (mainCategory != null) {
                s.setString(1, mainCategory);
            }
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    map.put(rs.getInt(1), rs.getString(2));
                }
            }
        }
        return map;
    }

    /**
     * Finds a single product by ID.
     */
    public Product findById(int productId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(SELECT + "WHERE p.product_id = ?")) {
            s.setInt(1, productId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? map(c, rs) : null;
            }
        }
    }

    /**
     * Loads products optionally filtered by main category, seller, or active status.
     */
    public List<Product> listProducts(String mainCategory, Integer sellerId, boolean includeInactive) throws SQLException {
        StringBuilder sql = new StringBuilder(SELECT).append("WHERE 1=1 ");
        if (!includeInactive) {
            sql.append("AND ").append(ON_SALE);
        }
        if (mainCategory != null && !"ALL".equalsIgnoreCase(mainCategory)) {
            sql.append("AND p.main_category = ? ");
        }
        if (sellerId != null) {
            sql.append("AND p.seller_id = ? ");
        }
        sql.append("ORDER BY p.product_id ASC");

        List<Product> list = new ArrayList<>();
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql.toString())) {
            int i = 1;
            if (mainCategory != null && !"ALL".equalsIgnoreCase(mainCategory)) {
                s.setString(i++, mainCategory);
            }
            if (sellerId != null) {
                s.setInt(i, sellerId);
            }
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    list.add(map(c, rs));
                }
            }
        }
        return list;
    }

    /**
     * Recommendation system: suggests top-rated active products from categories the user previously purchased,
     * excluding items already bought by that user. Falls back to top-rated products for new/guest users.
     */
    public List<Product> recommendForUser(int userId, int limit) throws SQLException {
        List<Product> recs = new ArrayList<>();
        if (userId > 0) {
            String sql = SELECT
                    + "WHERE " + ON_SALE + "AND p.stock > 0 "
                    + "AND p.main_category IN ("
                    + "  SELECT DISTINCT p2.main_category FROM order_items oi "
                    + "  JOIN orders o ON o.order_id = oi.order_id "
                    + "  JOIN products p2 ON p2.product_id = oi.product_id WHERE o.user_id = ? AND o.cancelled_at IS NULL AND o.status <> 'REJECTED'"
                    + ") "
                    + "AND p.product_id NOT IN ("
                    + "  SELECT oi2.product_id FROM order_items oi2 JOIN orders o2 ON o2.order_id = oi2.order_id WHERE o2.user_id = ? AND o2.cancelled_at IS NULL AND o2.status <> 'REJECTED'"
                    + ") "
                    + "ORDER BY p.rating_avg DESC, p.rating_count DESC LIMIT ?";
            try (Connection c = DatabaseConnection.getConnection();
                 PreparedStatement s = c.prepareStatement(sql)) {
                s.setInt(1, userId);
                s.setInt(2, userId);
                s.setInt(3, limit);
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        recs.add(map(c, rs));
                    }
                }
            }
        }
        if (recs.size() < limit) {
            String fallback = SELECT + "WHERE " + ON_SALE + "AND p.stock > 0 ORDER BY p.rating_avg DESC, p.rating_count DESC LIMIT ?";
            try (Connection c = DatabaseConnection.getConnection();
                 PreparedStatement s = c.prepareStatement(fallback)) {
                s.setInt(1, limit);
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next() && recs.size() < limit) {
                        Product candidate = map(c, rs);
                        boolean exists = recs.stream().anyMatch(x -> x.getProductId() == candidate.getProductId());
                        if (!exists) recs.add(candidate);
                    }
                }
            }
        }
        return recs;
    }

    /** Finds the products that were sold most; cancelled and rejected orders do not count. */
    public Set<Integer> listBestSellers(int limit) throws SQLException {
        Set<Integer> ids = new HashSet<>();
        String sql = "SELECT oi.product_id FROM order_items oi JOIN orders o ON o.order_id = oi.order_id "
                + "WHERE o.cancelled_at IS NULL AND o.status <> 'REJECTED' "
                + "GROUP BY oi.product_id ORDER BY SUM(oi.quantity) DESC, oi.product_id LIMIT ?";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, limit);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) ids.add(rs.getInt(1));
            }
        }
        return ids;
    }

    /** @return stock of every size; a product without sizes has one entry with an empty size */
    public Map<String, Integer> listStock(int productId) throws SQLException {
        Map<String, Integer> stock = new LinkedHashMap<>();
        String sql = "SELECT '' AS size, stock FROM products WHERE product_id = ? AND main_category <> 'Clothing' "
                + "UNION ALL SELECT size, stock FROM product_sizes WHERE product_id = ? ORDER BY FIELD(size, 'S', 'M', 'L', 'XL')";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, productId);
            s.setInt(2, productId);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) stock.put(rs.getString(1), rs.getInt(2));
            }
        }
        return stock;
    }

    /**
     * Inserts a new seller product including its BLOB image and stock threshold.
     *
     * @param stock stock of every size, or one entry with an empty size
     */
    public int insert(int sellerId, int categoryId, String mainCategory, String name, String nameEn,
                      String description, String descriptionEn, BigDecimal price, int stockThreshold, String condition, BigDecimal vatRate,
                      Map<String, Integer> stock, byte[] imageBytes) throws SQLException {
        String sql = "INSERT INTO products (seller_id, category_id, main_category, name, name_en, description, description_en, price, "
                + "stock_threshold, product_condition, vat_rate, stock, image_blob) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        int id = Transaction.get(c -> {
            int created;
            try (PreparedStatement s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                s.setInt(1, sellerId);
                s.setInt(2, categoryId);
                s.setString(3, mainCategory);
                s.setString(4, name);
                s.setString(5, nameEn);
                s.setString(6, description == null ? "" : description);
                s.setString(7, descriptionEn);
                s.setBigDecimal(8, price);
                s.setInt(9, stockThreshold);
                s.setString(10, condition);
                s.setBigDecimal(11, vatRate);
                s.setInt(12, total(stock));
                if (imageBytes != null && imageBytes.length > 0) {
                    s.setBytes(13, imageBytes);
                } else {
                    s.setNull(13, Types.LONGVARBINARY);
                }
                s.executeUpdate();
                try (ResultSet keys = s.getGeneratedKeys()) {
                    keys.next();
                    created = keys.getInt(1);
                }
            }
            for (Map.Entry<String, Integer> size : stock.entrySet()) {
                if (size.getKey().isEmpty()) continue;
                try (PreparedStatement s = c.prepareStatement("INSERT INTO product_sizes (product_id, size, stock) VALUES (?, ?, ?)")) {
                    s.setInt(1, created);
                    s.setString(2, size.getKey());
                    s.setInt(3, size.getValue());
                    s.executeUpdate();
                }
            }
            return created;
        });
        if (imageBytes != null && imageBytes.length > 0) BLOB_CACHE.put(id, imageBytes);
        return id;
    }

    private static int total(Map<String, Integer> stock) {
        return stock.values().stream().mapToInt(Integer::intValue).sum();
    }

    /**
     * Updates a seller's own product (a null {@code imageBytes} keeps the picture, an empty one removes it).
     * The stock of every size is changed by {@code stockChange}, so sales made meanwhile are kept.
     */
    public boolean update(int sellerId, int productId, int categoryId, String mainCategory,
                          String name, String nameEn, String description, String descriptionEn, BigDecimal price, int stockThreshold,
                          String condition, BigDecimal vatRate, Map<String, Integer> stockChange, int version, byte[] imageBytes) throws SQLException {
        String sql = "UPDATE products SET category_id = ?, main_category = ?, name = ?, name_en = ?, description = ?, description_en = ?, "
                + "price = ?, stock_threshold = ?, product_condition = ?, vat_rate = ?, stock = stock + ?, version = version + 1"
                + (imageBytes != null ? ", image_blob = ? " : " ")
                + "WHERE product_id = ? AND seller_id = ? AND stock + ? >= 0 AND version = ?";
        boolean saved = Transaction.get(c -> {
            try (PreparedStatement s = c.prepareStatement(sql)) {
                int i = 1;
                s.setInt(i++, categoryId);
                s.setString(i++, mainCategory);
                s.setString(i++, name);
                s.setString(i++, nameEn);
                s.setString(i++, description == null ? "" : description);
                s.setString(i++, descriptionEn);
                s.setBigDecimal(i++, price);
                s.setInt(i++, stockThreshold);
                s.setString(i++, condition);
                s.setBigDecimal(i++, vatRate);
                s.setInt(i++, total(stockChange));
                if (imageBytes != null) {
                    s.setBytes(i++, imageBytes);
                }
                s.setInt(i++, productId);
                s.setInt(i++, sellerId);
                s.setInt(i++, total(stockChange));
                s.setInt(i, version);
                if (s.executeUpdate() != 1) return false;
            }
            for (Map.Entry<String, Integer> size : stockChange.entrySet()) {
                if (size.getKey().isEmpty()) continue;
                try (PreparedStatement s = c.prepareStatement(
                        "UPDATE product_sizes SET stock = stock + ? WHERE product_id = ? AND size = ? AND stock + ? >= 0")) {
                    s.setInt(1, size.getValue());
                    s.setInt(2, productId);
                    s.setString(3, size.getKey());
                    s.setInt(4, size.getValue());
                    if (s.executeUpdate() == 1) continue;
                }
                // So many of this size were sold meanwhile that nothing of the update is kept.
                c.rollback();
                return false;
            }
            return true;
        });
        if (saved && imageBytes != null) {
            if (imageBytes.length > 0) BLOB_CACHE.put(productId, imageBytes);
            else BLOB_CACHE.remove(productId);
        }
        return saved;
    }

    /**
     * Soft-deletes or restores a seller's product (supporting Undo).
     */
    public boolean setActive(int sellerId, int productId, boolean active) throws SQLException {
        String sql = "UPDATE products SET is_active = ? WHERE product_id = ? AND seller_id = ? AND is_active <> ?";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setBoolean(1, active);
            s.setInt(2, productId);
            s.setInt(3, sellerId);
            s.setBoolean(4, active);
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Lists reviews for a product sorted by newest date, highest rating, or lowest rating.
     *
     * @param productId product ID
     * @param sortMode {@code NEWEST}, {@code RATING_DESC}, or {@code RATING_ASC}
     * @return ordered list of reviews
     */
    public List<Rating> listReviews(int productId, String sortMode) throws SQLException {
        return listReviewsBy("r.product_id", productId, sortMode);
    }

    /** Lists the reviews of all products of a seller, sorted like {@link #listReviews}. */
    public List<Rating> listSellerReviews(int sellerId, String sortMode) throws SQLException {
        return listReviewsBy("p.seller_id", sellerId, sortMode);
    }

    /** @return average of the product ratings of a seller, or 0 if no product has a review */
    public double sellerRating(int sellerId) throws SQLException {
        return sellerNumber("SELECT COALESCE(AVG(rating_avg), 0) FROM products "
                + "WHERE seller_id = ? AND rating_count > 0", sellerId);
    }

    /** @return number of items the seller has sold; cancelled and rejected orders do not count */
    public int countSold(int sellerId) throws SQLException {
        return (int) sellerNumber("SELECT COALESCE(SUM(oi.quantity), 0) FROM order_items oi "
                + "JOIN orders o ON o.order_id = oi.order_id JOIN products p ON p.product_id = oi.product_id "
                + "WHERE p.seller_id = ? AND o.cancelled_at IS NULL AND o.status <> 'REJECTED'", sellerId);
    }

    private double sellerNumber(String sql, int sellerId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, sellerId);
            try (ResultSet rs = s.executeQuery()) {
                rs.next();
                return rs.getDouble(1);
            }
        }
    }

    private List<Rating> listReviewsBy(String column, int id, String sortMode) throws SQLException {
        String orderBy;
        if ("RATING_DESC".equalsIgnoreCase(sortMode)) {
            orderBy = "r.score DESC, r.created_at DESC";
        } else if ("RATING_ASC".equalsIgnoreCase(sortMode)) {
            orderBy = "r.score ASC, r.created_at DESC";
        } else {
            orderBy = "r.created_at DESC";
        }
        String sql = "SELECT r.rating_id, r.user_id, u.username, r.product_id, p.name AS product_name, p.name_en, "
                + "r.score, r.comment, r.created_at "
                + "FROM ratings r JOIN users u ON u.user_id = r.user_id JOIN products p ON p.product_id = r.product_id "
                + "WHERE " + column + " = ? ORDER BY " + orderBy;

        List<Rating> list = new ArrayList<>();
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, id);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    Rating r = new Rating(rs.getInt("user_id"), rs.getInt("product_id"),
                            rs.getInt("score"), rs.getString("comment"));
                    r.setRatingId(rs.getInt("rating_id"));
                    r.setUsername(rs.getString("username"));
                    r.setProductName(util.I18n.pick(rs.getString("product_name"), rs.getString("name_en")));
                    if (rs.getTimestamp("created_at") != null) {
                        r.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
                    }
                    list.add(r);
                }
            }
        }
        return list;
    }

    /**
     * Checks if a user has bought and received a product; only then it can be reviewed.
     */
    public boolean hasPurchased(int userId, int productId) throws SQLException {
        String sql = "SELECT 1 FROM order_items oi JOIN orders o ON o.order_id = oi.order_id "
                + "WHERE o.user_id = ? AND oi.product_id = ? AND o.cancelled_at IS NULL AND o.status = 'DELIVERED' LIMIT 1";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            s.setInt(2, productId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next();
            }
        }
    }

    /**
     * Saves or updates a customer's rating and review text and refreshes product rating statistics.
     */
    public boolean saveRating(int userId, int productId, int score, String comment) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection()) {
            c.setAutoCommit(false);
            try {
                if (!hasPurchasedConn(c, userId, productId)) {
                    c.rollback();
                    return false;
                }
                String upsert = "INSERT INTO ratings (user_id, product_id, score, comment) VALUES (?, ?, ?, ?) "
                        + "ON DUPLICATE KEY UPDATE score = VALUES(score), comment = VALUES(comment), created_at = CURRENT_TIMESTAMP";
                try (PreparedStatement s = c.prepareStatement(upsert)) {
                    s.setInt(1, userId);
                    s.setInt(2, productId);
                    s.setInt(3, score);
                    s.setString(4, comment == null ? "" : comment);
                    s.executeUpdate();
                }
                refreshProductRating(c, productId);
                c.commit();
                return true;
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        }
    }

    /**
     * Deletes a user's rating on a product and refreshes product averages (used for Undo).
     */
    public boolean deleteRating(int userId, int productId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement s = c.prepareStatement("DELETE FROM ratings WHERE user_id = ? AND product_id = ?")) {
                    s.setInt(1, userId);
                    s.setInt(2, productId);
                    s.executeUpdate();
                }
                refreshProductRating(c, productId);
                c.commit();
                return true;
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        }
    }

    private void refreshProductRating(Connection c, int productId) throws SQLException {
        String avg = "UPDATE products SET "
                + "rating_avg = COALESCE((SELECT ROUND(AVG(score), 2) FROM ratings WHERE product_id = ?), 0.00), "
                + "rating_count = (SELECT COUNT(*) FROM ratings WHERE product_id = ?) "
                + "WHERE product_id = ?";
        try (PreparedStatement s = c.prepareStatement(avg)) {
            s.setInt(1, productId);
            s.setInt(2, productId);
            s.setInt(3, productId);
            s.executeUpdate();
        }
    }

    private boolean hasPurchasedConn(Connection c, int userId, int productId) throws SQLException {
        String sql = "SELECT 1 FROM order_items oi JOIN orders o ON o.order_id = oi.order_id "
                + "WHERE o.user_id = ? AND oi.product_id = ? AND o.cancelled_at IS NULL AND o.status = 'DELIVERED' LIMIT 1";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            s.setInt(2, productId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next();
            }
        }
    }

    private Product map(Connection c, ResultSet r) throws SQLException {
        int id = r.getInt("product_id");
        int blobLen = r.getInt("blob_len");
        return new Product(
                id,
                r.getInt("seller_id"),
                r.getString("seller_name"),
                r.getInt("category_id"),
                r.getString("main_category"),
                r.getString("category_name"),
                r.getString("name"),
                r.getString("name_en"),
                r.getString("description"),
                r.getString("description_en"),
                r.getBigDecimal("price"),
                r.getInt("stock_threshold"),
                r.getString("product_condition"),
                r.getBigDecimal("rating_avg"),
                r.getInt("rating_count"),
                r.getBigDecimal("vat_rate"),
                r.getInt("stock"),
                resolveBlob(c, id, blobLen),
                r.getBoolean("is_active"),
                r.getInt("version")
        );
    }

    /**
     * Loads the photo of a model wearing the product. Only clothing has one.
     *
     * @return image bytes, or {@code null} if there is no such photo
     */
    public byte[] findModelPhoto(int productId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT model_blob FROM products WHERE product_id = ?")) {
            s.setInt(1, productId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getBytes(1) : null;
            }
        }
    }

    private static byte[] resolveBlob(Connection c, int productId, int blobLen) throws SQLException {
        if (blobLen <= 0) {
            BLOB_CACHE.remove(productId);
            return null;
        }
        byte[] cached = BLOB_CACHE.get(productId);
        if (cached != null && cached.length == blobLen) return cached;
        try (PreparedStatement s = c.prepareStatement("SELECT image_blob FROM products WHERE product_id = ?")) {
            s.setInt(1, productId);
            try (ResultSet rs = s.executeQuery()) {
                byte[] fresh = rs.next() ? rs.getBytes(1) : null;
                if (fresh != null) BLOB_CACHE.put(productId, fresh);
                return fresh;
            }
        }
    }
}
