package ui;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import util.Motion;

/**
 * Campaign poster of the shop: a photo that fills the banner, with the text on its calm left side.
 */
public class CampaignBanner extends StackPane {

    private final VBox text = new VBox(10);

    /**
     * @param photo name of the photo, such as {@code banner_home.jpg}
     * @param dark  true if the photo is dark, so that the text must be light
     * @param title headline of the campaign
     */
    public CampaignBanner(String photo, boolean dark, String title) {
        getStyleClass().addAll("poster", dark ? "poster-dark" : "poster-light");
        Region shade = new Region();
        shade.getStyleClass().add("poster-shade");

        text.setAlignment(Pos.CENTER_LEFT);
        text.getStyleClass().add("poster-text");
        text.maxWidthProperty().bind(widthProperty().multiply(0.5));
        StackPane.setAlignment(text, Pos.CENTER_LEFT);
        getChildren().addAll(Ui.photo(photo, 0), shade, text);
        add(Ui.label(title, "poster-title"));
    }

    /** Adds a row below the previous ones. */
    public void add(Node row) {
        if (row instanceof Label) ((Label) row).setWrapText(true);
        ((Region) row).setMinHeight(Region.USE_PREF_SIZE);
        text.getChildren().add(row);
    }

    /**
     * Adds the discount as a large number with two short lines next to it.
     *
     * @param percent text of the number, such as {@code %12}
     * @param first   upper line
     * @param second  lower line
     */
    public void addDiscount(String percent, String first, String second) {
        VBox lines = new VBox(Ui.label(first, "poster-off"), Ui.label(second, "poster-note"));
        lines.setAlignment(Pos.CENTER_LEFT);
        lines.setMinWidth(Region.USE_PREF_SIZE);
        Label number = Ui.label(percent, "poster-percent");
        number.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(8, number, lines);
        row.setAlignment(Pos.CENTER_LEFT);
        add(row);
    }

    /** Lets the rows enter one after another. */
    public void play() {
        Motion.stagger(text.getChildren(), 120, 80);
    }
}
