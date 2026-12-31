package util;

import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared animations, so that every screen moves in the same way.
 */
public final class Motion {

    /** Starts fast and settles softly. */
    public static final Interpolator EASE = Interpolator.SPLINE(0.16, 1, 0.3, 1);

    /** Nodes start to enter this far below the visible area, so that scrolling does not uncover empty places. */
    private static final double AHEAD = 300;

    private Motion() {
    }

    /**
     * Fades a node in while it rises into place.
     *
     * @param node    node to animate
     * @param delayMs waiting time before it starts
     */
    public static void enter(Node node, double delayMs) {
        node.setOpacity(0);
        node.setTranslateY(24);
        FadeTransition fade = new FadeTransition(Duration.millis(420), node);
        fade.setToValue(1);
        TranslateTransition rise = new TranslateTransition(Duration.millis(560), node);
        rise.setToY(0);
        rise.setInterpolator(EASE);
        ParallelTransition both = new ParallelTransition(fade, rise);
        both.setDelay(Duration.millis(delayMs));
        both.play();
    }

    /** Plays {@link #enter} for several nodes, one after another. */
    public static void stagger(List<? extends Node> nodes, double startMs, double stepMs) {
        for (int i = 0; i < nodes.size(); i++) enter(nodes.get(i), startMs + i * stepMs);
    }

    /** Slides a node horizontally from one offset to another, then runs a callback. */
    public static void slideX(Node node, double from, double to, Runnable done) {
        node.setTranslateX(from);
        TranslateTransition slide = new TranslateTransition(Duration.millis(320), node);
        slide.setToX(to);
        slide.setInterpolator(EASE);
        slide.setOnFinished(e -> done.run());
        slide.play();
    }

    /** Fades a node to the given opacity, then runs a callback. */
    public static void fade(Node node, double to, double ms, Runnable done) {
        FadeTransition fade = new FadeTransition(Duration.millis(ms), node);
        fade.setToValue(to);
        fade.setOnFinished(e -> done.run());
        fade.play();
    }

    /** Scales a node to the given factor; used for hover effects. */
    public static void scale(Node node, double to) {
        ScaleTransition scale = new ScaleTransition(Duration.millis(260), node);
        scale.setToX(to);
        scale.setToY(to);
        scale.setInterpolator(EASE);
        scale.play();
    }

    /** Short bump that draws attention to a changed value. */
    public static void pulse(Node node) {
        ScaleTransition bump = new ScaleTransition(Duration.millis(140), node);
        bump.setFromX(1);
        bump.setFromY(1);
        bump.setToX(1.15);
        bump.setToY(1.15);
        bump.setAutoReverse(true);
        bump.setCycleCount(2);
        bump.play();
    }

    /** Moves a column of tiles upwards or downwards forever. The column must hold its tiles twice. */
    public static void marquee(Region column, boolean up, double seconds) {
        column.sceneProperty().addListener((obs, old, scene) -> {
            Animation running = (Animation) column.getProperties().get("marquee");
            if (scene == null && running != null) running.stop();
        });
        column.heightProperty().addListener((obs, old, height) -> {
            Animation running = (Animation) column.getProperties().get("marquee");
            if (running != null) running.stop();
            double half = height.doubleValue() / 2;
            Timeline loop = new Timeline(
                    new KeyFrame(Duration.ZERO, new KeyValue(column.translateYProperty(), up ? 0 : -half)),
                    new KeyFrame(Duration.seconds(seconds), new KeyValue(column.translateYProperty(), up ? -half : 0)));
            loop.setCycleCount(Animation.INDEFINITE);
            loop.play();
            column.getProperties().put("marquee", loop);
        });
    }

    /**
     * Hides nodes and lets each one enter shortly before it is scrolled into view.
     *
     * @param pane  scroll pane that contains the nodes
     * @param nodes nodes to reveal
     */
    @SuppressWarnings("unchecked")
    public static void revealOnScroll(ScrollPane pane, List<? extends Node> nodes) {
        List<Node> waiting = (List<Node>) pane.getProperties().get("reveal");
        if (waiting == null) {
            List<Node> created = new ArrayList<>();
            waiting = created;
            pane.getProperties().put("reveal", created);
            // The new position is known only after the pane has moved its content, hence runLater.
            pane.vvalueProperty().addListener((obs, old, now) -> Platform.runLater(() -> revealVisible(pane, created)));
            pane.viewportBoundsProperty().addListener(o -> Platform.runLater(() -> revealVisible(pane, created)));
        }
        nodes.forEach(n -> n.setOpacity(0));
        waiting.addAll(nodes);
        List<Node> all = waiting;
        Platform.runLater(() -> revealVisible(pane, all));
    }

    private static void revealVisible(ScrollPane pane, List<Node> waiting) {
        if (pane.getScene() == null) return;
        // A new pane shows its content only after its style is applied; before that the nodes seem to be removed.
        pane.applyCss();
        pane.getScene().getRoot().layout();
        Bounds view = pane.localToScene(pane.getBoundsInLocal());
        int order = 0;
        for (Node node : new ArrayList<>(waiting)) {
            Bounds b = node.localToScene(node.getBoundsInLocal());
            if (node.getScene() == null) {
                waiting.remove(node);
            } else if (b.getMaxY() < view.getMinY()) {
                waiting.remove(node);
                node.setOpacity(1);
            } else if (b.getMinY() < view.getMaxY() + AHEAD) {
                waiting.remove(node);
                // Only nodes that are already visible enter one after another; the last one must not wait long.
                boolean visible = b.getMinY() < view.getMaxY();
                enter(node, visible ? Math.min(150, 30 * order++) : 0);
            }
        }
    }
}
