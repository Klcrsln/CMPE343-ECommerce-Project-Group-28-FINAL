package util;

import dao.UserDAO;
import database.DatabaseConnection;
import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;
import model.User;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Universal Undo manager supporting all roles (Customer, Seller, Carrier, and Admin).
 * Displays a temporary animated Undo Toast pop-up after every operation and collects all undoable
 * actions in a central history list accessible via the "Undo Last Operation" button.
 */
public final class UndoManager {

    /** Functional interface for reversible user actions. */
    @FunctionalInterface
    public interface UndoAction {
        void undo() throws Exception;
    }

    /** Represents a single undoable action in the session history. */
    public static class UndoEntry {
        private final int dbId;
        private final int userId;
        private final String description;
        private final LocalDateTime timestamp;
        private final UndoAction action;
        private boolean undone;

        public UndoEntry(int dbId, int userId, String description, UndoAction action) {
            this.dbId = dbId;
            this.userId = userId;
            this.description = description;
            this.timestamp = LocalDateTime.now();
            this.action = action;
        }

        public int getDbId() { return dbId; }
        public String getDescription() { return description; }
        public String getTimeFormatted() { return timestamp.format(DateTimeFormatter.ofPattern("HH:mm:ss")); }
        public boolean isUndone() { return undone; }
    }

    /**
     * Stops an undo whose database update changed nothing, so that it is never reported as done.
     *
     * @param changed result of the update
     * @throws IllegalStateException if nothing was changed
     */
    public static void require(boolean changed) {
        if (!changed) throw new IllegalStateException(I18n.t("undo.toolate"));
    }

    private static final List<UndoEntry> history = new ArrayList<>();
    private static StackPane activeToastHost;
    private static Runnable onUndoUiRefresh;

    private UndoManager() {
    }

    /**
     * Binds the active window's root StackPane so temporary Undo Toasts overlay cleanly at the bottom.
     *
     * @param host overlay StackPane
     * @param refreshCallback UI refresh callback invoked after any undo executes
     */
    public static void bindHost(StackPane host, Runnable refreshCallback) {
        activeToastHost = host;
        onUndoUiRefresh = refreshCallback;
    }

    /** Clears in-memory session undo stack on logout. */
    public static void clearSession() {
        history.clear();
    }

    /**
     * Returns all undoable entries for the current session (newest first) for the central Undo Center.
     *
     * @return list of undo entries
     */
    public static List<UndoEntry> getActiveEntries() {
        List<UndoEntry> active = new ArrayList<>();
        for (int i = history.size() - 1; i >= 0; i--) {
            if (!history.get(i).isUndone()) {
                active.add(history.get(i));
            }
        }
        return active;
    }

    /**
     * Records a finished operation: saves it to {@code undo_history}, refreshes the screen
     * and shows the Undo toast.
     *
     * @param user acting user
     * @param actionType short code
     * @param description human-readable summary
     * @param undoAction code restoring the previous state
     */
    public static void record(User user, String actionType, String description, UndoAction undoAction) {
        UndoEntry entry = new UndoEntry(persistAudit(user, actionType, description), user.getUserId(), description, undoAction);
        history.add(entry);
        onUndoUiRefresh.run();
        showToast(description, entry);
    }

    /**
     * Executes a specific undo entry and refreshes the active UI.
     *
     * @param entry undo entry to execute
     * @return true if undone successfully
     */
    public static boolean executeUndo(UndoEntry entry) {
        if (entry.undone) return false;
        try {
            new UserDAO().requireActive(entry.userId);
            entry.action.undo();
            entry.undone = true;
            markUndoneInDb(entry.dbId);
            onUndoUiRefresh.run();
            showInfoToast(I18n.t("undo.done", entry.description));
            return true;
        } catch (Exception e) {
            showInfoToast(I18n.t("undo.failed", ErrorText.of(e)));
            return false;
        }
    }

    /**
     * Shows a short notification without an Undo button.
     *
     * @param message text to display
     */
    public static void showInfoToast(String message) {
        showToast(message, null);
    }

    private static void showToast(String message, UndoEntry entry) {
        Label text = new Label(message);
        text.setWrapText(true);
        HBox toast = new HBox(16, text);
        toast.getStyleClass().add("toast");
        toast.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        if (entry != null) {
            Button undo = new Button(I18n.t("btn.undo"));
            undo.getStyleClass().add("toast-button");
            undo.setMinWidth(Region.USE_PREF_SIZE);
            undo.setOnAction(e -> executeUndo(entry));
            toast.getChildren().add(undo);
        }
        StackPane.setAlignment(toast, Pos.TOP_CENTER);
        StackPane.setMargin(toast, new Insets(68, 24, 24, 24));

        StackPane host = activeToastHost;
        host.getChildren().removeIf(n -> n.getStyleClass().contains("toast"));
        host.getChildren().add(toast);
        Motion.enter(toast, 0);
        PauseTransition hold = new PauseTransition(Duration.seconds(entry == null ? 3.5 : 6));
        hold.setOnFinished(e -> Motion.fade(toast, 0, 250, () -> host.getChildren().remove(toast)));
        hold.play();
    }

    private static int persistAudit(User user, String actionType, String desc) {
        if (user == null || user.getUserId() <= 0) return 0;
        String sql = "INSERT INTO undo_history (user_id, role_name, action_type, description) VALUES (?, ?, ?, ?)";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql, java.sql.Statement.RETURN_GENERATED_KEYS)) {
            s.setInt(1, user.getUserId());
            s.setString(2, user.getRole().name());
            s.setString(3, actionType);
            s.setString(4, desc);
            s.executeUpdate();
            try (java.sql.ResultSet rs = s.getGeneratedKeys()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static void markUndoneInDb(int dbId) {
        if (dbId <= 0) return;
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("UPDATE undo_history SET is_undone = TRUE WHERE undo_id = ?")) {
            s.setInt(1, dbId);
            s.executeUpdate();
        } catch (Exception ignored) {
        }
    }
}
