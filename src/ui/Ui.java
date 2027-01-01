package ui;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleBinding;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;
import javafx.stage.FileChooser;
import javafx.util.StringConverter;
import model.Product;
import util.ErrorText;
import util.I18n;
import util.ThemeManager;
import util.UndoManager;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Small helpers shared by the controllers.
 */
public final class Ui {

    /** Longest part of a wrong input that a warning repeats. */
    private static final int MAX_SHOWN = 30;
    /** Largest photo a user can choose, in bytes. */
    private static final long MAX_PHOTO = 15L * 1024 * 1024;
    /** Main categories exactly as they are stored in the database. */
    public static final String[] CATEGORIES = {"Electronics", "Home and Furniture", "Stationery and Office", "Clothing"};

    private static final DecimalFormat MONEY =
            new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(new Locale("tr", "TR")));
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    /** Decoded pictures; the login page fills it in the background while the shop already reads it. */
    private static final Map<Integer, Image> IMAGES = new ConcurrentHashMap<>();
    /**
     * Fonts of the campaign texts and of their titles. The rest of the interface uses Arial, the twin of Helvetica,
     * because JavaFX cannot open the bold Helvetica of a Mac.
     */
    public static final String TEXT_FONT = firstFont("Helvetica", "Segoe UI Light", "Arial");
    public static final String TITLE_FONT = firstFont("Didot", "Georgia", "Arial");
    /** Texts from this size on are titles. */
    private static final int TITLE_SIZE = 30;

    private Ui() {
    }

    /** Runs an action and shows its error message, if any, as a toast. */
    public static void attempt(UndoManager.UndoAction action) {
        try {
            action.undo();
        } catch (Exception e) {
            UndoManager.showInfoToast(ErrorText.of(e));
        }
    }

    /** @return amount such as {@code 2.499,90 TL} */
    public static String money(BigDecimal amount) {
        return MONEY.format(amount) + " TL";
    }

    /** @return age such as "5 min", "3 h" or "2 d" */
    public static String ago(LocalDateTime time) {
        if (time == null) return "";
        long minutes = Math.max(0, java.time.Duration.between(time, LocalDateTime.now()).toMinutes());
        if (minutes < 1) return I18n.t("ago.now");
        if (minutes < 60) return I18n.t("ago.minutes", minutes);
        if (minutes < 24 * 60) return I18n.t("ago.hours", minutes / 60);
        return I18n.t("ago.days", minutes / (24 * 60));
    }

    /** @return date such as {@code 25.12.2026 14:30} */
    public static String date(LocalDateTime time) {
        return time == null ? "" : time.format(DATE);
    }

    /**
     * Reads an amount. Comma and dot are both accepted for the decimals, and an amount may be written the way
     * the application shows it: {@code 1.234,50}. Forms such as {@code 1e9} are refused.
     *
     * @return amount typed into a field
     */
    public static BigDecimal decimal(TextField field) {
        String text = field.getText().trim();
        if (text.matches("-?[1-9]\\d{0,2}(\\.\\d{3})+(,\\d{1,2})?")) text = text.replace(".", "");
        else if (text.matches("-?[1-9]\\d{0,2}(,\\d{3})+\\.\\d{1,2}")) text = text.replace(",", "");
        // Three digits after a single separator, as in 1000.000, could mean two different numbers.
        if (!text.matches("-?\\d{1,12}([.,]\\d{1,2})?")) {
            throw notANumber(field);
        }
        return new BigDecimal(text.replace(',', '.')).setScale(2, RoundingMode.HALF_UP);
    }

    /** Repeats what was typed, but only its start, so that a long pasted text does not cover the page. */
    private static IllegalArgumentException notANumber(TextField field) {
        String text = field.getText();
        return new IllegalArgumentException(I18n.t("error.number", text.length() > MAX_SHOWN ? text.substring(0, MAX_SHOWN) + "…" : text));
    }

    /** @return whole number typed into a field */
    public static int integer(TextField field) {
        try {
            return Integer.parseInt(field.getText().trim());
        } catch (NumberFormatException e) {
            throw notANumber(field);
        }
    }

    /** Creates a label with style classes. */
    public static Label label(String text, String... styles) {
        Label label = new Label(text);
        label.getStyleClass().addAll(styles);
        label.setWrapText(true);
        return label;
    }

    /** Creates a button that runs an action. */
    public static Button button(String text, String style, UndoManager.UndoAction action) {
        Button button = new Button(text);
        button.getStyleClass().add(style);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(e -> attempt(action));
        return button;
    }

    /**
     * Lets the user choose a photo on the computer.
     *
     * @return bytes of the file, or null if the user has cancelled
     */
    public static byte[] choosePhoto(Node owner) throws IOException {
        FileChooser chooser = new FileChooser();
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG, JPG", "*.png", "*.jpg", "*.jpeg"));
        File file = chooser.showOpenDialog(owner.getScene().getWindow());
        if (file == null) return null;
        if (file.length() > MAX_PHOTO) throw new IllegalArgumentException(I18n.t("err.story.toolarge"));
        return Files.readAllBytes(file.toPath());
    }

    /** Creates an empty area that pushes its neighbours apart. */
    public static Region spacer() {
        Region region = new Region();
        HBox.setHgrow(region, Priority.ALWAYS);
        return region;
    }

    /** Shows or hides nodes together with the space they take. */
    public static void show(boolean visible, Node... nodes) {
        for (Node node : nodes) {
            node.setVisible(visible);
            node.setManaged(visible);
        }
    }

    /** Adds a text column to a table. */
    public static <T> void column(TableView<T> table, String titleKey, double width, Function<T, String> value) {
        TableColumn<T, String> column = new TableColumn<>(I18n.t(titleKey));
        column.setCellValueFactory(row -> new SimpleStringProperty(value.apply(row.getValue())));
        // With the constrained policy the maximum widths decide how the free space is shared.
        column.setMaxWidth(Integer.MAX_VALUE * width / 1000);
        table.getColumns().add(column);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(label(I18n.t("table.empty"), "muted"));
    }

    /** Fills a combo box whose values are shown through a translation function. */
    @SafeVarargs
    @SuppressWarnings("varargs")
    public static <T> void options(ComboBox<T> box, Function<T, String> text, T... values) {
        box.setConverter(new StringConverter<>() {
            @Override
            public String toString(T value) {
                return value == null ? "" : text.apply(value);
            }

            @Override
            public T fromString(String s) {
                return null;
            }
        });
        box.getItems().setAll(Arrays.asList(values));
        box.getSelectionModel().selectFirst();
    }

    /** Creates an image view for a product BLOB that fits into the given box. */
    public static ImageView picture(byte[] blob, double width, double height) {
        ImageView view = new ImageView(small(blob, width, height));
        view.setFitWidth(width);
        view.setFitHeight(height);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        return view;
    }

    /** Pre-decodes a scaled thumbnail on a background thread so cards render without stalling the UI thread. */
    public static void prewarmThumbnail(byte[] blob, double width, double height) {
        if (blob != null && blob.length > 0) small(blob, width, height);
    }

    /**
     * Decodes a small copy of a picture in one pass without decoding the full-size image first.
     * The copy has two pixels per point for sharp displays.
     */
    private static Image small(byte[] blob, double width, double height) {
        if (blob == null || blob.length == 0) return fallbackLogo();
        // Steps of 80 pixels, so that not every window size needs its own copy.
        double boxWidth = Math.max(80, Math.ceil(width * 2 / 80) * 80);
        double boxHeight = Math.max(80, Math.ceil(height * 2 / 80) * 80);
        int key = Objects.hash(Arrays.hashCode(blob), boxWidth, boxHeight);
        Image copy = IMAGES.get(key);
        if (copy == null) {
            copy = new Image(new ByteArrayInputStream(blob), boxWidth, boxHeight, true, true);
            if (copy.isError()) copy = fallbackLogo();
            IMAGES.put(key, copy);
        }
        return copy;
    }

    /** Decodes a full-size product BLOB once (used on the detail view) and keeps it for the next use. */
    public static Image image(byte[] blob) {
        if (blob == null || blob.length == 0) return fallbackLogo();
        int key = Arrays.hashCode(blob);
        Image image = IMAGES.get(key);
        if (image == null) {
            image = new Image(new ByteArrayInputStream(blob));
            if (image.isError()) image = fallbackLogo();
            IMAGES.put(key, image);
        }
        return image;
    }

    private static Image fallbackLogo() {
        return IMAGES.computeIfAbsent(0, k -> new Image(new File("GroupImages28/logo.png").toURI().toString()));
    }

    /**
     * Shows a drawing of the {@code GroupImages28} folder for a list without content.
     *
     * @param name end of the file name, e.g. "cart" for empty_cart.png
     */
    public static ImageView drawing(String name) {
        String url = new File("GroupImages28", "empty_" + name + ".png").toURI().toString();
        // Twice the shown size keeps the drawing sharp on high-resolution screens.
        ImageView view = new ImageView(IMAGES.computeIfAbsent(url.hashCode(), k -> new Image(url, 480, 360, true, true)));
        view.setFitWidth(240);
        view.setPreserveRatio(true);
        return view;
    }

    /** Fills an empty list with a drawing and a sentence in the middle. */
    public static VBox emptyState(String name, String text) {
        Label label = label(text);
        label.setTextAlignment(TextAlignment.CENTER);
        VBox box = new VBox(16, drawing(name), label);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add("empty");
        return box;
    }

    /**
     * Shows a photo of the {@code GroupImages28} folder that always fills its whole area.
     *
     * @param file   file name
     * @param corner diameter of the rounded corners
     * @return area with the photo
     */
    public static Region photo(String file, double corner) {
        Region area = new Region();
        String url = new File("GroupImages28", file).toURI().toString();
        area.setStyle("-fx-background-image: url('" + url + "'); -fx-background-size: cover; -fx-background-position: right 45%;");
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(area.widthProperty());
        clip.heightProperty().bind(area.heightProperty());
        clip.setArcWidth(corner);
        clip.setArcHeight(corner);
        area.setClip(clip);
        area.setCache(true); // Cutting the round corners in every frame would slow the scrolling down.
        return area;
    }

    /**
     * Puts the state of a game onto a photo above the other texts. The size of the photo depends only on the
     * window, so it does not move while the texts change during a game.
     *
     * @param side       texts and buttons of the game
     * @param status     label with the state of the game
     * @param file       photo of the game
     * @param textHeight space for everything below the photo
     */
    public static void addGamePhoto(VBox side, Label status, String file, double textHeight) {
        Region shade = new Region();
        shade.getStyleClass().add("game-shade");
        status.getStyleClass().add("game-status");
        StackPane card = new StackPane(photo(file, 16), shade, status);
        StackPane.setAlignment(status, Pos.BOTTOM_LEFT);
        DoubleBinding height = Bindings.createDoubleBinding(
                () -> Math.max(90, Math.min(180, side.getHeight() - textHeight)), side.heightProperty());
        card.minHeightProperty().bind(height);
        card.maxHeightProperty().bind(height);
        side.getChildren().remove(status);
        side.getChildren().add(0, card);
    }

    /** Sets the campaign font on a label or button. */
    public static <T extends Labeled> T thin(T node, double size) {
        node.setFont(new Font(size >= TITLE_SIZE ? TITLE_FONT : TEXT_FONT, size));
        return node;
    }

    /** Creates an underlined text button in wide letters. */
    public static Button link(String text, UndoManager.UndoAction action) {
        Button link = button(spaced(text), "thin-link", action);
        link.setAccessibleText(text);
        return link;
    }

    /** Creates the square plus button that puts a product into the cart. */
    public static Button squareAdd(Product product) {
        Button add = button("+", "square-add", () -> CartActions.add(product, 1));
        add.setAccessibleText(I18n.t("product.addcart"));
        boolean own = Navigator.getCurrentUser() != null && Navigator.getCurrentUser().getUserId() == product.getSellerId();
        add.setDisable(own || product.getStock() <= 0);
        return add;
    }

    /** Puts thin spaces between the letters, since JavaFX has no setting for the letter spacing. */
    public static String spaced(String words) {
        return String.join("\u2009", words.split(""));
    }

    /** Returns the first of these fonts that this computer has. */
    private static String firstFont(String... names) {
        for (String name : names) {
            if (Font.getFontNames().contains(name)) return name;
        }
        return "Arial";
    }

    /** Gives a dialog the colours and font size of the window that opened it. */
    public static void styleDialog(Dialog<?> dialog, Node owner) {
        DialogPane pane = dialog.getDialogPane();
        pane.getStylesheets().setAll(owner.getScene().getStylesheets());
        pane.setStyle(owner.getScene().getRoot().getStyle());
        if (ThemeManager.isDarkMode()) pane.getStyleClass().add("dark");
        for (ButtonType type : pane.getButtonTypes()) {
            boolean cancel = type.getButtonData().isCancelButton();
            pane.lookupButton(type).getStyleClass().add(cancel ? "secondary" : "primary");
        }
    }
}
