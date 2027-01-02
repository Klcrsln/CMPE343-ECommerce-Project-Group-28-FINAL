package controller;

import dao.SocialGameDAO;
import dao.StoryDAO;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.InvalidationListener;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleBinding;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;
import model.Product;
import model.Story;
import model.User;
import service.ProductService;
import ui.Avatar;
import ui.Navigator;
import ui.ProductCard;
import ui.Ui;
import util.I18n;
import util.UndoManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows the stories of the sellers one after another. Every story stays for a few seconds; holding the mouse button
 * or writing an answer stops the time.
 */
public class StoryController {

    private static final Duration LENGTH = Duration.seconds(6);

    @FXML private StackPane root;
    @FXML private StackPane card;
    @FXML private ImageView photo;
    @FXML private Region touch;
    @FXML private HBox bars;
    @FXML private StackPane avatar;
    @FXML private Hyperlink nameLink;
    @FXML private Label timeLabel;
    @FXML private Label captionLabel;
    @FXML private Button productButton;
    @FXML private HBox replyRow;
    @FXML private TextField replyField;
    @FXML private HBox ownerRow;
    @FXML private Label viewsLabel;
    @FXML private Button highlightButton;
    @FXML private Button backButton;
    @FXML private Button nextButton;

    private final StoryDAO dao = new StoryDAO();
    private final User user = Navigator.getCurrentUser();
    private final Timeline time = new Timeline();
    /** Stops the time while the user writes an answer, also when another window is in front. */
    private final InvalidationListener focusMoved = o -> {
        if (writing()) pause();
        else resume();
    };
    private List<Story> stories;
    private int index;
    private long pressedAt;
    private Runnable closed;

    @FXML
    public void initialize() {
        DoubleBinding height = Bindings.createDoubleBinding(
                () -> Math.min(820, Math.max(300, root.getHeight() - 40)), root.heightProperty());
        card.minHeightProperty().bind(height);
        card.maxHeightProperty().bind(height);
        card.minWidthProperty().bind(height.multiply(2 / 3.0));
        card.maxWidthProperty().bind(height.multiply(2 / 3.0));
        photo.fitHeightProperty().bind(height);
        photo.fitWidthProperty().bind(height.multiply(2 / 3.0));
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(card.widthProperty());
        clip.heightProperty().bind(card.heightProperty());
        clip.setArcWidth(24);
        clip.setArcHeight(24);
        card.setClip(clip);

        root.addEventFilter(KeyEvent.KEY_PRESSED, this::useKey);
        // The time also ends if the window shows something else, for example the login page.
        root.sceneProperty().addListener((obs, old, scene) -> {
            if (old != null) old.focusOwnerProperty().removeListener(focusMoved);
            if (scene != null) scene.focusOwnerProperty().addListener(focusMoved);
            else time.stop();
        });
    }

    /**
     * Starts with one of the stories.
     *
     * @param stories all visible stories in their order
     * @param start   position of the first story to show
     * @param closed  called after the last story or when the user closes the stories
     */
    public void open(List<Story> stories, int start, Runnable closed) {
        this.stories = new ArrayList<>(stories);
        this.closed = closed;
        index = start;
        root.requestFocus();
        show();
    }

    private void show() {
        time.stop();
        if (index < 0) index = 0;
        if (index >= stories.size()) {
            close();
            return;
        }
        Story story = stories.get(index);
        boolean own = story.getSellerId() == user.getUserId();
        boolean[] found = new boolean[1];
        Ui.attempt(() -> {
            byte[] image = dao.readImage(story.getStoryId());
            if (image == null) return;
            found[0] = true;
            photo.setImage(Ui.image(image));
            dao.markSeen(story.getStoryId(), user.getUserId());
            if (own) viewsLabel.setText(I18n.t("story.views", dao.countViews(story.getStoryId())));
        });
        // The seller may have deleted the story meanwhile.
        if (!found[0]) {
            stories.remove(index);
            show();
            return;
        }
        avatar.getChildren().setAll(Avatar.of(story.getSellerId(), story.getSellerName(), 36));
        nameLink.setText(story.getSellerName());
        timeLabel.setText(Ui.ago(story.getCreatedAt()));
        captionLabel.setText(story.getCaption());
        Ui.show(!story.getCaption().isEmpty(), captionLabel);
        productButton.setText(I18n.t("story.toproduct"));
        Ui.show(story.getProductId() != null, productButton);
        replyField.clear();
        replyField.setPromptText(I18n.t("story.reply", story.getSellerName()));
        Ui.show(!own && user.canShop(), replyRow);
        Ui.show(own, ownerRow);
        showHighlight(story);
        backButton.setDisable(index == 0);
        nextButton.setDisable(index == stories.size() - 1);
        startTime(story.getSellerId());
    }

