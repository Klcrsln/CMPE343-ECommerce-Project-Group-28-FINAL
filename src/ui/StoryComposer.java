package ui;

import dao.StoryDAO;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import model.Product;
import model.User;
import service.ProductService;
import util.I18n;
import util.Photos;
import util.UndoManager;

/**
 * Dialog in which a seller prepares a story: a photo, a short text and one of the own products.
 */
public final class StoryComposer {

    private final StoryDAO dao = new StoryDAO();
    private final User seller = Navigator.getCurrentUser();
    private final byte[] file;
    private final ImageView preview = new ImageView();
    private final TextField caption = new TextField();
    private final ComboBox<Product> productBox = new ComboBox<>();
    private int quarterTurns;
    private byte[] photo;

    private StoryComposer(byte[] file) {
        this.file = file;
    }

    /** Asks for a photo and opens the dialog with it. */
    public static void choosePhoto(Node owner) {
        Ui.attempt(() -> {
            byte[] file = Ui.choosePhoto(owner);
            if (file != null) open(file, owner);
        });
    }

    /** Opens the dialog; the story is shared when the seller confirms it. */
    static void open(byte[] file, Node owner) throws Exception {
        StoryComposer composer = new StoryComposer(file);
        composer.showPhoto();
        Dialog<ButtonType> dialog = composer.createDialog(owner);
        if (dialog.showAndWait().filter(type -> type.getButtonData() == ButtonBar.ButtonData.OK_DONE).isPresent()) {
            composer.share();
        }
    }

    private void showPhoto() throws Exception {
        photo = Photos.story(file, quarterTurns);
        preview.setImage(Ui.image(photo));
    }

    private Dialog<ButtonType> createDialog(Node owner) throws Exception {
        preview.setPreserveRatio(true);
        preview.setFitWidth(200);
        preview.setFitHeight(300);
        StackPane frame = new StackPane(preview);
        frame.getStyleClass().add("story-preview");
        frame.setMinSize(200, 300);

        caption.setPromptText(I18n.t("story.caption"));
        Label left = Ui.label("0 / " + StoryDAO.MAX_CAPTION, "muted");
        caption.setTextFormatter(new TextFormatter<>(change ->
                change.getControlNewText().length() <= StoryDAO.MAX_CAPTION ? change : null));
        caption.textProperty().addListener((obs, old, text) -> left.setText(text.length() + " / " + StoryDAO.MAX_CAPTION));

        Ui.options(productBox, product -> product == null ? "" : product.getName(), (Product) null);
        for (Product product : new ProductService().listSellerProducts(seller.getUserId())) {
            if (product.isActive()) productBox.getItems().add(product);
        }
        productBox.getItems().remove(null);
        productBox.setPromptText(I18n.t("story.noproduct"));
        productBox.setMaxWidth(260);

        VBox form = new VBox(10, Ui.label(I18n.t("story.text"), "field-label"), caption, left,
                Ui.label(I18n.t("story.product"), "field-label"), productBox,
                Ui.button(I18n.t("story.rotate"), "secondary", () -> {
                    quarterTurns = (quarterTurns + 1) % 4;
                    showPhoto();
                }), Ui.label(I18n.t("story.hint"), "muted"));
        form.setAlignment(Pos.TOP_LEFT);
        form.setPrefWidth(280);

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(owner.getScene().getWindow());
        dialog.setTitle(I18n.t("story.new"));
        dialog.getDialogPane().setContent(new HBox(20, frame, form));
        dialog.getDialogPane().getButtonTypes().addAll(
                new ButtonType(I18n.t("story.share"), ButtonBar.ButtonData.OK_DONE),
                new ButtonType(I18n.t("btn.close"), ButtonBar.ButtonData.CANCEL_CLOSE));
        Ui.styleDialog(dialog, owner);
        return dialog;
    }

    private void share() throws Exception {
        Product product = productBox.getValue();
        int id = dao.share(seller.getUserId(), photo, caption.getText(), product == null ? null : product.getProductId());
        UndoManager.record(seller, "STORY_SHARE", I18n.t("done.story"),
                () -> UndoManager.require(dao.setActive(seller.getUserId(), id, false)));
    }
}
