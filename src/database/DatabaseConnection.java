package database;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.concurrent.ArrayBlockingQueue;

/**
 * Provides pooled JDBC connections to the MySQL {@code ecommerce_db} database.
 * Uses a lightweight thread-safe connection pool so queries reuse warm TCP/MySQL connections
 * instead of performing a full handshake on every DAO call.
 */
public final class DatabaseConnection {

    private static final String DEFAULT_URL =
            "jdbc:mysql://localhost:3306/ecommerce_db"
            + "?useSSL=false"
            + "&useUnicode=true&characterEncoding=UTF-8"
            + "&serverTimezone=Europe/Istanbul"
            + "&allowPublicKeyRetrieval=true";

    private static final String DEFAULT_USER = "myuser";
    private static final String DEFAULT_PASSWORD = "1234";
    private static final int POOL_SIZE = 8;

    private static final ArrayBlockingQueue<Connection> POOL = new ArrayBlockingQueue<>(POOL_SIZE);

    private DatabaseConnection() {
    }

    /**
     * Borrows a healthy JDBC connection from the pool (or opens a new one when the pool is empty).
     * Calling {@link Connection#close()} on the returned handle safely returns it to the pool.
     *
     * @return an open database connection
     * @throws SQLException if the connection cannot be established
     */
    public static Connection getConnection() throws SQLException {
        Connection raw;
        while ((raw = POOL.poll()) != null) {
            if (isHealthy(raw)) return wrap(raw);
            closeQuietly(raw);
        }
        return wrap(openPhysical());
    }

    private static Connection openPhysical() throws SQLException {
        String url = getSetting("DB_URL", DEFAULT_URL);
        String user = getSetting("DB_USER", DEFAULT_USER);
        String password = getSetting("DB_PASSWORD", DEFAULT_PASSWORD);
        return DriverManager.getConnection(url, user, password);
    }

    private static Connection wrap(Connection raw) {
        boolean[] closed = {false};
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("close".equals(name)) {
                        if (!closed[0]) {
                            closed[0] = true;
                            release(raw);
                        }
                        return null;
                    }
                    if ("isClosed".equals(name)) {
                        return closed[0] || raw.isClosed();
                    }
                    try {
                        return method.invoke(raw, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    private static void release(Connection raw) {
        try {
            if (raw.isClosed()) return;
            if (!raw.getAutoCommit()) {
                try { raw.rollback(); } catch (SQLException ignored) { }
                raw.setAutoCommit(true);
            }
            if (!POOL.offer(raw)) closeQuietly(raw);
        } catch (SQLException e) {
            closeQuietly(raw);
        }
    }

    private static boolean isHealthy(Connection raw) {
        try {
            return !raw.isClosed() && raw.isValid(1);
        } catch (SQLException e) {
            return false;
        }
    }

    private static void closeQuietly(Connection raw) {
        try { raw.close(); } catch (SQLException ignored) { }
    }

    private static String getSetting(String name, String defaultValue) {
        String value = System.getenv(name);
        return (value == null || value.isBlank()) ? defaultValue : value.trim();
    }
}
