package controller;

import dao.RewardPathDAO;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import model.PathLevel;
import model.User;
import ui.Navigator;
import ui.Page;
import ui.Ui;
import util.I18n;
import util.Motion;
import util.UndoManager;

import java.util.List;

/**
 * Free reward path: games and shopping open levels, and every level holds a coupon.
 */
public class RewardPathController implements Page {

    @FXML private VBox root;
    @FXML private HBox hero;
    @FXML private Label levelLabel;
    @FXML private Label nextLabel;
    @FXML private Label howLabel;
    @FXML private ProgressBar progress;
    @FXML private ScrollPane scroll;
    @FXML private HBox path;

    private final RewardPathDAO dao = new RewardPathDAO();
    private final User user = Navigator.getCurrentUser();

    @FXML
    public void initialize() {
        Region photo = Ui.photo("reward_path.jpg", 0);
        // In a low window the photo becomes smaller, but the whole path up to the cup stays visible.
        photo.minHeightProperty().bind(Bindings.max(100, Bindings.min(240, root.heightProperty().subtract(195))));
        photo.minWidthProperty().bind(photo.minHeightProperty().multiply(560 / 240.0));
        hero.getChildren().add(photo);
        // The smallest window has only room for the level and the coupons.
        howLabel.visibleProperty().bind(root.heightProperty().greaterThan(345));
        howLabel.managedProperty().bind(howLabel.visibleProperty());
        // The path runs sideways, so the mouse wheel moves it sideways too.
        path.setOnScroll(e -> {
            if (e.getDeltaY() == 0) return;
            scroll.setHvalue(scroll.getHvalue() - e.getDeltaY() / path.getWidth());
            e.consume();
        });
    }

    @Override
    public void refresh() throws Exception {
        boolean first = path.getChildren().isEmpty();
        int points = dao.getPoints(user.getUserId());
        List<PathLevel> levels = dao.listLevels(user.getUserId());
        path.getChildren().clear();

        int reached = 0;
        int start = -1;
        for (PathLevel level : levels) {
            boolean open = points >= level.getPointsNeeded();
            if (open) reached++;
            if (start < 0 && !level.isClaimed()) start = level.getNumber();
            path.getChildren().add(step(level, open));
        }
        showProgress(points, reached, levels);
        if (first) {
            Motion.stagger(path.getChildren(), 80, 35);
            double position = Math.max(0, start - 2) / Math.max(1.0, levels.size() - 6);
            Platform.runLater(() -> scroll.setHvalue(Math.min(1, position)));
        }
    }

    private void showProgress(int points, int reached, List<PathLevel> levels) {
        levelLabel.setText(I18n.t("path.level", reached));
        double value = 1;
        if (reached < levels.size()) {
            int from = reached == 0 ? 0 : levels.get(reached - 1).getPointsNeeded();
            int to = levels.get(reached).getPointsNeeded();
            value = (points - from) / (double) (to - from);
            nextLabel.setText(I18n.t("path.next", points, to - points));
        } else {
            nextLabel.setText(I18n.t("path.max"));
        }
        new Timeline(new KeyFrame(Duration.millis(700),
                new KeyValue(progress.progressProperty(), value, Motion.EASE))).play();
    }

    /** Draws one stop of the path: a numbered circle on the line, the coupon and its button. */
    private Node step(PathLevel level, boolean open) {
        Region line = new Region();
        line.getStyleClass().addAll("path-line", open ? "path-line-open" : "path-line-closed");
        Label number = Ui.label(String.valueOf(level.getNumber()), "path-circle", open ? "path-open" : "path-closed");
        StackPane stop = new StackPane(line, number);

        Label name = Ui.label(level.getCoupon().getCode(), "strong");
        Label text = Ui.label(RewardsController.describe(level.getCoupon()), "muted", "path-text");
        Node state;
        if (level.isClaimed()) state = Ui.label(I18n.t("path.claimed"), "saving");
        else if (open) state = Ui.button(I18n.t("path.claim"), "primary", () -> claim(level));
        else state = Ui.label(I18n.t("path.locked", level.getPointsNeeded()), "muted");
        StackPane bottom = new StackPane(state);
        bottom.setMinHeight(40);

        VBox step = new VBox(8, stop, name, text, bottom);
        step.setAlignment(Pos.TOP_CENTER);
        step.setMinWidth(156);
        step.setPrefWidth(156);
        VBox holder = new VBox(step);
        holder.setAlignment(Pos.CENTER);
        return holder;
    }

    private void claim(PathLevel level) throws Exception {
        int couponId = dao.claim(user.getUserId(), level);
        UndoManager.record(user, "PATH_CLAIM", I18n.t("done.path", level.getNumber(), level.getCoupon().getCode()),
                () -> dao.undoClaim(user.getUserId(), level.getNumber(), couponId));
    }
}
