package ui;

import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.Shape;
import model.ProductBadge;
import util.I18n;

/**
 * Slightly turned round sticker such as "best seller", drawn with plain JavaFX shapes.
 */
public class ProductSticker extends StackPane {

    private static final String STAR = "M5 0 6.5 3.4 10 3.8 7.4 6.2 8.1 9.8 5 8 1.9 9.8 2.6 6.2 0 3.8 3.5 3.4Z";
    private static final String BOLT = "M7 0 0 8H4L2.5 14 10 5H5.8Z";

    /**
     * @param badge kind of the sticker
     * @param size  diameter in pixels
     */
    public ProductSticker(ProductBadge badge, double size) {
        String kind = badge.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        getStyleClass().addAll("sticker", "sticker-" + kind);
        setMinSize(size, size);
        setMaxSize(size, size);
        setMouseTransparent(true);
        setRotate(-10);

        Shape back = badge == ProductBadge.BEST_SELLER ? seal(size / 2) : new Circle(size / 2);
        back.getStyleClass().add("sticker-back");
        Circle ring = new Circle(size * 0.42);
        ring.getStyleClass().add("sticker-ring");

        VBox text = new VBox();
        text.getStyleClass().add("sticker-text");
        if (badge == ProductBadge.SUPER_DEAL) text.getChildren().add(icon(BOLT));
        if (badge == ProductBadge.GOOD_VALUE) text.getChildren().add(icon(STAR));
        for (String line : I18n.t("badge." + badge.name()).split("\\|")) {
            Label label = new Label(line);
            label.setMinSize(USE_PREF_SIZE, USE_PREF_SIZE);
            // Long words get smaller letters, so that every line stays inside the ring.
            label.setStyle("-fx-font-size: " + Math.min(size * 0.175, size * 1.2 / line.length()) + "px;");
            text.getChildren().add(label);
        }
        getChildren().addAll(back, ring, text);
    }

    private static SVGPath icon(String shape) {
        SVGPath icon = new SVGPath();
        icon.setContent(shape);
        icon.getStyleClass().add("sticker-icon");
        return icon;
    }

    /** Creates a circle with a wavy edge. */
    private static Polygon seal(double radius) {
        Polygon seal = new Polygon();
        for (int i = 0; i < 96; i++) {
            double angle = Math.PI * 2 * i / 96;
            double r = radius * (0.96 + 0.04 * Math.cos(angle * 16));
            seal.getPoints().addAll(r * Math.cos(angle), r * Math.sin(angle));
        }
        return seal;
    }
}
