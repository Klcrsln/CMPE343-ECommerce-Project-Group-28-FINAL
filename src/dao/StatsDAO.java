package dao;

import database.DatabaseConnection;
import util.I18n;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the numbers of the statistics page. Every query is limited to one {@link Scope} and starts at a date.
 */
public class StatsDAO {

    /** Whose orders are counted. Each condition has one placeholder for the user ID. */
    public enum Scope {
        /** Orders the user has given. */
        MINE("o.user_id = ?"),
        /** Items the user has sold. */
        SELLER("p.seller_id = ?"),
        /** Orders the user has carried. */
        CARRIER("o.carrier_id = ?"),
        /** All orders; the ID is not used. */
        SYSTEM("? > 0");

        private final String condition;

        Scope(String condition) {
            this.condition = condition;
        }
    }

    /** What the customer paid for an item after discounts; the seller receives the same amount. */
    public static final String PAID =
            "SUM(oi.line_total * (o.grand_total - o.shipping_fee) / (o.subtotal + o.vat_total))";
    public static final String ORDERS = "COUNT(DISTINCT o.order_id)";
    public static final String QUANTITY = "SUM(oi.quantity)";

    public static final String CATEGORY = "p.main_category";
    public static final String SELLER_NAME = "CONCAT(s.name, ' ', s.surname)";
    /** Addresses are free texts that end with the city. */
    public static final String CITY = "SUBSTRING_INDEX(TRIM(REPLACE(o.delivery_address, '\\n', ' ')), ' ', -1)";
    /** 0 is Monday. */
    public static final String WEEKDAY = "WEEKDAY(o.created_at)";

    private static final String ITEMS = " FROM order_items oi JOIN orders o ON o.order_id = oi.order_id "
            + "JOIN products p ON p.product_id = oi.product_id JOIN users s ON s.user_id = p.seller_id ";
    /** Cancelled, returned and rejected orders bring no money. */
    private static final String VALID = "(o.cancelled_at IS NULL AND o.status <> 'REJECTED')";
    /** A delivered order that was returned later has still been delivered by its carrier. */
    private static final String CARRIED = "(o.cancelled_at IS NULL OR o.status IN ('DELIVERED', 'UNDELIVERED'))";

    private final Scope scope;
    private final int userId;
    private final Timestamp from;

    /**
     * @param scope  whose orders are counted
     * @param userId signed-in user
     * @param from   first day of the period
     */
    public StatsDAO(Scope scope, int userId, LocalDate from) {
        this.scope = scope;
        this.userId = userId;
        this.from = Timestamp.valueOf(from.atStartOfDay());
    }

    /** @return product name in the active language, as SQL */
    public static String productName() {
        return I18n.pick("p.name", "COALESCE(NULLIF(p.name_en, ''), p.name)");
    }

    // ==================== HEADLINE NUMBERS ====================

    /** Whole orders: {@code total}, {@code orders}, {@code average}, {@code saved} and {@code cancelled}. */
    public Map<String, BigDecimal> orderNumbers() throws SQLException {
        return numbers("SELECT SUM(IF(" + VALID + ", o.grand_total, 0)) AS total, SUM(" + VALID + ") AS orders, "
                + "AVG(IF(" + VALID + ", o.grand_total, NULL)) AS average, "
                + "SUM(IF(" + VALID + ", o.coupon_discount + o.campaign_discount + o.loyalty_discount, 0)) AS saved, "
                + "SUM(NOT " + VALID + ") AS cancelled, COUNT(DISTINCT IF(" + VALID + ", o.user_id, NULL)) AS buyers "
                + "FROM orders o WHERE " + scope.condition + " AND o.created_at >= ?", userId, from);
    }

    /** Items of the orders: {@code items}, {@code revenue}, {@code received} (delivered orders) and {@code buyers}. */
    public Map<String, BigDecimal> itemNumbers() throws SQLException {
        return numbers("SELECT " + QUANTITY + " AS items, " + PAID + " AS revenue, "
                + PAID.replace("oi.line_total", "(o.status = 'DELIVERED') * oi.line_total") + " AS received, "
                + "COUNT(DISTINCT o.user_id) AS buyers" + ITEMS + where(), userId, from);
    }

    /** Orders of a carrier: {@code delivered} and {@code failed}. */
    public Map<String, BigDecimal> carrierNumbers() throws SQLException {
        return numbers("SELECT SUM(o.status = 'DELIVERED') AS delivered, SUM(o.status = 'UNDELIVERED') AS failed "
                + "FROM orders o WHERE " + scope.condition + " AND o.created_at >= ?", userId, from);
    }

    /** Unfinished orders the carrier has right now ({@code active}), whatever period is selected. */
    public Map<String, BigDecimal> carrierLoad() throws SQLException {
        return numbers("SELECT COUNT(*) AS active FROM orders WHERE carrier_id = ? AND cancelled_at IS NULL "
                + "AND status NOT IN ('DELIVERED', 'REJECTED')", userId);
    }

