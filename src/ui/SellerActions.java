package ui;

import dao.SocialGameDAO;
import javafx.scene.Node;
import javafx.scene.control.TextInputDialog;
import model.User;
import util.I18n;
import util.UndoManager;

import java.util.Optional;

/**
 * Asks or reports a seller; used by the product page and the seller profile.
 */
public final class SellerActions {

    private static final SocialGameDAO DAO = new SocialGameDAO();

    private SellerActions() {
    }

    /** Asks for a text and sends it to the seller as a message. */
    public static void ask(int sellerId, String sellerName, Node owner) {
        askText("detail.message", "messages.write", sellerName, owner).ifPresent(text -> Ui.attempt(() -> {
            User user = Navigator.getCurrentUser();
            int id = DAO.sendMessage(user.getUserId(), sellerId, null, text);
            UndoManager.record(user, "MESSAGE_SEND", I18n.t("done.question", sellerName),
                    () -> UndoManager.require(DAO.deleteMessage(user.getUserId(), id)));
        }));
    }

    /**
     * Asks for the reason and reports the seller to the admin.
     *
     * @param subject what the report is about, for example the name of the product
     */
    public static void report(int sellerId, String sellerName, String subject, Node owner) {
        askText("detail.report", "detail.reason", sellerName, owner).ifPresent(reason -> Ui.attempt(() -> {
            User user = Navigator.getCurrentUser();
            int id = DAO.submitReport(user.getUserId(), sellerId, subject, reason);
            UndoManager.record(user, "USER_REPORT", I18n.t("done.report", sellerName),
                    () -> UndoManager.require(DAO.deleteReport(user.getUserId(), id)));
        }));
    }

    private static Optional<String> askText(String titleKey, String promptKey, String sellerName, Node owner) {
        TextInputDialog dialog = new TextInputDialog();
        dialog.initOwner(owner.getScene().getWindow());
        dialog.setTitle(I18n.t(titleKey));
        dialog.setHeaderText(sellerName);
        dialog.setContentText(I18n.t(promptKey));
        dialog.setGraphic(null);
        Ui.styleDialog(dialog, owner);
        return dialog.showAndWait().map(String::trim).filter(text -> !text.isEmpty());
    }
}
