package controller;

import dao.AddressDAO;
import dao.OrderDAO;
import dao.ProfilePhotoDAO;
import dao.UserDAO;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import model.LoyaltyTier;
import model.ProfileChange;
import model.Role;
import model.SavedAddress;
import model.SellerStatus;
import model.User;
import service.AccountSettingsService;
import service.SellerApplicationService;
import ui.Avatar;
import ui.Navigator;
import ui.Page;
import ui.Ui;
import util.I18n;
import util.Photos;
import util.UndoManager;

import java.math.BigDecimal;
import java.util.Arrays;

/**
 * Account settings for all roles, the loyalty level of shoppers and the seller application of customers.
 */
public class AccountController implements Page {

    @FXML private StackPane avatar;
    @FXML private Button choosePhotoButton;
    @FXML private Button turnPhotoButton;
    @FXML private Button removePhotoButton;
    @FXML private Label userLabel;
    @FXML private TextField nameField;
    @FXML private TextField surnameField;
    @FXML private TextField emailField;
    @FXML private PasswordField oldPassword;
    @FXML private PasswordField newPassword;
    @FXML private VBox loyaltyBox;
    @FXML private Label loyaltyTier;
    @FXML private ProgressBar loyaltyBar;
    @FXML private Label loyaltyText;
    @FXML private HBox sellerBox;
    @FXML private Label sellerStatus;
    @FXML private Button applyButton;
    @FXML private VBox addressBox;
    @FXML private TextField addrLabelField;
    @FXML private TextField addrFullField;
    @FXML private VBox addressList;

    private final AccountSettingsService accountService = new AccountSettingsService();
    private final SellerApplicationService sellerService = new SellerApplicationService();
    private final OrderDAO orderDAO = new OrderDAO();
    private final AddressDAO addressDAO = new AddressDAO();
    private final ProfilePhotoDAO photoDAO = new ProfilePhotoDAO();
    private final User user = Navigator.getCurrentUser();
    /** The account as it is now, because an admin may have approved the application meanwhile. */
    private User fresh;
    /** Profile photo, or null. */
    private byte[] photo;

    @Override
    public void refresh() throws Exception {
        fresh = new UserDAO().findById(user.getUserId());
        if (fresh != null) user.setSellerStatus(fresh.getSellerStatus());
        Role displayRole = fresh != null ? fresh.getRole() : user.getRole();
        userLabel.setText("@" + user.getUsername() + "  ·  " + I18n.t("role." + displayRole));
        photo = photoDAO.find(user.getUserId());
        avatar.getChildren().setAll(Avatar.of(user.getUserId(), user.getFullName(), 72));
        choosePhotoButton.setText(I18n.t(photo == null ? "photo.add" : "photo.change"));
        Ui.show(photo != null, turnPhotoButton, removePhotoButton);
        nameField.setText(user.getName());
        surnameField.setText(user.getSurname());
        emailField.setText(user.getEmail());
        Ui.show(user.canShop(), loyaltyBox);
        if (user.canShop()) showLoyalty();
        boolean approved = justApproved();
        Ui.show(displayRole == Role.CUSTOMER || approved, sellerBox);
        sellerStatus.setText(I18n.t(approved ? "account.approved" : "application." + user.getSellerStatus()));
        applyButton.setText(I18n.t(approved ? "account.approved.open" : "account.apply"));
        applyButton.setDisable(user.getSellerStatus() == SellerStatus.PENDING);
        Ui.show(user.canShop(), addressBox);
        if (user.canShop()) showAddresses();
    }

    /** The menu still belongs to the old role until the window is opened again. */
    private boolean justApproved() {
        return fresh != null && fresh.getRole() == Role.SELLER && user.getRole() == Role.CUSTOMER;
    }

    private void showAddresses() throws Exception {
        addressList.getChildren().clear();
        for (SavedAddress addr : addressDAO.listByUser(user.getUserId())) {
            VBox text = new VBox(2, Ui.label(addr.getLabel(), "strong"), Ui.label(addr.getFullAddress(), "muted"));
            HBox row = new HBox(10, text, Ui.spacer(),
                    Ui.button(I18n.t("btn.delete"), "ghost", () -> deleteAddress(addr)));
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("row");
            addressList.getChildren().add(row);
        }
        if (addressList.getChildren().isEmpty()) {
            addressList.getChildren().add(Ui.label(I18n.t("address.empty"), "muted"));
        }
    }

