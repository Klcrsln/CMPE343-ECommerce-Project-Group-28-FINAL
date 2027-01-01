package controller;

import javafx.animation.PauseTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;
import javafx.util.Duration;
import model.Guest;
import model.Product;
import model.User;
import service.AuthService;
import service.ProductService;
import ui.Captcha;
import ui.Navigator;
import ui.NewYearCountdown;
import ui.Snow;
import ui.Ui;
import util.ErrorText;
import util.I18n;
import util.Motion;
import util.SmoothScroll;
import util.ThemeManager;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Login window: opening animation, welcome view with product photos, sign in, sign up, guest mode and the "I am not a robot" question.
 */
public class LoginController {

    private static final String[] TILE_COLORS = {"mint", "butter", "coral"};
    /** Studio photos of the welcome view with the color and the width share of their panels. */
    private static final int[] SHOWCASE = {7, 18, 35};
    private static final int[] SHOWCASE_WIDTHS = {48, 27, 25};
    private static boolean introPlayed = false;
    private static boolean cacheWarming = false;
    /** True if the next login window starts at the form instead of the welcome view. */
    private static boolean startAtForm = false;
    /** Message for the next login window, or null. */
    private static String startMessage = null;

    @FXML private StackPane root;
    @FXML private ScrollPane scroll;
    @FXML private VBox welcome;
    @FXML private HBox welcomeText;
    @FXML private Label welcomeTitle;
    @FXML private HBox showcase;
    @FXML private HBox account;
    @FXML private HBox gallery;
    @FXML private VBox form;
    @FXML private Label titleLabel;
    @FXML private HBox nameRow;
    @FXML private TextField nameField;
    @FXML private TextField surnameField;
    @FXML private TextField emailField;
    @FXML private TextField usernameField;
    @FXML private PasswordField passwordField;
    @FXML private Captcha captcha;
    @FXML private Label errorLabel;
    @FXML private Button submitButton;
    @FXML private Hyperlink modeLink;
    @FXML private Hyperlink forgotLink;
    @FXML private HBox demoRow;

    private final AuthService authService = new AuthService();
    private final Random random = new Random();
    private boolean registering;

    @FXML
    public void initialize() {
        // Each view fills the window, whatever its size is.
        scroll.viewportBoundsProperty().addListener((obs, old, now) -> {
            boolean atForm = startAtForm || scroll.getVvalue() > 0.5;
            startAtForm = false;
            welcome.setPrefHeight(now.getHeight());
            account.setPrefHeight(now.getHeight());
            if (atForm) Platform.runLater(() -> {
                root.layout();
                scroll.setVvalue(1);
            });
        });
        SmoothScroll.install(scroll);
        if (Snow.isSeason()) buildNewYearScene();
        else buildShowcase();
        buildGallery();
        showMode();
        if (startMessage != null) showError(startMessage);
        startMessage = null;
        captcha.setOnSolved(() -> Ui.show(false, errorLabel));
        if (introPlayed) {
            enterWelcome(0);
        } else {
            introPlayed = true;
            playIntro();
        }
        prewarmShopCache();
    }

    /** Pre-loads product BLOBs and card thumbnails on a background daemon thread while the user is on Login. */
    private static void prewarmShopCache() {
        if (cacheWarming) return;
        cacheWarming = true;
        Thread warmer = new Thread(() -> {
            try {
                List<Product> products = new ProductService().liveSearchAndSort("", "ALL", "RATING_DESC");
                // Pre-decode standard 960px-window card thumbnails (~210px card -> 164x122 picture -> 400x320 bucket)
                for (Product p : products) {
                    Ui.prewarmThumbnail(p.getImageBytes(), 164, 122);
                }
            } catch (Exception ignored) {
                cacheWarming = false;
            }
        }, "shop-cache-warmer");
        warmer.setDaemon(true);
        warmer.setPriority(Thread.MIN_PRIORITY);
        warmer.start();
    }

    // ---------- Opening animation ----------