    /** Draws one bar for each story of the seller and fills the current one. */
    private void startTime(int sellerId) {
        bars.getChildren().clear();
        for (int i = 0; i < stories.size(); i++) {
            if (stories.get(i).getSellerId() != sellerId) continue;
            ProgressBar bar = new ProgressBar(i < index ? 1 : 0);
            bar.getStyleClass().add("story-bar");
            bar.setMinWidth(0);
            bar.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(bar, Priority.ALWAYS);
            bars.getChildren().add(bar);
            if (i == index) time.getKeyFrames().setAll(
                    new KeyFrame(Duration.ZERO, new KeyValue(bar.progressProperty(), 0)),
                    new KeyFrame(LENGTH, e -> next(), new KeyValue(bar.progressProperty(), 1)));
        }
        time.playFromStart();
    }

    @FXML
    public void next() {
        index++;
        show();
    }

    @FXML
    public void previous() {
        index--;
        show();
    }

    /** The left third of the photo leads back, the rest leads on. */
    @FXML
    public void turn(MouseEvent e) {
        // Holding the button only stops the time.
        if (System.currentTimeMillis() - pressedAt > 400) return;
        // A click beside the answer field only leaves it.
        if (writing()) root.requestFocus();
        else if (e.getX() < touch.getWidth() / 3) previous();
        else next();
    }

    @FXML
    public void pause() {
        pressedAt = System.currentTimeMillis();
        time.pause();
    }

    @FXML
    public void resume() {
        if (time.getStatus() == Animation.Status.PAUSED && !writing()) time.play();
    }

    private boolean writing() {
        return root.getScene() != null && root.getScene().getFocusOwner() == replyField;
    }

    private void useKey(KeyEvent e) {
        if (e.getCode() == KeyCode.ESCAPE) close();
        else if (writing()) return;
        else if (e.getCode() == KeyCode.LEFT) previous();
        else if (e.getCode() == KeyCode.RIGHT) next();
        else return;
        e.consume();
    }

    @FXML
    public void reply() {
        String text = replyField.getText().trim();
        if (text.isEmpty()) return;
        Story story = stories.get(index);
        SocialGameDAO messages = new SocialGameDAO();
        Ui.attempt(() -> {
            int id = messages.sendMessage(user.getUserId(), story.getSellerId(), story.getProductId(), text);
            replyField.clear();
            root.requestFocus();
            UndoManager.record(user, "MESSAGE_SEND", I18n.t("done.question", story.getSellerName()),
                    () -> UndoManager.require(messages.deleteMessage(user.getUserId(), id)));
        });
    }

    private void showHighlight(Story story) {
        highlightButton.setText(I18n.t(story.isHighlight() ? "story.unhighlight" : "story.highlight"));
    }

    /** Keeps the story on the profile or takes it off the profile. */
    @FXML
    public void highlight() {
        Story story = stories.get(index);
        boolean now = !story.isHighlight();
        Ui.attempt(() -> {
            changeHighlight(story, now);
            UndoManager.record(user, "STORY_HIGHLIGHT", I18n.t(now ? "done.highlight" : "done.unhighlight"),
                    () -> changeHighlight(story, !now));
        });
    }

    private void changeHighlight(Story story, boolean highlight) throws Exception {
        UndoManager.require(dao.setHighlight(user.getUserId(), story.getStoryId(), highlight));
        story.setHighlight(highlight);
        if (index < stories.size() && stories.get(index) == story) showHighlight(story);
    }

    @FXML
    public void delete() {
        Story story = stories.get(index);
        Ui.attempt(() -> {
            UndoManager.require(dao.setActive(user.getUserId(), story.getStoryId(), false));
            stories.remove(index);
            show();
            UndoManager.record(user, "STORY_DELETE", I18n.t("done.story.delete"),
                    () -> UndoManager.require(dao.setActive(user.getUserId(), story.getStoryId(), true)));
        });
    }

    @FXML
    public void openProduct() {
        int productId = stories.get(index).getProductId();
        close();
        Ui.attempt(() -> {
            Product product = new ProductService().findById(productId);
            ProductCard.open(product);
        });
    }

    @FXML
    public void openSeller() {
        int sellerId = stories.get(index).getSellerId();
        close();
        SellerProfileController.open(sellerId);
    }

    @FXML
    public void close() {
        time.stop();
        if (root.getParent() == null) return;
        ((StackPane) root.getParent()).getChildren().remove(root);
        closed.run();
    }
}
