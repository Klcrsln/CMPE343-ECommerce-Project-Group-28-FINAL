package controller;

import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import ui.Ui;
import util.I18n;
import util.Motion;
import util.UndoManager;

import java.util.List;

/**
 * Drawer that collects all undoable operations of the session in one place.
 */
public class UndoController {

    @FXML private StackPane root;
    @FXML private Region shade;
    @FXML private VBox drawer;
    @FXML private Button lastButton;
    @FXML private VBox list;

    @FXML
    public void initialize() {
        fill();
        shade.setOpacity(0);
        Motion.fade(shade, 1, 200, () -> { });
        Motion.slideX(drawer, 380, 0, () -> { });
    }

    private void fill() {
        List<UndoManager.UndoEntry> entries = UndoManager.getActiveEntries();
        lastButton.setDisable(entries.isEmpty());
        list.getChildren().clear();
        if (entries.isEmpty()) list.getChildren().add(Ui.emptyState("undo", I18n.t("undo.empty")));
        for (UndoManager.UndoEntry entry : entries) {
            Label text = Ui.label(entry.getDescription());
            HBox.setHgrow(text, Priority.ALWAYS);
            text.setMaxWidth(Double.MAX_VALUE);
            Label time = Ui.label(entry.getTimeFormatted().substring(0, 5), "muted");
            time.setMinWidth(Region.USE_PREF_SIZE);
            HBox row = new HBox(12, time, text,
                    Ui.button(I18n.t("btn.undo"), "secondary", () -> undo(entry)));
            row.getStyleClass().add("row");
            list.getChildren().add(row);
        }
    }

    private void undo(UndoManager.UndoEntry entry) {
        UndoManager.executeUndo(entry);
        fill();
    }

    @FXML
    public void undoLast() {
        List<UndoManager.UndoEntry> entries = UndoManager.getActiveEntries();
        // The last operation may have been undone with the button of its message meanwhile.
        if (entries.isEmpty()) fill();
        else undo(entries.get(0));
    }

    @FXML
    public void close() {
        Motion.fade(shade, 0, 200, () -> { });
        Motion.slideX(drawer, 0, drawer.getWidth(), () -> {
            // A second click during the animation finds the drawer already removed.
            if (root.getParent() != null) ((StackPane) root.getParent()).getChildren().remove(root);
        });
    }
}
