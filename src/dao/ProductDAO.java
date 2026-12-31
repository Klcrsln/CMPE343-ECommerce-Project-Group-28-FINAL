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
}
