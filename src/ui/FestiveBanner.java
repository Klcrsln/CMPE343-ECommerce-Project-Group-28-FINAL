package ui;

import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.text.Font;
import javafx.scene.transform.Scale;
import javafx.scene.transform.Shear;
import javafx.util.Duration;
import model.Product;
import util.I18n;
import util.Motion;

import java.time.LocalDate;
import java.time.Month;
import java.util.Random;

/**
 * Wide New Year banner for the gift set of HepsiTrend. The candle flame of the photo burns
 * and the lights of the tree twinkle while the banner is on the screen.
 */
public class FestiveBanner extends StackPane {

    /** Point of the photo where the flame touches the wick. */
    private static final double WICK_X = 716;
    private static final double WICK_Y = 481;
    /** Milliseconds between two shapes of the flame. */
    private static final double FLICKER = 180;
    /** Lights of the tree that twinkle. */
    private static final double[][] LIGHTS = {
            {973, 20}, {1174, 18}, {1010, 8}, {817, 10}, {767, 139}, {716, 200}, {713, 14}, {890, 53},
            {825, 250}, {783, 250}, {638, 405}, {621, 451}, {833, 320}, {765, 335}, {801, 68}, {622, 219},
            {688, 326}, {640, 118}, {749, 192}, {562, 432}, {881, 345}, {587, 323}, {663, 86}, {738, 152},
            {1315, 439}, {1296, 14}, {1417, 320}, {1408, 249}, {1350, 138}, {1348, 335}, {1384, 68},
            {1366, 250}, {1449, 404}, {1434, 479}, {1454, 202}, {1333, 192}};

    private final Random random = new Random();
    private final PhotoScene photo = new PhotoScene("advent_banner.jpg", 1492, 639, 1, 0.5);
    private final Circle glow = PhotoScene.light(WICK_X, WICK_Y - 18, 130, Color.rgb(255, 200, 110, 0.4));
    private final Scale stretch = new Scale(1, 1, WICK_X, WICK_Y);
    private final Shear lean = new Shear(0, 0, WICK_X, WICK_Y);

    /** @param product gift set that the banner offers */
    public FestiveBanner(Product product) {
        getStyleClass().add("festive");
        setMinWidth(0);

        photo.add(glow);
        ImageView fire = photo.addPicture("advent_flame.png", 699, 443, 29, 39);
        fire.getTransforms().addAll(lean, stretch);
        for (double[] place : LIGHTS) twinkle(place[0], place[1]);

        Region shade = new Region();
        shade.getStyleClass().add("festive-shade");
        VBox text = text(product);
        getChildren().addAll(photo, shade, text);

        photo.repeat(new Timeline(new KeyFrame(Duration.millis(FLICKER), e -> flicker())));
        Motion.stagger(text.getChildren(), 250, 130);
    }

    private VBox text(Product product) {
        LocalDate today = LocalDate.now();
        int year = today.getMonth() == Month.DECEMBER ? today.getYear() + 1 : today.getYear();
        HBox links = new HBox(26,
                thin(Ui.link(I18n.t("festive.view"), () -> ProductCard.open(product)), 1),
                thin(Ui.link(I18n.t("festive.add"), () -> CartActions.add(product, 1)), 1));
        VBox text = new VBox(
                thin(new Label(Ui.spaced(I18n.t("festive.brand"))), 0.95),
                thin(new Label(Ui.spaced(I18n.t("festive.year", String.valueOf(year)))), 0.95),
                thin(new Label(I18n.t("festive.title")), 5.2),
                thin(new Label(I18n.t("festive.text", Ui.money(product.getSalePrice()))), 1.25),
                links);
        text.setAlignment(Pos.CENTER_LEFT);
        text.setMaxWidth(Region.USE_PREF_SIZE);
        text.getStyleClass().add("festive-text");
        StackPane.setAlignment(text, Pos.CENTER_LEFT);
        text.setCache(true); // Large letters are slow to draw again in every frame.
        return text;
    }

    /** Gives a text the campaign font, or the title font if it is large; its size follows the width of the banner. */
    private Labeled thin(Labeled node, double size) {
        String font = size > 2 ? Ui.TITLE_FONT : Ui.TEXT_FONT;
        node.fontProperty().bind(Bindings.createObjectBinding(
                () -> new Font(font, size * Math.max(11, Math.min(17, getWidth() / 90))), widthProperty()));
        return node;
    }

    private void twinkle(double x, double y) {
        Circle light = PhotoScene.light(x, y, 15, Color.rgb(255, 222, 150, 0.95));
        photo.glimmer(light, 0, between(1.2, 3.4), between(0, 4));
        photo.add(light);
    }

    /** Moves the flame to a new random shape. */
    private void flicker() {
        new Timeline(PhotoScene.FRAMES, new KeyFrame(Duration.millis(FLICKER),
                new KeyValue(stretch.xProperty(), between(0.90, 1.08), Interpolator.EASE_BOTH),
                new KeyValue(stretch.yProperty(), between(0.84, 1.16), Interpolator.EASE_BOTH),
                new KeyValue(lean.xProperty(), between(-0.13, 0.13), Interpolator.EASE_BOTH),
                new KeyValue(glow.opacityProperty(), between(0.55, 1), Interpolator.EASE_BOTH))).play();
    }

    private double between(double low, double high) {
        return low + random.nextDouble() * (high - low);
    }
}
