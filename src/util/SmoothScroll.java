package util;

import javafx.animation.AnimationTimer;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;

/**
 * Makes a ScrollPane glide to its target position instead of jumping with every wheel step.
 */
public final class SmoothScroll extends AnimationTimer {

    private static final double SPEED = 11;

    private final ScrollPane pane;
    private double target;
    private long lastFrame;
    private boolean moving;

    private SmoothScroll(ScrollPane pane) {
        this.pane = pane;
    }

    /**
     * Installs smooth scrolling on a pane.
     *
     * @param pane scroll pane whose content is already set
     */
    public static void install(ScrollPane pane) {
        SmoothScroll scroll = new SmoothScroll(pane);
        pane.getProperties().put("smooth", scroll);
        pane.getContent().addEventHandler(ScrollEvent.SCROLL, e -> {
            if (e.getDeltaY() == 0 || scroll.range() <= 0) return;
            scroll.glideTo((scroll.moving ? scroll.target : scroll.position()) - e.getDeltaY());
            e.consume();
        });
        pane.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> scroll.stop());
    }

    /**
     * Glides until a node of the content reaches the top of the pane.
     *
     * @param pane pane prepared with {@link #install}
     * @param node destination
     */
    public static void to(ScrollPane pane, Node node) {
        to(pane, node, 12);
    }

    /** Scrolls until a node stands the given distance below the top edge. */
    public static void to(ScrollPane pane, Node node, double gap) {
        double y = pane.getContent().sceneToLocal(node.localToScene(0, 0)).getY();
        ((SmoothScroll) pane.getProperties().get("smooth")).glideTo(y - gap);
    }

    private double range() {
        return pane.getContent().getLayoutBounds().getHeight() - pane.getViewportBounds().getHeight();
    }

    private double position() {
        return pane.getVvalue() * range();
    }

    private void glideTo(double y) {
        target = Math.max(0, Math.min(range(), y));
        if (!moving) {
            moving = true;
            lastFrame = System.nanoTime();
            start();
        }
    }

    @Override
    public void handle(long now) {
        double seconds = Math.max(0, now - lastFrame) / 1e9;
        lastFrame = now;
        double distance = target - position();
        if (Math.abs(distance) < 0.5 || range() <= 0) {
            stop();
            return;
        }
        pane.setVvalue((position() + distance * (1 - Math.exp(-SPEED * seconds))) / range());
    }

    @Override
    public void stop() {
        super.stop();
        moving = false;
    }
}
