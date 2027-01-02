package ui;

import dao.StoryDAO;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.ImagePattern;
import javafx.scene.shape.Circle;
import model.Story;
import model.User;
import util.I18n;

import java.io.ByteArrayInputStream;
import java.util.List;

/**
 * Rows of round pictures that open stories. An orange ring means that something is new.
 */
public final class StoryRow {

    private static final double SIZE = 50;
    private static final double HIGHLIGHT_SIZE = 72;

    private StoryRow() {
    }

    /**
     * Shows one picture for each followed seller with a story.
     *
     * @param row     area of the row
     * @param stories visible stories, the ones of one seller together
     * @param user    signed-in user; a seller starts the row and can add a story
     */
    public static void fill(HBox row, List<Story> stories, User user) {
        row.getChildren().clear();
        if (user.canSell()) row.getChildren().add(ownTile(row, stories, user));
        int last = user.getUserId();
        for (Story story : stories) {
            if (story.getSellerId() == last || story.getSellerId() == user.getUserId()) continue;
            last = story.getSellerId();
            int start = firstNew(stories, last);
            Node picture = Avatar.of(last, story.getSellerName(), SIZE);
            row.getChildren().add(tile(ring(picture, !stories.get(start).isSeen()), story.getSellerName().split(" ")[0],
                    () -> Navigator.openStories(stories, start)));
        }
        if (row.getChildren().isEmpty()) row.getChildren().add(Ui.label(I18n.t("story.none"), "muted"));
    }

    /** Shows the stories a seller keeps on the profile, each with its own photo. */
    public static void fillHighlights(HBox row, List<Story> stories) throws Exception {
        row.getChildren().clear();
        StoryDAO dao = new StoryDAO();
        for (int i = 0; i < stories.size(); i++) {
            Story story = stories.get(i);
            int start = i;
            byte[] photo = dao.readImage(story.getStoryId());
            if (photo == null) continue;
            Image image = new Image(new ByteArrayInputStream(photo), HIGHLIGHT_SIZE * 2, 0, true, true);
            // The square in the middle of the photo fills the circle.
            double height = image.getHeight() / image.getWidth();
            Circle picture = new Circle(HIGHLIGHT_SIZE / 2, new ImagePattern(image, 0, (1 - height) / 2, 1, height, true));
            row.getChildren().add(tile(ring(picture, !story.isSeen()), story.getCaption(),
                    () -> Navigator.openStories(stories, start)));
        }
    }

    /** The seller's own picture opens the own stories; the plus adds a new one. */
    private static VBox ownTile(HBox row, List<Story> stories, User user) {
        int first = -1;
        for (int i = stories.size() - 1; i >= 0; i--) {
            if (stories.get(i).getSellerId() == user.getUserId()) first = i;
        }
        int start = first;
        Label plus = Ui.label("+", "story-plus");
        plus.setOnMouseClicked(e -> {
            e.consume();
            StoryComposer.choosePhoto(row);
        });
        StackPane.setAlignment(plus, Pos.BOTTOM_RIGHT);
        StackPane picture = ring(Avatar.of(user.getUserId(), user.getFullName(), SIZE), start >= 0);
        picture.getChildren().add(plus);
        return tile(picture, I18n.t(start < 0 ? "story.add" : "story.own"), () -> {
            if (start < 0) StoryComposer.choosePhoto(row);
            else Navigator.openStories(stories, start);
        });
    }

    /** Position of the first story the user has not seen, or of the seller's first story. */
    private static int firstNew(List<Story> stories, int sellerId) {
        int first = -1;
        for (int i = 0; i < stories.size(); i++) {
            if (stories.get(i).getSellerId() != sellerId) continue;
            if (!stories.get(i).isSeen()) return i;
            if (first < 0) first = i;
        }
        return first;
    }

    private static StackPane ring(Node picture, boolean fresh) {
        StackPane ring = new StackPane(picture);
        ring.getStyleClass().addAll("story-ring", fresh ? "story-new" : "story-seen");
        ring.setMaxSize(StackPane.USE_PREF_SIZE, StackPane.USE_PREF_SIZE);
        return ring;
    }

    private static VBox tile(StackPane picture, String text, Runnable action) {
        Label label = Ui.label(text, "story-label");
        VBox tile = new VBox(4, picture, label);
        tile.setAlignment(Pos.TOP_CENTER);
        tile.getStyleClass().add("clickable");
        tile.setOnMouseClicked(e -> action.run());
        // Long names are cut off at the width of the picture.
        tile.setMinWidth(VBox.USE_PREF_SIZE);
        label.maxWidthProperty().bind(picture.widthProperty());
        label.setPrefWidth(0);
        label.minWidthProperty().bind(picture.widthProperty());
        return tile;
    }
}
