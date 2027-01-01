package ui;

import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import javafx.util.Duration;
import util.I18n;
import util.Motion;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * "I am not a robot" question of the login form. One of five small games is chosen at random;
 * after a wrong answer or a click on "change" a different game follows.
 */
public class Captcha extends VBox {

    private enum Game { DRAG, PICK, COUNT, ORDER, TURN }

    private static final double PIECE_START = 8;
    private static final String BAG = "M6 8h12l1 12H5zM9 10V7a3 3 0 0 1 6 0v3";
    private static final String TICK = "M5 13l5 5L20 7";
    /** Product photos that are easy to recognize; each has a name in the message files. */
    private static final int[] KNOWN = {7, 9, 11, 15, 18, 20, 26, 29, 31, 32, 35, 45};
    /** Product photos that clearly have a top and a bottom. */
    private static final int[] STANDING = {2, 7, 11, 15, 33, 35};

    private final Random random = new Random();
    private final Label hint = Ui.label("", "muted");
    private final StackPane area = new StackPane();
    private final Hyperlink other = new Hyperlink(I18n.t("captcha.other"));
    private Runnable onSolved = () -> { };
    private Game game;
    private boolean solved;

    /** Creates the question; the game is drawn as soon as the width is known. */
    public Captcha() {
        super(6);
        other.setMinWidth(USE_PREF_SIZE);
        other.setOnAction(e -> next());
        area.getStyleClass().add("captcha");
        area.setMinHeight(64);
        area.setPrefHeight(64);
        HBox top = new HBox(8, hint, Ui.spacer(), other);
        top.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(top, area);
        // The games are laid out for the width of the area; a solved one stays solved when the width changes.
        area.widthProperty().addListener((obs, old, width) -> {
            if (!solved) next();
        });
    }

    /** @return true if the current question was answered */
    public boolean isSolved() {
        return solved;
    }

    /** @param action called after the right answer */
    public void setOnSolved(Runnable action) {
        onSolved = action;
    }

    /** Asks a new question of another kind. */
    public final void next() {
        List<Game> games = new ArrayList<>(List.of(Game.values()));
        games.remove(game);
        game = games.get(random.nextInt(games.size()));
        solved = false;
        keepFocus();
        Ui.show(true, other);
        area.getChildren().clear();
        switch (game) {
            case DRAG: showDrag(); break;
            case PICK: showPick(); break;
            case COUNT: showCount(); break;
            case ORDER: showOrder(); break;
            default: showTurn();
        }
    }

    // ---------- Games ----------

    /** The product has to be moved into the bag, with the mouse or the arrow keys. */
    private void showDrag() {
        hint.setText(I18n.t("captcha.drag"));
        StackPane bag = new StackPane(icon(BAG));
        bag.getStyleClass().add("captcha-bag");
        bag.setPrefSize(52, 52);
        bag.setLayoutY(6);
        bag.setLayoutX(140 + random.nextDouble() * Math.max(0, area.getWidth() - 200));
        ImageView piece = picture(1 + random.nextInt(45), 60, 48);
        piece.setLayoutX(PIECE_START);
        piece.setLayoutY(8);

        Pane track = new Pane(bag, piece);
        track.getStyleClass().add("captcha-track");
        track.setFocusTraversable(true);
        track.setOnMouseDragged((MouseEvent e) -> movePiece(piece, e.getX() - 30));
        track.setOnMouseReleased(e -> dropPiece(piece, bag));
        track.setOnKeyPressed((KeyEvent e) -> {
            switch (e.getCode()) {
                case RIGHT: movePiece(piece, piece.getLayoutX() + 8); break;
                case LEFT: movePiece(piece, piece.getLayoutX() - 8); break;
                case ENTER: dropPiece(piece, bag); break;
                default: return;
            }
            e.consume();
        });
        area.getChildren().add(track);
    }

    private void movePiece(ImageView piece, double x) {
        piece.setLayoutX(Math.max(0, Math.min(area.getWidth() - 60, x)));
    }

    private void dropPiece(ImageView piece, StackPane bag) {
        if (Math.abs(piece.getLayoutX() + 4 - bag.getLayoutX()) <= 16) solve();
        else piece.setLayoutX(PIECE_START);
    }

    /** One of five products has to be found by its name. */
    private void showPick() {
        List<Integer> products = new ArrayList<>();
        for (int id : KNOWN) products.add(id);
        Collections.shuffle(products, random);
        products = products.subList(0, 5);
        int wanted = products.get(random.nextInt(products.size()));
        hint.setText(I18n.t("captcha.pick", I18n.t("captcha.item." + wanted)));

        HBox row = row(6);
        for (int id : products) {
            Button choice = choice("", () -> answer(id == wanted));
            choice.setGraphic(picture(id, 48, 42));
            row.getChildren().add(choice);
        }
    }