    private void playIntro() {
        HBox letters = new HBox();
        letters.setAlignment(Pos.CENTER);
        for (String letter : "HepsiTrend".split("")) letters.getChildren().add(Ui.label(letter, "intro-letter"));
        HBox products = new HBox(22);
        products.setAlignment(Pos.BOTTOM_CENTER);
        for (int id : new int[]{8, 35, 7, 32, 15}) products.getChildren().add(picture(id, 110));

        VBox curtain = new VBox(26, products, letters);
        curtain.setAlignment(Pos.CENTER);
        curtain.getStyleClass().add("intro");
        StackPane intro = new StackPane(curtain);
        if (Snow.isSeason()) {
            curtain.getStyleClass().add("newyear-night");
            intro.getChildren().add(new Snow(1000, 90));
        }
        root.getChildren().add(intro);
        showcase.getChildren().forEach(n -> n.setOpacity(0));
        Motion.stagger(products.getChildren(), 150, 90);
        Motion.stagger(letters.getChildren(), 500, 45);

        PauseTransition hold = new PauseTransition(Duration.seconds(2));
        hold.setOnFinished(e -> {
            TranslateTransition lift = new TranslateTransition(Duration.millis(750), intro);
            lift.setToY(-root.getHeight());
            lift.setInterpolator(Motion.EASE);
            lift.setOnFinished(done -> root.getChildren().remove(intro));
            lift.play();
            enterWelcome(150);
        });
        intro.setOnMouseClicked(e -> hold.jumpTo(hold.getDuration()));
        hold.play();
    }

    private void enterWelcome(double delay) {
        Motion.stagger(welcomeText.getChildren(), delay, 90);
        Motion.stagger(showcase.getChildren(), delay + 120, 110);
    }

    /** Three color panels with large photos, which fill the lower part of the welcome view. */
    private void buildShowcase() {
        for (int i = 0; i < SHOWCASE.length; i++) {
            ImageView photo = picture(SHOWCASE[i], 100);
            StackPane panel = new StackPane(photo);
            panel.getStyleClass().addAll("showcase-panel", TILE_COLORS[i]);
            panel.setMinSize(0, 0);
            panel.setPrefHeight(100);
            panel.prefWidthProperty().bind(showcase.widthProperty().multiply(SHOWCASE_WIDTHS[i] / 100.0));
            photo.fitWidthProperty().bind(panel.widthProperty().multiply(0.98));
            photo.fitHeightProperty().bind(panel.heightProperty().multiply(0.98));
            panel.setOnMouseEntered(e -> Motion.scale(photo, 1.05));
            panel.setOnMouseExited(e -> Motion.scale(photo, 1));
            showcase.getChildren().add(panel);
        }
    }

    /** New Year version of the showcase: a festive living room and the time left to the new year. */
    private void buildNewYearScene() {
        welcomeTitle.setText(I18n.t("newyear.welcome"));
        gallery.getStyleClass().add("newyear-gallery");
        Region shade = new Region();
        shade.getStyleClass().add("poster-shade");
        VBox text = new VBox(12, Ui.label(I18n.t("newyear.left"), "h2"), new NewYearCountdown());
        text.setAlignment(Pos.CENTER_LEFT);
        text.getStyleClass().add("poster-text");
        StackPane scene = new StackPane(Ui.photo("banner_newyear.jpg", 0), shade, text);
        scene.getStyleClass().addAll("poster-dark", "newyear-scene");
        scene.setMinSize(0, 0);
        scene.setPrefHeight(100);
        HBox.setHgrow(scene, Priority.ALWAYS);
        showcase.getChildren().add(scene);
    }

    /**
     * Lets the next login window open at the sign-in form.
     *
     * @param message text shown above the button, or null
     */
    static void openAtForm(String message) {
        startAtForm = true;
        startMessage = message;
    }

    @FXML
    public void showForm() {
        SmoothScroll.to(scroll, account, 0);
        Motion.stagger(form.getChildren(), 120, 40);
        usernameField.requestFocus();
    }

    @FXML
    public void showWelcome() {
        SmoothScroll.to(scroll, welcome, 0);
    }