    /** Games of the user: {@code played}, {@code won} and {@code points}. */
    public Map<String, BigDecimal> gameNumbers() throws SQLException {
        return numbers("SELECT COUNT(*) AS played, SUM(result = 'WIN') AS won, SUM(points_earned) AS points "
                + "FROM game_scores WHERE user_id = ? AND played_at >= ?", userId, from);
    }

    /** The seller's own products right now: {@code low} (at or below the stock threshold) and {@code rating}. */
    public Map<String, BigDecimal> shelfNumbers() throws SQLException {
        return numbers("SELECT SUM(is_active AND stock <= stock_threshold) AS low, "
                + "AVG(IF(rating_count > 0, rating_avg, NULL)) AS rating FROM products WHERE seller_id = ?", userId);
    }

    /** The whole shop right now: {@code pool} (orders without a carrier), {@code products} and {@code reports}. */
    public Map<String, BigDecimal> currentNumbers() throws SQLException {
        return numbers("SELECT (SELECT COUNT(*) FROM orders WHERE carrier_id IS NULL AND status = 'PENDING' "
                + "AND cancelled_at IS NULL) AS pool, "
                + "(SELECT COUNT(*) FROM products WHERE is_active) AS products, "
                + "(SELECT COUNT(*) FROM user_reports WHERE status = 'OPEN') AS reports");
    }

    // ==================== CHARTS ====================

    /** @return money of each day with an order, or the number of orders for a carrier; the keys are like 2026-12-31 */
    public Map<String, Double> perDay() throws SQLException {
        String day = "DATE_FORMAT(o.created_at, '%Y-%m-%d')";
        if (scope == Scope.SELLER) return series("SELECT " + day + ", " + PAID + ITEMS + where() + "GROUP BY 1 ORDER BY 1");
        return series("SELECT " + day + ", " + (scope == Scope.CARRIER ? "COUNT(*)" : "SUM(o.grand_total)")
                + " FROM orders o " + where() + "GROUP BY 1 ORDER BY 1");
    }

    /**
     * Groups the ordered items and returns the largest groups first.
     *
     * @param name  group, such as {@link #CATEGORY}
     * @param value measured amount, such as {@link #PAID}
     */
    public Map<String, Double> top(String name, String value) throws SQLException {
        return series("SELECT " + name + ", " + value + ITEMS + where() + "GROUP BY 1 ORDER BY 2 DESC, 1 LIMIT 7");
    }

    /** @return total of the orders for each payment method, with shipping like the headline number */
    public Map<String, Double> perPayment() throws SQLException {
        return series("SELECT o.payment_method, SUM(o.grand_total) FROM orders o " + where() + "GROUP BY 1 ORDER BY 2 DESC, 1");
    }

    /** @return number of orders in each state; cancelled and returned orders are counted as CANCELLED */
    public Map<String, Double> perStatus() throws SQLException {
        String closed = scope == Scope.CARRIER ? "NOT " + CARRIED : "o.cancelled_at IS NOT NULL";
        return series("SELECT IF(" + closed + ", 'CANCELLED', o.status), " + ORDERS + ITEMS
                + "WHERE " + scope.condition + " AND o.created_at >= ? GROUP BY 1 ORDER BY 2 DESC, 1");
    }

    /** @return number of delivered orders of each carrier */
    public Map<String, Double> perCarrier() throws SQLException {
        return series("SELECT CONCAT(c.name, ' ', c.surname), COUNT(*) FROM orders o JOIN users c ON c.user_id = o.carrier_id "
                + "WHERE " + scope.condition + " AND o.created_at >= ? AND o.status = 'DELIVERED' "
                + "GROUP BY c.user_id ORDER BY 2 DESC, 1 LIMIT 7");
    }

    /** @return number of reviews with 5, 4, 3, 2 and 1 stars */
    public Map<String, Double> perStar() throws SQLException {
        Map<String, Double> found = series("SELECT r.score, COUNT(*) FROM ratings r JOIN products p ON p.product_id = r.product_id "
                + "WHERE " + scope.condition + " AND r.created_at >= ? GROUP BY 1");
        Map<String, Double> all = new LinkedHashMap<>();
        for (int star = 5; star >= 1; star--) all.put("" + star, found.getOrDefault("" + star, 0.0));
        return found.isEmpty() ? found : all;
    }

    /** @return the seller's products that were added to the favorites most often */
    public Map<String, Double> favoriteProducts() throws SQLException {
        return series("SELECT " + productName() + ", COUNT(*) FROM favorites f JOIN products p ON p.product_id = f.product_id "
                + "WHERE " + scope.condition + " AND f.created_at >= ? GROUP BY 1 ORDER BY 2 DESC, 1 LIMIT 7");
    }

    /** @return number of games the user has won in each game */
    public Map<String, Double> gamesWon() throws SQLException {
        return series("SELECT game_name, SUM(result = 'WIN') FROM game_scores WHERE user_id = ? AND played_at >= ? "
                + "GROUP BY 1 ORDER BY 2 DESC, 1");
    }

