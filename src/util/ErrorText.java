package util;

import java.sql.DataTruncation;
import java.sql.SQLException;

/**
 * Turns exceptions into short messages for the user, since database messages are technical and in English.
 */
public final class ErrorText {

    /** MySQL codes for two users who block each other: deadlock and lock wait timeout. */
    private static final int DEADLOCK = 1213, LOCK_TIMEOUT = 1205;

    private ErrorText() {
    }

    /** @return text for the user in the active language */
    public static String of(Exception e) {
        if (e instanceof SQLException) {
            SQLException error = (SQLException) e;
            if (error instanceof DataTruncation) return I18n.t("err.toolong");
            if (error.getErrorCode() == DEADLOCK || error.getErrorCode() == LOCK_TIMEOUT) return I18n.t("err.busy");
            // SQL states of connection problems start with 08.
            if (error.getSQLState() != null && error.getSQLState().startsWith("08")) return I18n.t("err.connection");
            return I18n.t("err.database");
        }
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }

    /** @return true if MySQL cancelled the transaction because of a deadlock, so that it can simply run again */
    public static boolean isDeadlock(SQLException e) {
        return e.getErrorCode() == DEADLOCK;
    }
}