    /** The products have to be counted. */
    private void showCount() {
        hint.setText(I18n.t("captcha.count"));
        int count = 2 + random.nextInt(4);
        int id = KNOWN[random.nextInt(KNOWN.length)];
        HBox row = row(6);
        for (int i = 0; i < count; i++) row.getChildren().add(picture(id, 38, 38));
        row.getChildren().add(Ui.spacer());
        // Three numbers in a row that contain the right one at a random place.
        int first = Math.max(1, count - random.nextInt(3));
        for (int number = first; number < first + 3; number++) {
            boolean right = number == count;
            row.getChildren().add(choice("" + number, () -> answer(right)));
        }
    }

    /** Four numbers have to be clicked from the smallest to the largest. */
    private void showOrder() {
        hint.setText(I18n.t("captcha.order"));
        List<Integer> numbers = new ArrayList<>();
        while (numbers.size() < 4) {
            int number = 1 + random.nextInt(99);
            if (!numbers.contains(number)) numbers.add(number);
        }
        List<Integer> left = new ArrayList<>(numbers);
        Collections.sort(left);
        HBox row = row(12);
        for (int number : numbers) {
            Button choice = choice("" + number, () -> { });
            choice.setOnAction(e -> {
                if (left.get(0) != number) {
                    answer(false);
                    return;
                }
                left.remove(0);
                choice.setDisable(true);
                if (left.isEmpty()) solve();
            });
            row.getChildren().add(choice);
        }
    }

    /** A product has to be turned until it stands upright. */
    private void showTurn() {
        hint.setText(I18n.t("captcha.turn"));
        ImageView photo = picture(STANDING[random.nextInt(STANDING.length)], 50, 50);
        photo.setRotate(90 * (1 + random.nextInt(3)));
        // The product must stay upright for a moment, so clicking without looking does not help.
        PauseTransition wait = new PauseTransition(Duration.millis(800));
        wait.setOnFinished(e -> {
            // Another question may have been asked meanwhile.
            if (photo.getScene() != null && photo.getRotate() == 0) solve();
        });
        Button turn = choice("", () -> {
            photo.setRotate((photo.getRotate() + 90) % 360);
            wait.playFromStart();
        });
        turn.setGraphic(photo);
        turn.setAccessibleText(I18n.t("captcha.turn"));
        row(0).getChildren().add(turn);
    }

    // ---------- Answers ----------

    private void answer(boolean right) {
        if (right) {
            solve();
            return;
        }
        next();
        hint.setText(I18n.t("captcha.wrong", hint.getText()));
        Motion.slideX(area, -14, 0, () -> { });
    }

    private void solve() {
        solved = true;
        hint.setText(I18n.t("captcha.done"));
        keepFocus();
        Ui.show(false, other);
        StackPane done = new StackPane(icon(TICK));
        done.getStyleClass().addAll("captcha-bag", "done");
        done.setMaxSize(52, 52);
        area.getChildren().setAll(done);
        Motion.pulse(done);
        onSolved.run();
    }

    /**
     * Moves the focus from a button that is about to disappear to the area around it. Otherwise JavaFX would focus
     * the first button of the window and scroll the page to the top.
     */
    private void keepFocus() {
        Node focused = getScene() == null ? null : getScene().getFocusOwner();
        while (focused != null && focused != this) focused = focused.getParent();
        if (focused == this) area.requestFocus();
    }

    // ---------- Parts ----------

    private HBox row(double spacing) {
        HBox row = new HBox(spacing);
        row.setAlignment(Pos.CENTER);
        row.getStyleClass().add("captcha-row");
        area.getChildren().add(row);
        return row;
    }

    private static Button choice(String text, Runnable action) {
        return Ui.button(text, "captcha-choice", action::run);
    }

    private static Node icon(String path) {
        SVGPath icon = new SVGPath();
        icon.setContent(path);
        icon.getStyleClass().add("icon");
        return icon;
    }

    private static ImageView picture(int productId, double width, double height) {
        File file = new File("GroupImages28", String.format("product_%02d.png", productId));
        ImageView view = new ImageView(new Image(file.toURI().toString(), width * 2, height * 2, true, true));
        view.setFitWidth(width);
        view.setFitHeight(height);
        view.setPreserveRatio(true);
        return view;
    }
}
