package ui;

import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.RotateTransition;
import javafx.animation.Transition;
import javafx.animation.TranslateTransition;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Rotate;
import javafx.util.Duration;

import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Falling snow for the New Year decorations. It moves only while it is on the screen.
 */
public class Snow extends Pane {

    private final List<Animation> animations = new ArrayList<>();
    private final Random random = new Random();
    private final double height;

    /**
     * @param height height in pixels that the snow falls through
     * @param pieces number of small pieces of snow
     */
    public Snow(double height, int pieces) {
        this.height = height;
        setMouseTransparent(true);
        setMinSize(0, 0);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);

        for (int i = 0; i < pieces; i++) fall(new Circle(1 + random.nextDouble() * 2.2));
        for (int i = 0; i < pieces / 4; i++) {
            Group flake = flake(9 + random.nextDouble() * 15);
            fall(flake);
            RotateTransition turn = new RotateTransition(Duration.seconds(14), flake);
            turn.setByAngle(360);
            repeat(turn);
        }
        sceneProperty().addListener((obs, old, scene) -> {
            if (scene == null) animations.forEach(Animation::stop);
            else animations.forEach(Animation::play);
        });
    }

    /** @return true from 1 December to 15 January */
    public static boolean isSeason() {
        LocalDate today = LocalDate.now();
        return today.getMonth() == Month.DECEMBER
                || today.getMonth() == Month.JANUARY && today.getDayOfMonth() <= 15;
    }

    /** Lets a piece of snow fall forever at a random place. */
    private void fall(Node piece) {
        piece.getStyleClass().add("newyear-snow");
        piece.setOpacity(0.35 + random.nextDouble() * 0.5);
        piece.layoutXProperty().bind(widthProperty().multiply(random.nextDouble()));
        TranslateTransition fall = new TranslateTransition(
                Duration.seconds(height / 40 + random.nextDouble() * 9), piece);
        fall.setFromY(-30);
        fall.setToY(height + 30);
        repeat(fall);
        // Each piece starts at another height; the position is set last, since the settings above reset it.
        fall.jumpTo(Duration.seconds(random.nextDouble() * height / 40));
        getChildren().add(piece);
    }

    private void repeat(Transition animation) {
        animation.setInterpolator(Interpolator.LINEAR);
        animation.setCycleCount(Animation.INDEFINITE);
        animations.add(animation);
    }

    /** Draws a snowflake with six arms. */
    private static Group flake(double size) {
        Group flake = new Group();
        for (int i = 0; i < 6; i++) {
            Group arm = new Group(
                    new Line(0, 0, 0, -size),
                    new Line(0, -size * 0.6, -size * 0.28, -size * 0.88),
                    new Line(0, -size * 0.6, size * 0.28, -size * 0.88));
            arm.getChildren().forEach(line -> line.getStyleClass().add("newyear-flake"));
            arm.getTransforms().add(new Rotate(60 * i, 0, 0));
            flake.getChildren().add(arm);
        }
        return flake;
    }
}