    /** Fills three columns with product tiles that move slowly in opposite directions. */
    private void buildGallery() {
        List<Integer> ids = IntStream.rangeClosed(1, 45).boxed().collect(Collectors.toCollection(ArrayList::new));
        Collections.shuffle(ids, random);
        for (int column = 0; column < 3; column++) {
            VBox tiles = new VBox();
            for (int i = 0; i < 16; i++) {
                StackPane tile = new StackPane(picture(ids.get(column * 8 + i % 8), 110));
                tile.getStyleClass().addAll("gallery-tile", TILE_COLORS[(column + i % 8) % 3]);
                VBox gap = new VBox(tile);
                gap.getStyleClass().add("gallery-gap");
                tiles.getChildren().add(gap);
            }
            tiles.setMinHeight(Region.USE_PREF_SIZE);
            Pane window = new Pane(tiles);
            window.setMinWidth(0);
            window.setPrefSize(100, 100);
            tiles.prefWidthProperty().bind(window.widthProperty());
            HBox.setHgrow(window, Priority.ALWAYS);
            gallery.getChildren().add(window);
            Motion.marquee(tiles, column % 2 == 0, 60 + column * 8);
        }
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(gallery.widthProperty());
        clip.heightProperty().bind(gallery.heightProperty());
        gallery.setClip(clip);
    }

    private static ImageView picture(int productId, double width) {
        File file = new File("GroupImages28", String.format("product_%02d.png", productId));
        ImageView view = new ImageView(new Image(file.toURI().toString()));
        view.setFitWidth(width);
        view.setPreserveRatio(true);
        return view;
    }

    // ---------- Form ----------

    @FXML
    public void toggleMode() {
        registering = !registering;
        showMode();
        Motion.stagger(form.getChildren(), 0, 25);
    }

    private void showMode() {
        Ui.show(registering, nameRow, emailField);
        Ui.show(!registering, demoRow, forgotLink);
        Ui.show(false, errorLabel);
        titleLabel.setText(I18n.t(registering ? "auth.register" : "auth.login"));
        submitButton.setText(titleLabel.getText());
        modeLink.setText(I18n.t(registering ? "auth.tologin" : "auth.toregister"));
    }

    @FXML
    public void submit() {
        if (isChecking()) return;
        if (!captcha.isSolved()) {
            showError(ErrorText.of(new IllegalStateException(I18n.t("captcha.required"))));
            return;
        }
        String username = usernameField.getText();
        String password = passwordField.getText();
        String firstName = nameField.getText();
        String lastName = surnameField.getText();
        String email = emailField.getText();
        boolean isRegister = registering;

        submitButton.setDisable(true);
        Task<User> authTask = new Task<>() {
            @Override
            protected User call() throws Exception {
                return isRegister
                        ? authService.register(username, password, firstName, lastName, email)
                        : authService.login(username, password);
            }
        };
        authTask.setOnSucceeded(ev -> {
            submitButton.setDisable(false);
            User user = authTask.getValue();
            if (user == null) {
                captcha.next();
                showError(I18n.t("auth.wrong"));
            } else {
                enter(user);
            }
        });
        authTask.setOnFailed(ev -> {
            submitButton.setDisable(false);
            captcha.next();
            Throwable err = authTask.getException();
            showError(ErrorText.of(err instanceof Exception ? (Exception) err : new RuntimeException(err)));
        });
        Thread worker = new Thread(authTask, "auth-worker");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * While the password is checked in the background, this page has to stay open: a second Enter,
     * the guest button and the language button do nothing until the answer is there.
     */
    private boolean isChecking() {
        return submitButton.isDisabled();
    }

    private void showError(String message) {
        errorLabel.setText(message);
        Ui.show(true, errorLabel);
        Motion.enter(errorLabel, 0);
    }

    /** Explains how to get a new password: an admin gives a temporary one. */
    @FXML
    public void forgotPassword() {
        showError(I18n.t("auth.forgot.hint"));
    }

    @FXML
    public void enterAsGuest() {
        if (isChecking()) return;
        enter(new Guest());
    }

    private void enter(User user) {
        Navigator.openMainWindow(user, (Stage) root.getScene().getWindow());
    }

    @FXML
    public void fillDemo(ActionEvent e) {
        String name = ((Hyperlink) e.getSource()).getText();
        usernameField.setText(name);
        passwordField.setText(name);
    }

    @FXML
    public void toggleLanguage() {
        if (isChecking()) return;
        startAtForm = scroll.getVvalue() > 0.5;
        I18n.toggle();
        Navigator.reload(root.getScene(), "LoginView");
    }

    @FXML
    public void toggleTheme() {
        ThemeManager.toggleDarkMode(root.getScene());
    }
}
