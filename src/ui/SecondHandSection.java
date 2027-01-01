package ui;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import model.Product;
import util.I18n;
import util.Motion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Presents second-hand products next to a large photo.
 */
public class SecondHandSection extends HBox {

    /** @param products second-hand products to show */
    public SecondHandSection(List<Product> products) {
        getStyleClass().add("second-hand");
        PhotoScene photo = new PhotoScene("second_hand.jpg", 2000, 1500, 0.45, 0.3);

        Label title = Ui.thin(new Label(I18n.t("reborn.title")), 36);
        Label text = Ui.thin(new Label(I18n.t("reborn.text")), 15);
        text.setWrapText(true);
        text.setMaxWidth(420);
        text.setMinHeight(Region.USE_PREF_SIZE);
        HBox tiles = new HBox(6);
        for (Product product : products) tiles.getChildren().add(tile(product));
        VBox.setVgrow(tiles, Priority.ALWAYS);
        VBox right = new VBox(10, Ui.thin(new Label(I18n.t("reborn.note")), 13), title, text, tiles);

        right.setCache(true); // Drawn once and then only moved while the page scrolls.
        for (Region half : List.of(photo, right)) {
            // The same width for both halves, whatever they contain.
            half.setMinWidth(0);
            half.setPrefWidth(100);
            HBox.setHgrow(half, Priority.ALWAYS);
        }
        getChildren().addAll(photo, right);
    }

    private static VBox tile(Product product) {
        StackPane area = new StackPane();
        area.getStyleClass().add("second-hand-tile");
        area.setMinSize(0, 0);
        ImageView picture = Ui.picture(product.getImageBytes(), 320, 240);
        picture.fitWidthProperty().bind(area.widthProperty().multiply(0.96));
        picture.fitHeightProperty().bind(area.heightProperty().multiply(0.8));

        Button open = Ui.button("", "second-hand-open", () -> ProductCard.open(product));
        open.setGraphic(picture);
        open.setAccessibleText(product.getName());
        open.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        open.setMinSize(0, 0);
        Button add = Ui.squareAdd(product);
        StackPane.setAlignment(add, Pos.BOTTOM_RIGHT);
        area.getChildren().addAll(open, add);

        HBox prices = new HBox(8, Ui.thin(new Label(Ui.money(product.getSalePrice())), 13));
        if (product.isOnSale()) {
            BigDecimal rate = BigDecimal.ONE.subtract(
                    product.getSalePrice().divide(product.getEffectivePrice(), 4, RoundingMode.HALF_UP));
            badge(area, "−" + I18n.t("campaign.percent", rate.movePointRight(2).setScale(0, RoundingMode.HALF_UP)));
            prices.getChildren().add(Ui.label(Ui.money(product.getEffectivePrice()), "old-price"));
        } else if (product.isLowStock()) {
            badge(area, I18n.t("reborn.left", product.getStock()));
        }
        area.setOnMouseEntered(e -> Motion.scale(picture, 1.06));
        area.setOnMouseExited(e -> Motion.scale(picture, 1));

        VBox tile = new VBox(4, area, Ui.thin(new Label(product.getName()), 13), prices);
        VBox.setVgrow(area, Priority.ALWAYS);
        tile.setPrefWidth(100);
        HBox.setHgrow(tile, Priority.ALWAYS);
        return tile;
    }

    private static void badge(StackPane area, String text) {
        Label badge = Ui.label(text, "round-badge");
        StackPane.setAlignment(badge, Pos.TOP_RIGHT);
        area.getChildren().add(badge);
    }
}
