package ui;

import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;
import model.Product;
import util.I18n;

import java.util.List;

/**
 * Presents the desk collection of HepsiTrend: a large photo on the left, its products on the right.
 * The lamp of the photo glows and the coffee steams.
 */
public class CollectionSection extends HBox {

    /**
     * @param products products of the collection; the last one is the whole set
     */
    public CollectionSection(List<Product> products) {
        getStyleClass().add("collection");
        PhotoScene photo = photo();
        VBox panel = panel(products);
        for (Region half : List.of(photo, panel)) {
            // The same width for both halves, whatever they contain.
            half.setMinWidth(0);
            half.setPrefWidth(100);
            HBox.setHgrow(half, Priority.ALWAYS);
        }
        getChildren().addAll(photo, panel);
    }

    private static PhotoScene photo() {
        PhotoScene photo = new PhotoScene("collection_desk.jpg", 1046, 1046, 0.4, 0.6);
        Circle lamp = PhotoScene.light(315, 260, 260, Color.rgb(255, 214, 140, 0.38));
        photo.glimmer(lamp, 0.15, 3.5, 0);
        photo.add(lamp);

        int clouds = 7;
        for (int i = 0; i < clouds; i++) {
            Circle steam = PhotoScene.light(640 + i % 3 * 18, 520, 34, Color.rgb(255, 255, 255, 0.30));
            steam.setOpacity(0);
            double side = i % 2 == 0 ? 16 : -16;
            Timeline rise = new Timeline(PhotoScene.FRAMES,
                    new KeyFrame(Duration.ZERO, new KeyValue(steam.opacityProperty(), 0),
                            new KeyValue(steam.translateYProperty(), 0), new KeyValue(steam.translateXProperty(), 0),
                            new KeyValue(steam.scaleXProperty(), 0.5)),
                    new KeyFrame(Duration.seconds(1.4), new KeyValue(steam.opacityProperty(), 1)),
                    new KeyFrame(Duration.seconds(2.8), new KeyValue(steam.translateXProperty(), side, Interpolator.EASE_BOTH)),
                    new KeyFrame(Duration.seconds(5.6), new KeyValue(steam.opacityProperty(), 0),
                            new KeyValue(steam.translateYProperty(), -170),
                            new KeyValue(steam.translateXProperty(), -side / 2, Interpolator.EASE_BOTH),
                            new KeyValue(steam.scaleXProperty(), 1.3)));
            photo.repeat(rise);
            rise.jumpTo(Duration.seconds(5.6 * i / clouds));
            photo.add(steam);
        }
        return photo;
    }

    private static VBox panel(List<Product> products) {
        Label text = Ui.thin(new Label(I18n.t("collection.text")), 15);
        text.setWrapText(true);
        text.setMinHeight(USE_PREF_SIZE);
        HBox facts = new HBox(fact("material"), fact("color"), fact("set"));
        facts.getStyleClass().add("collection-facts");
        VBox rows = new VBox();
        for (Product product : products) rows.getChildren().add(row(product));

        VBox panel = new VBox(Ui.thin(new Label(I18n.t("collection.note")), 13),
                Ui.thin(new Label(I18n.t("collection.title")), 44), text, facts, rows,
                Ui.thin(Ui.link(I18n.t("collection.view"), () -> ProductCard.open(products.get(products.size() - 1))), 12));
        panel.setAlignment(Pos.CENTER_LEFT);
        panel.getStyleClass().add("collection-panel");
        panel.setCache(true); // Keeps the scrolling smooth: the panel is drawn once and then only moved.
        return panel;
    }

    private static VBox fact(String key) {
        VBox fact = new VBox(2, Ui.thin(new Label(I18n.t("collection." + key)), 11),
                Ui.thin(new Label(I18n.t("collection." + key + ".value")), 13));
        fact.setPrefWidth(100);
        HBox.setHgrow(fact, Priority.ALWAYS);
        return fact;
    }

    private static HBox row(Product product) {
        StackPane picture = new StackPane(Ui.picture(product.getImageBytes(), 46, 40));
        picture.getStyleClass().add("collection-picture");
        // The picture and the name open the product; the button on the right adds it to the cart.
        Button open = Ui.button(product.getName(), "collection-name", () -> ProductCard.open(product));
        open.setGraphic(picture);
        open.setMinWidth(0);
        open.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(open, Priority.ALWAYS);
        Label price = Ui.thin(new Label(Ui.money(product.getSalePrice())), 14);
        price.setMinWidth(USE_PREF_SIZE);
        HBox row = new HBox(14, Ui.thin(open, 14), price, Ui.squareAdd(product));
        row.setMinWidth(0);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("collection-row");
        return row;
    }
}
