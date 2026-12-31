package database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Checks at startup that MySQL is reachable and that {@code Group28.sql} of this version has been imported.
 */
public final class DatabaseInitializer {

    private static final String CHECK = "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() "
            + "AND ((table_name = 'orders' AND column_name = 'delivery_note') "
            + "OR (table_name = 'products' AND column_name IN ('name_en', 'model_blob', 'version')) "
            + "OR (table_name = 'product_sizes' AND column_name = 'stock') "
            + "OR (table_name = 'tryon_uses' AND column_name = 'uses') "
            + "OR (table_name = 'favorites' AND column_name = 'product_id') "
            + "OR (table_name = 'saved_addresses' AND column_name = 'label') "
            + "OR (table_name = 'stories' AND column_name = 'is_highlight') "
            + "OR (table_name = 'follows' AND column_name = 'seller_id') "
            + "OR (table_name = 'profile_photos' AND column_name = 'image_blob') "
            + "OR (table_name = 'messages' AND column_name = 'hidden_by_sender') "
            + "OR (table_name = 'saved_cards' AND column_name = 'is_active') "
            + "OR (table_name IN ('cart_items', 'order_items') AND column_name = 'selected_size') "
            + "OR (table_name = 'game_scores' AND column_name = 'game_name' AND column_type LIKE '%GIFT_RAIN%'))";

    private DatabaseInitializer() {
    }

    /**
     * Opens a connection and compares the schema with the one this version needs.
     *
     * @return {@code true} if the application can start
     */
    public static boolean initialize() {
        try (Connection connection = DatabaseConnection.getConnection();
             Statement statement = connection.createStatement();
             ResultSet found = statement.executeQuery(CHECK)) {
            if (found.next() && found.getInt(1) == 16) return true;
            System.err.println("The database is older than the application. Import Group28.sql again.");
            return false;
        } catch (SQLException e) {
            System.err.println("Database connection failed: " + e.getMessage());
            return false;
        }
    }
}
