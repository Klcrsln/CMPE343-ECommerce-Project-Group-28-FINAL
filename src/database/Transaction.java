package database;

import util.ErrorText;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Runs database steps that belong together: all of them are saved, or none if one fails.
 */
public final class Transaction {

    /** How often the steps run at most if MySQL stops them because of a deadlock. */
    private static final int MAX_ATTEMPTS = 3;

    /** Steps without a result. */
    public interface Work {
        void run(Connection conn) throws SQLException;
    }

    /** Steps that give back a result. */
    public interface Query<T> {
        T run(Connection conn) throws SQLException;
    }

    private Transaction() {
    }

    /** Runs all steps. After a deadlock with another user nothing was saved, so they run again. */
    public static void run(Work work) throws SQLException {
        get(conn -> {
            work.run(conn);
            return null;
        });
    }

    /** Like {@link #run}, but returns the result of the steps. */
    public static <T> T get(Query<T> query) throws SQLException {
        for (int attempt = 1; ; attempt++) {
            try {
                return runOnce(query);
            } catch (SQLException e) {
                if (!ErrorText.isDeadlock(e) || attempt == MAX_ATTEMPTS) throw e;
            }
        }
    }

    private static <T> T runOnce(Query<T> query) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                T result = query.run(conn);
                conn.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            }
        }
    }
}
