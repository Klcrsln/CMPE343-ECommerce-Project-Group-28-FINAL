package ui;

import controller.ProductDetailController;
import dao.FavoritesDAO;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import model.Product;
import util.I18n;
import util.Motion;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Marketplace product card: bordered frame, image with badge, 2-line title, rating, price and quick add-to-cart.
 */
public class ProductCard extends VBox {

    /**
     * Builds the marketplace product card.
     *
     * @param product product to show
     * @param width   card width in pixels
     */
    public ProductCard(Product product, double width) {
        this(product, width, false);
    }

    /**
     * Builds the marketplace product card with optional favorite state.
     */
    public ProductCard(Product product, double width, boolean initiallyFavorited) {
        getStyleClass().addAll("product-card", "hb-card");
        setPrefWidth(width);
        setMaxWidth(width);
        setFocusTraversable(true);
        setCache(true); // A card is drawn once and then only moved while the page scrolls.

        ImageView picture = Ui.picture(product.getImageBytes(), width * 0.78, width * 0.58);
        StackPane tile = new StackPane(picture);
        tile.getStyleClass().add("hb-card-media");
        tile.setPrefHeight(width * 0.72);

        String notice = notice(product);
        if (notice != null) {
            Label tag = Ui.label(notice, "tag", product.isLowStock() ? "tag-warning" : "tag-plain");
            StackPane.setAlignment(tag, Pos.TOP_RIGHT);
            tile.getChildren().add(tag);
        }
        if (product.getBadge() != null) {
            ProductSticker sticker = new ProductSticker(product.getBadge(), 70);
            StackPane.setAlignment(sticker, Pos.TOP_LEFT);
            tile.getChildren().add(sticker);
        }

        boolean own = Navigator.getCurrentUser() != null
                && Navigator.getCurrentUser().getUserId() == product.getSellerId();
        // Sellers cannot raise the favorites of their own products, but an old one can be removed.
        if (Navigator.getCurrentUser() != null && Navigator.getCurrentUser().canShop() && (!own || initiallyFavorited)) {
            boolean[] fav = {initiallyFavorited};
            Button[] holder = new Button[1];
            Button favBtn = Ui.button(fav[0] ? "♥" : "♡", "fav-button", () -> {
                int uid = Navigator.getCurrentUser().getUserId();
                FavoritesDAO fdao = new FavoritesDAO();
                boolean added = !fav[0];
                boolean changed = fdao.setFavorite(uid, product.getProductId(), added);
                fav[0] = added;
                holder[0].setText(added ? "♥" : "♡");
                Motion.pulse(holder[0]);
                // Another window may have done the same already; then there is nothing to undo here.
                if (!changed) return;
                util.UndoManager.record(Navigator.getCurrentUser(), "FAVORITE_TOGGLE",
                        I18n.t(added ? "done.fav.add" : "done.fav.remove", product.getName()),
                        () -> util.UndoManager.require(fdao.setFavorite(uid, product.getProductId(), !added)));
            });
            holder[0] = favBtn;
            favBtn.setOnMouseClicked(e -> e.consume());
            StackPane.setAlignment(favBtn, Pos.BOTTOM_RIGHT);
            tile.getChildren().add(favBtn);
        }

        Label name = Ui.label(product.getName(), "product-name");
        name.setWrapText(true);
        name.setMinHeight(34);
        name.setMaxHeight(36);

        HBox ratingRow = new HBox(4);
        ratingRow.setAlignment(Pos.CENTER_LEFT);
        if (product.getRatingCount() > 0) {
            ratingRow.getChildren().addAll(
                    Ui.label("★", "stars"),
                    Ui.label(String.format("%.1f (%d)", product.getRatingAvg(), product.getRatingCount()), "muted"));
        } else {
            ratingRow.getChildren().add(Ui.label(I18n.category(product.getMainCategory()), "muted"));
        }

        VBox priceCol = new VBox(2);
        if (product.isOnSale() && product.getEffectivePrice().signum() > 0) {
            int pct = BigDecimal.ONE.subtract(product.getSalePrice()
                    .divide(product.getEffectivePrice(), 4, RoundingMode.HALF_UP))
                    .multiply(BigDecimal.valueOf(100)).intValue();
            HBox oldRow = new HBox(5,
                    Ui.label(Ui.money(product.getEffectivePrice()), "old-price"),
                    Ui.label("%" + Math.max(1, pct), "hb-discount-badge"));
            oldRow.setAlignment(Pos.CENTER_LEFT);
            priceCol.getChildren().add(oldRow);
        }
        priceCol.getChildren().add(Ui.label(Ui.money(product.getSalePrice()), "price", product.isOnSale() ? "sale" : "no-sale"));
        HBox.setHgrow(priceCol, Priority.ALWAYS);

        Button add = Ui.button("+", "add-button", () -> CartActions.add(product, 1));
        add.setAccessibleText(I18n.t("product.addcart"));
        add.setDisable(own || product.getStock() <= 0);

        HBox bottomRow = new HBox(8, priceCol, add);
        bottomRow.setAlignment(Pos.BOTTOM_LEFT);

        VBox body = new VBox(6, name, ratingRow, bottomRow);
        body.getStyleClass().add("hb-card-body");

        getChildren().addAll(tile, body);

        setOnMouseEntered(e -> Motion.scale(picture, 1.07));
        setOnMouseExited(e -> Motion.scale(picture, 1));
        setOnMouseClicked(e -> open(product));
        setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) open(product);
        });
        add.setOnMouseClicked(e -> e.consume());
    }

    private static String notice(Product p) {
        if (p.getStock() <= 0) return I18n.t("product.outofstock");
        if (p.isLowStock()) return I18n.t("product.last", p.getStock());
        return "SECONDHAND".equals(p.getCondition()) ? I18n.t("product.secondhand") : null;
    }

    /** Opens the detail page of a product. */
    public static void open(Product product) {
        Navigator.go("ProductDetail", (ProductDetailController c) -> c.setProduct(product));
    }
}