    @FXML
    public void choosePhoto() {
        Ui.attempt(() -> {
            byte[] file = Ui.choosePhoto(avatar);
            if (file != null) savePhoto(Photos.square(file, 0));
        });
    }

    /** Turns a photo that lies on its side. */
    @FXML
    public void turnPhoto() {
        Ui.attempt(() -> savePhoto(Photos.square(photo, 1)));
    }

    @FXML
    public void removePhoto() {
        Ui.attempt(() -> savePhoto(null));
    }

    private void savePhoto(byte[] changed) throws Exception {
        byte[] previous = photo;
        photoDAO.save(user.getUserId(), changed);
        UndoManager.record(user, "PHOTO_CHANGE", I18n.t(changed == null ? "done.photo.remove" : "done.photo"), () -> {
            // An older photo must not replace one that was chosen later.
            if (!Arrays.equals(photoDAO.find(user.getUserId()), changed)) throw new IllegalStateException(I18n.t("undo.newer"));
            photoDAO.save(user.getUserId(), previous);
        });
    }

    @FXML
    public void addAddress() {
        Ui.attempt(() -> {
            String label = addrLabelField.getText();
            String full = addrFullField.getText();
            int id = addressDAO.add(user.getUserId(), label, full);
            addrLabelField.clear();
            addrFullField.clear();
            refresh();
            UndoManager.record(user, "ADDRESS_ADD", I18n.t("done.address.add", label.trim()),
                    () -> UndoManager.require(addressDAO.delete(user.getUserId(), id)));
        });
    }

    private void deleteAddress(SavedAddress addr) throws Exception {
        if (!addressDAO.delete(user.getUserId(), addr.getAddressId())) return;
        refresh();
        UndoManager.record(user, "ADDRESS_DELETE", I18n.t("done.address.delete", addr.getLabel()),
                () -> addressDAO.add(user.getUserId(), addr.getLabel(), addr.getFullAddress()));
    }

    /** Shows the loyalty level and how much is left to the next one. */
    private void showLoyalty() throws Exception {
        BigDecimal spent = orderDAO.getUserLifetimeSpend(user.getUserId());
        LoyaltyTier tier = LoyaltyTier.of(spent);
        LoyaltyTier next = tier.next();
        loyaltyTier.setText(tier.getPercent() == 0 ? I18n.t("account.tier.none", tier.getTitle())
                : I18n.t("account.tier", tier.getTitle(), I18n.t("percent", tier.getPercent())));
        loyaltyBar.setProgress(next == null ? 1 : spent.doubleValue() / next.getThreshold().doubleValue());
        loyaltyText.setText(next == null ? I18n.t("account.tier.top", Ui.money(spent))
                : I18n.t("account.tier.next", Ui.money(spent), next.getTitle(), I18n.t("percent", next.getPercent()),
                        Ui.money(next.getThreshold().subtract(spent))));
    }

    @FXML
    public void saveProfile() {
        Ui.attempt(() -> {
            ProfileChange change = accountService.updateProfile(user, nameField.getText(), surnameField.getText(), emailField.getText());
            if (change == null) {
                UndoManager.showInfoToast(I18n.t("account.nochange"));
                return;
            }
            UndoManager.record(user, "PROFILE_EDIT", I18n.t("done.profile"), () -> accountService.undoProfile(user, change));
        });
    }

    @FXML
    public void changePassword() {
        Ui.attempt(() -> {
            String previous = accountService.changePassword(user, oldPassword.getText(), newPassword.getText());
            String changed = user.getPasswordHash();
            oldPassword.clear();
            newPassword.clear();
            UndoManager.record(user, "PASSWORD_CHANGE", I18n.t("done.password"),
                    () -> accountService.restorePasswordHash(user, changed, previous));
        });
    }

    @FXML
    public void apply() {
        if (justApproved()) {
            Navigator.openMainWindow(fresh, (Stage) applyButton.getScene().getWindow());
            Navigator.go("Seller");
            return;
        }
        Ui.attempt(() -> {
            SellerStatus previous = user.getSellerStatus();
            if (sellerService.submit(user)) {
                UndoManager.record(user, "SELLER_APPLY", I18n.t("done.apply"),
                        () -> sellerService.undoSubmit(user, previous));
            }
        });
    }
}