    // ==================== TABLES ====================

    /** @return product, seller, quantity and amount of everything the customer has bought */
    public List<Object[]> boughtProducts() throws SQLException {
        return rows("SELECT " + productName() + ", " + SELLER_NAME + ", " + QUANTITY + ", ROUND(" + PAID + ", 2)" + ITEMS + where()
                + "GROUP BY p.product_id ORDER BY 4 DESC", userId, from);
    }

    /** @return name, stock, quantity sold, revenue, rating, number of reviews and favorites of the seller's products */
    public List<Object[]> soldProducts() throws SQLException {
        return rows("SELECT " + productName() + ", p.stock, COALESCE(sold.quantity, 0), COALESCE(sold.revenue, 0), "
                + "p.rating_avg, p.rating_count, (SELECT COUNT(*) FROM favorites f WHERE f.product_id = p.product_id) "
                + "FROM products p LEFT JOIN (SELECT p.product_id, " + QUANTITY + " AS quantity, ROUND(" + PAID + ", 2) AS revenue"
                + ITEMS + where() + "GROUP BY p.product_id) sold ON sold.product_id = p.product_id "
                + "WHERE p.seller_id = ? AND (p.is_active OR sold.quantity > 0) ORDER BY 4 DESC, 1", userId, from, userId);
    }

    /** @return number, date, address, number of items and state of the carrier's orders */
    public List<Object[]> carriedOrders() throws SQLException {
        return rows("SELECT o.order_id, DATE_FORMAT(o.created_at, '%d.%m.%Y'), o.delivery_address, " + QUANTITY + ", "
                + "IF(" + CARRIED + ", o.status, 'CANCELLED')" + ITEMS + "WHERE " + scope.condition
                + " AND o.created_at >= ? GROUP BY o.order_id ORDER BY o.order_id DESC", userId, from);
    }

    /** @return name, number of products, orders, quantity sold, revenue and rating of each approved seller */
    public List<Object[]> sellers() throws SQLException {
        return rows("SELECT " + SELLER_NAME + ", (SELECT COUNT(*) FROM products x WHERE x.seller_id = s.user_id AND x.is_active), "
                + "COALESCE(sold.orders, 0), COALESCE(sold.quantity, 0), COALESCE(sold.revenue, 0), "
                + "(SELECT COALESCE(AVG(x.rating_avg), 0) FROM products x WHERE x.seller_id = s.user_id AND x.rating_count > 0) "
                + "FROM users s LEFT JOIN (SELECT p.seller_id, " + ORDERS + " AS orders, " + QUANTITY + " AS quantity, "
                + "ROUND(" + PAID + ", 2) AS revenue" + ITEMS + where() + "GROUP BY p.seller_id) sold ON sold.seller_id = s.user_id "
                + "WHERE s.role = 'SELLER' OR sold.quantity > 0 ORDER BY 5 DESC, 1", userId, from);
    }

    // ==================== HELPERS ====================

    private String where() {
        return "WHERE " + scope.condition + " AND o.created_at >= ? AND " + (scope == Scope.CARRIER ? CARRIED : VALID) + " ";
    }

    /** Runs a query with a name and a number in each row. */
    private Map<String, Double> series(String sql) throws SQLException {
        Map<String, Double> map = new LinkedHashMap<>();
        for (Object[] row : rows(sql, userId, from)) map.put(String.valueOf(row[0]), ((Number) row[1]).doubleValue());
        return map;
    }

    /** Runs a query with a single row and returns its columns by name; empty sums become 0. */
    private Map<String, BigDecimal> numbers(String sql, Object... values) throws SQLException {
        Map<String, BigDecimal> map = new LinkedHashMap<>();
        try (Connection c = DatabaseConnection.getConnection(); PreparedStatement s = prepare(c, sql, values);
             ResultSet rs = s.executeQuery()) {
            rs.next();
            ResultSetMetaData columns = rs.getMetaData();
            for (int i = 1; i <= columns.getColumnCount(); i++) {
                BigDecimal value = rs.getBigDecimal(i);
                map.put(columns.getColumnLabel(i), value == null ? BigDecimal.ZERO : value);
            }
        }
        return map;
    }

    private List<Object[]> rows(String sql, Object... values) throws SQLException {
        List<Object[]> rows = new ArrayList<>();
        try (Connection c = DatabaseConnection.getConnection(); PreparedStatement s = prepare(c, sql, values);
             ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                Object[] row = new Object[rs.getMetaData().getColumnCount()];
                for (int i = 0; i < row.length; i++) row[i] = rs.getObject(i + 1);
                rows.add(row);
            }
        }
        return rows;
    }

    private static PreparedStatement prepare(Connection c, String sql, Object... values) throws SQLException {
        PreparedStatement s = c.prepareStatement(sql);
        for (int i = 0; i < values.length; i++) s.setObject(i + 1, values[i]);
        return s;
    }
}
