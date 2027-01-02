package ui;

import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.InvalidationListener;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Scale;
import javafx.util.Duration;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Photo that fills its area and moves slowly closer and back. Small moving details can be laid on it;
 * their positions are pixels of the photo. Nothing is drawn or moved while the photo is scrolled out of view.
 */
public class PhotoScene extends Pane {

    /** Enough for slow movements; the screen would otherwise redraw the photo up to 120 times a second. */
    public static final double FRAMES = 30;
    /** Distance to the visible area at which the photo wakes up. */
    private static final double MARGIN = 60;

    private final double photoWidth;
    private final double photoHeight;
    private final double anchorX;
    private final double anchorY;
    private final Group content = new Group();
    private final Scale cover = new Scale();
    private final List<Animation> animations = new ArrayList<>();
    private final InvalidationListener moved = o -> updateMovement();
    private ScrollPane pane;
    private boolean moving;

    /**
     * @param file        photo in the {@code GroupImages28} folder
     * @param photoWidth  width of the photo in its own pixels
     * @param photoHeight height of the photo in its own pixels
     * @param anchorX     horizontal part that stays visible if the photo is cut: 0 is left, 1 is right
     * @param anchorY     vertical part that stays visible: 0 is the top, 1 is the bottom
     */
    public PhotoScene(String file, double photoWidth, double photoHeight, double anchorX, double anchorY) {
        this.photoWidth = photoWidth;
        this.photoHeight = photoHeight;
        this.anchorX = anchorX;
        this.anchorY = anchorY;
        setMinSize(0, 0);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);
        addPicture(file, 0, 0, photoWidth, photoHeight);
        getChildren().add(content);

        Scale zoom = new Scale(1, 1, photoWidth * anchorX, photoHeight * anchorY);
        Timeline breathe = new Timeline(FRAMES, new KeyFrame(Duration.seconds(16),
                new KeyValue(zoom.xProperty(), 1.05, Interpolator.EASE_BOTH),
                new KeyValue(zoom.yProperty(), 1.05, Interpolator.EASE_BOTH)));
        breathe.setAutoReverse(true);
        repeat(breathe);
        content.getTransforms().addAll(cover, zoom);

        widthProperty().addListener(o -> coverArea());
        heightProperty().addListener(o -> coverArea());
        heightProperty().addListener(moved);
        sceneProperty().addListener((obs, old, scene) -> followScrolling());
    }

    /** Listens to the scroll pane around the photo as long as the photo is part of a window. */
    private void followScrolling() {
        if (pane != null) {
            pane.vvalueProperty().removeListener(moved);
            pane.viewportBoundsProperty().removeListener(moved);
            pane.getContent().layoutBoundsProperty().removeListener(moved);
            pane = null;
        }
        Node parent = getScene() == null ? null : getParent();
        while (parent != null && !(parent instanceof ScrollPane)) parent = parent.getParent();
        if (parent != null) {
            pane = (ScrollPane) parent;
            pane.vvalueProperty().addListener(moved);
            pane.viewportBoundsProperty().addListener(moved);
            pane.getContent().layoutBoundsProperty().addListener(moved);
        }
        updateMovement();
    }

    private void updateMovement() {
        boolean visible = isOnScreen();
        content.setVisible(visible);
        if (visible == moving) return;
        moving = visible;
        if (visible) animations.forEach(Animation::play);
        else animations.forEach(Animation::pause);
    }

    private boolean isOnScreen() {
        if (getScene() == null || pane == null) return getScene() != null;
        for (Node node = this; node != null; node = node.getParent()) {
            if (!node.isVisible()) return false;
        }
        double view = pane.getViewportBounds().getHeight();
        double top = pane.getVvalue() * (pane.getContent().getLayoutBounds().getHeight() - view);
        double y = pane.getContent().sceneToLocal(localToScene(0, 0)).getY();
        return y < top + view + MARGIN && y + getHeight() > top - MARGIN;
    }

    /** Lays a detail on the photo. */
    public void add(Node detail) {
        content.getChildren().add(detail);
    }

    /** Lays another picture on the photo. */
    public ImageView addPicture(String file, double x, double y, double width, double height) {
        ImageView picture = new ImageView(new Image(new File("GroupImages28", file).toURI().toString()));
        picture.setX(x);
        picture.setY(y);
        picture.setFitWidth(width);
        picture.setFitHeight(height);
        add(picture);
        return picture;
    }

    /** Repeats an animation as long as the photo is on the screen. */
    public void repeat(Animation animation) {
        animation.setCycleCount(Animation.INDEFINITE);
        animations.add(animation);
    }

    /** Lets a light grow brighter and darker again and again. */
    public void glimmer(Node light, double lowest, double seconds, double startAt) {
        Timeline glimmer = new Timeline(FRAMES,
                new KeyFrame(Duration.ZERO, new KeyValue(light.opacityProperty(), lowest)),
                new KeyFrame(Duration.seconds(seconds), new KeyValue(light.opacityProperty(), 1, Interpolator.EASE_BOTH)));
        glimmer.setAutoReverse(true);
        repeat(glimmer);
        glimmer.jumpTo(Duration.seconds(startAt));
    }

    private void coverArea() {
        double scale = Math.max(getWidth() / photoWidth, getHeight() / photoHeight);
        cover.setX(scale);
        cover.setY(scale);
        content.setLayoutX((getWidth() - photoWidth * scale) * anchorX);
        content.setLayoutY((getHeight() - photoHeight * scale) * anchorY);
    }

    /** Creates a soft round light. */
    public static Circle light(double x, double y, double radius, Color color) {
        return new Circle(x, y, radius, new RadialGradient(0, 0, 0.5, 0.5, 0.5, true, CycleMethod.NO_CYCLE,
                new Stop(0, color),
                new Stop(0.35, color.deriveColor(0, 1, 1, 0.45)),
                new Stop(1, color.deriveColor(0, 1, 1, 0))));
    }
}
