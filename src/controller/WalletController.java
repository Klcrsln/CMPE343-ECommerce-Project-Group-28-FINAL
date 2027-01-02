package controller;

import dao.UserDAO;
import dao.WalletCardDAO;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import model.SavedCard;
import model.User;
import model.WalletTransaction;
import ui.Navigator;
import ui.Page;
import ui.Ui;
import util.I18n;
import util.LuhnValidator;
import util.Motion;
import util.UndoManager;

import java.math.BigDecimal;
import java.util.List;

/**
 * Wallet: balance, top-up with bonus, transaction history and saved credit cards.
 */
public class WalletController implements Page {

    @FXML private Label balanceLabel;
    @FXML private Label bonusLabel;
    @FXML private ComboBox<SavedCard> cardBox;
    @FXML private TextField amountField;
    @FXML private TableView<WalletTransaction> history;
    @FXML private VBox cards;
    @FXML private TextField aliasField;
    @FXML private TextField holderField;
    @FXML private TextField numberField;
    @FXML private TextField expiryField;
    @FXML private PasswordField cvvField;

    private final WalletCardDAO dao = new WalletCardDAO();
    private final User user = Navigator.getCurrentUser();

    @FXML
    public void initialize() {
        bonusLabel.setText(I18n.t("wallet.bonus", Ui.money(WalletCardDAO.BONUS_THRESHOLD),
                WalletCardDAO.BONUS_RATE.movePointRight(2).stripTrailingZeros().toPlainString()));
        holderField.setText(user.getFullName().toUpperCase());
        Ui.column(history, "col.date", 110, t -> Ui.date(t.getCreatedAt()));
        Ui.column(history, "col.description", 200, WalletTransaction::getDescription);
        Ui.column(history, "col.amount", 100, t -> ("PAYMENT".equals(t.getTxType()) ? "−" : "+") + Ui.money(t.getAmount()));
    }

    @Override
    public void refresh() throws Exception {
        String balance = Ui.money(dao.getWalletBalance(user.getUserId()));
        if (!balance.equals(balanceLabel.getText())) Motion.enter(balanceLabel, 0);
        balanceLabel.setText(balance);
        history.getItems().setAll(dao.listTransactions(user.getUserId()));

        List<SavedCard> saved = dao.listCards(user.getUserId());
        Ui.options(cardBox, card -> card.getCardAlias() + " ·· " + card.lastFour());
        cardBox.getItems().setAll(saved);
        cardBox.getSelectionModel().selectFirst();
        cards.getChildren().clear();
        for (SavedCard card : saved) {
            VBox text = new VBox(2, Ui.label(card.getCardAlias(), "strong"),
                    Ui.label(card.getMaskedNumber() + "  ·  " + card.getExpiryDate(), "muted"));
            HBox row = new HBox(10, text, Ui.spacer(), Ui.button(I18n.t("btn.delete"), "ghost", () -> deleteCard(card)));
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("row");
            cards.getChildren().add(row);
        }
    }

    @FXML
    public void topUp() {
        Ui.attempt(() -> {
            SavedCard card = cardBox.getValue();
            require(card != null, "wallet.nocard");
            BigDecimal amount = Ui.decimal(amountField);
            BigDecimal credited = dao.topUpWallet(user.getUserId(), card.getCardId(), amount);
            UndoManager.record(user, "WALLET_TOPUP", I18n.t("done.topup", Ui.money(credited)),
                    () -> dao.undoTopUpWallet(user.getUserId(), card.getCardId(), amount, credited));
        });
    }

    @FXML
    public void addCard() {
        Ui.attempt(() -> {
            new UserDAO().requireActive(user.getUserId());
            String alias = aliasField.getText().trim();
            String holder = holderField.getText().trim();
            String expiry = expiryField.getText().trim();
            require(!alias.isEmpty() && !holder.isEmpty() && alias.length() <= 60 && holder.length() <= 120,
                    "wallet.error.names");
            LuhnValidator.requireValidCard(numberField.getText(), expiry, cvvField.getText().trim());

            // Only the hash and the masked number are stored; the CVV is checked and forgotten.
            String digits = LuhnValidator.normalize(numberField.getText());
            int id = dao.saveNewCard(user.getUserId(), alias, holder, digits, expiry);
            for (TextField field : List.of(aliasField, numberField, expiryField, cvvField)) field.clear();
            UndoManager.record(user, "CARD_ADD", I18n.t("done.card.add", alias),
                    () -> UndoManager.require(dao.deleteCard(user.getUserId(), id)));
        });
    }

    private void deleteCard(SavedCard card) throws Exception {
        new UserDAO().requireActive(user.getUserId());
        require(dao.deleteCard(user.getUserId(), card.getCardId()), "wallet.error.inuse");
        UndoManager.record(user, "CARD_DELETE", I18n.t("done.card.delete", card.getCardAlias()),
                () -> UndoManager.require(dao.restoreCard(user.getUserId(), card.getCardId())));
    }

    private static void require(boolean valid, String messageKey) {
        if (!valid) throw new IllegalArgumentException(I18n.t(messageKey));
    }

    /** Fills a valid test card for the demo. */
    @FXML
    public void fillSample() {
        aliasField.setText("Axess");
        numberField.setText("4532 0151 1283 0366");
        expiryField.setText("11/29");
        cvvField.setText("482");
    }
}
