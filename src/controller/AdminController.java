package controller;

import dao.CampaignDAO;
import dao.CouponDAO;
import dao.OrderDAO;
import dao.SocialGameDAO;
import dao.UserDAO;
import javafx.beans.binding.Bindings;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Slider;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import model.Campaign;
import model.Coupon;
import model.Order;
import model.OrderStatus;
import model.Product;
import model.Role;
import model.SellerApplication;
import model.User;
import model.UserReport;
import service.AuthService;
import service.CheckoutService;
import service.ProductService;
import service.SellerApplicationService;
import ui.Navigator;
import ui.Page;
import ui.Ui;
import util.FuzzySearch;
import util.I18n;
import util.Motion;
import util.UndoManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;

/**
 * Admin page: seller applications, carrier accounts, user reports, campaigns and read-only lists.
 */
public class AdminController implements Page {

    @FXML private TabPane tabs;
    @FXML private TableView<SellerApplication> applications;
    @FXML private Button approveButton;
    @FXML private Button rejectButton;
    @FXML private TextField carrierUsername;
    @FXML private PasswordField carrierPassword;
    @FXML private TextField carrierName;
    @FXML private TextField carrierSurname;
    @FXML private TextField carrierEmail;
    @FXML private TableView<UserReport> reports;
    @FXML private Button banButton;
    @FXML private Button dismissButton;
    @FXML private TableView<Campaign> campaigns;
    @FXML private Button campaignButton;
    @FXML private Button deleteCampaignButton;
    @FXML private TextField campaignTitle;
    @FXML private TextField campaignTitleEn;
    @FXML private ComboBox<String> campaignCategory;
    @FXML private Label percentLabel;
    @FXML private Slider percentSlider;
    @FXML private DatePicker startDate;
    @FXML private TextField startTime;
    @FXML private DatePicker endDate;
    @FXML private TextField endTime;
    @FXML private TextField userSearch;
    @FXML private TableView<User> users;
    @FXML private Button banUserButton;
    @FXML private Button resetPasswordButton;
    @FXML private TextField productSearch;
    @FXML private TableView<Product> products;
    @FXML private TextField orderSearch;
    @FXML private TableView<Order> ordersTable;
    @FXML private ComboBox<User> carrierAssignBox;
    @FXML private Button assignCarrierButton;
    @FXML private Button cancelOrderButton;
    @FXML private TableView<Coupon> couponsTable;
    @FXML private Button toggleCouponButton;
    @FXML private TextField couponCodeField;
    @FXML private ComboBox<String> couponTypeBox;
    @FXML private TextField couponValueField;
    @FXML private TextField couponMinField;
    @FXML private TextField couponPointsField;

    private List<User> allUsers = List.of();
    private List<Product> allProducts = List.of();
    private List<Order> allOrders = List.of();

    private final SellerApplicationService applicationService = new SellerApplicationService();
    private final AuthService authService = new AuthService();
    private final ProductService productService = new ProductService();
    private final CheckoutService checkoutService = new CheckoutService();
    private final CampaignDAO campaignDAO = new CampaignDAO();
    private final CouponDAO couponDAO = new CouponDAO();
    private final OrderDAO orderDAO = new OrderDAO();
    private final SocialGameDAO socialDAO = new SocialGameDAO();
    private final UserDAO userDAO = new UserDAO();
    private final User admin = Navigator.getCurrentUser();

    @FXML
    public void initialize() {
        Ui.column(applications, "col.user", 120, a -> "@" + a.getUsername());
        Ui.column(applications, "col.name", 180, SellerApplication::getFullName);

        Ui.column(reports, "col.from", 100, r -> "@" + r.getReporterUsername());
        Ui.column(reports, "col.about", 130, r -> "@" + r.getReportedUsername()
                + (r.isReportedBanned() ? " (" + I18n.t("admin.banned") + ")" : ""));
        Ui.column(reports, "col.reason", 330, r -> r.getReason() + ": " + r.getDetails());
        Ui.column(reports, "col.status", 90, r -> I18n.t("report." + r.getStatus()));

        Ui.column(campaigns, "col.campaign", 135, Campaign::getTitle);
        Ui.column(campaigns, "col.discount", 60, c -> "%" + c.getDiscountPercent().stripTrailingZeros().toPlainString());
        Ui.column(campaigns, "col.start", 125, c -> Ui.date(c.getStartAt()));
        Ui.column(campaigns, "col.end", 125, c -> Ui.date(c.getEndAt()));
        Ui.column(campaigns, "col.status", 80, c -> I18n.t("campaign." + stateOf(c)));

        Ui.column(users, "col.user", 120, u -> "@" + u.getUsername());
        Ui.column(users, "col.name", 160, User::getFullName);
        Ui.column(users, "col.email", 200, User::getEmail);
        Ui.column(users, "col.role", 120, u -> I18n.t("role." + u.getRole())
                + (u.isBanned() ? " (" + I18n.t("admin.banned") + ")" : ""));

        Ui.column(products, "col.product", 240, Product::getName);
        Ui.column(products, "col.seller", 140, Product::getSellerName);
        Ui.column(products, "col.category", 140, p -> I18n.category(p.getMainCategory()));
        Ui.column(products, "col.price", 100, p -> Ui.money(p.getEffectivePrice()));
        Ui.column(products, "col.stock", 60, p -> String.valueOf(p.getStock()));

        // Buttons work only while a row is selected.
        enableWithSelection(applications, approveButton, rejectButton);
        enableWithSelection(reports, dismissButton);
        banButton.disableProperty().bind(Bindings.createBooleanBinding(() -> {
            UserReport r = reports.getSelectionModel().getSelectedItem();
            return r == null || (r.isReportedBanned() && "RESOLVED".equals(r.getStatus()));
        }, reports.getSelectionModel().selectedItemProperty()));
        enableWithSelection(campaigns, campaignButton, deleteCampaignButton);
        enableWithSelection(couponsTable, toggleCouponButton);

        Ui.column(ordersTable, "col.order", 52, o -> "#" + o.getOrderId());
        Ui.column(ordersTable, "col.customer", 120, Order::getBuyerName);
        Ui.column(ordersTable, "col.amount", 90, o -> Ui.money(o.getTotalAmount()));
        Ui.column(ordersTable, "col.carrier", 120, o -> o.getCarrierName() == null ? "—" : o.getCarrierName());
        Ui.column(ordersTable, "col.status", 110, o -> o.getCancelledAt() != null
                ? I18n.t("status.CANCELLED") : I18n.t("status." + o.getStatus()));
        Ui.column(ordersTable, "col.note", 130, o -> o.getDeliveryNote() == null ? "" : o.getDeliveryNote());

        Ui.options(carrierAssignBox, u -> u.getFullName() + " (@" + u.getUsername() + ")");
        assignCarrierButton.disableProperty().bind(Bindings.createBooleanBinding(() -> {
            Order o = ordersTable.getSelectionModel().getSelectedItem();
            return o == null || carrierAssignBox.getValue() == null || o.getCancelledAt() != null
                    || o.getStatus() == OrderStatus.DELIVERED || o.getStatus() == OrderStatus.REJECTED
                    || Objects.equals(o.getCarrierId(), carrierAssignBox.getValue().getUserId());
        }, ordersTable.getSelectionModel().selectedItemProperty(), carrierAssignBox.valueProperty()));
        cancelOrderButton.disableProperty().bind(Bindings.createBooleanBinding(() -> {
            Order o = ordersTable.getSelectionModel().getSelectedItem();
            return o == null || o.getCancelledAt() != null
                    || o.getStatus() == OrderStatus.DELIVERED || o.getStatus() == OrderStatus.REJECTED;
        }, ordersTable.getSelectionModel().selectedItemProperty()));

        Ui.column(couponsTable, "admin.coupon.code", 130, Coupon::getCode);
        Ui.column(couponsTable, "col.discount", 100, Coupon::getDiscountLabel);
        Ui.column(couponsTable, "admin.coupon.min", 95, c -> Ui.money(c.getMinOrderAmount()));
        Ui.column(couponsTable, "col.points", 75, c -> String.valueOf(c.getPointsCost()));
        Ui.column(couponsTable, "col.status", 80, c -> I18n.t(c.isActive() ? "campaign.running" : "campaign.off"));
        Ui.options(couponTypeBox, type -> "PERCENT".equals(type) ? "%" : "TL", "PERCENT", "FIXED");

        banUserButton.disableProperty().bind(Bindings.createBooleanBinding(() -> {
            User u = users.getSelectionModel().getSelectedItem();
            return u == null || u.getRole() == Role.ADMIN;
        }, users.getSelectionModel().selectedItemProperty()));
        resetPasswordButton.disableProperty().bind(banUserButton.disableProperty());

        Ui.options(campaignCategory, I18n::category, "ALL");
        campaignCategory.getItems().addAll(Ui.CATEGORIES);
        percentSlider.valueProperty().addListener(o -> showPercent());
        showPercent();
        startDate.setValue(LocalDate.now());
        endDate.setValue(LocalDate.now().plusDays(14));
        userSearch.textProperty().addListener((obs, o, n) -> filterUsers());
        productSearch.textProperty().addListener((obs, o, n) -> filterProducts());
        orderSearch.textProperty().addListener((obs, o, n) -> filterOrders());
        tabs.getSelectionModel().selectedItemProperty().addListener((obs, old, now) -> Motion.enter(now.getContent(), 0));
    }

    private static void enableWithSelection(TableView<?> table, Button... buttons) {
        for (Button b : buttons) b.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
    }

    private static String stateOf(Campaign c) {
        if (!c.isActive()) return "off";
        if (c.isCurrentlyRunning()) return "running";
        return c.getStartAt().isAfter(LocalDateTime.now()) ? "planned" : "ended";
    }

    @Override
    public void refresh() throws Exception {
        applications.getItems().setAll(applicationService.listPending());
        reports.getItems().setAll(socialDAO.listAllReports());
        campaigns.getItems().setAll(campaignDAO.listAll());
        allUsers = userDAO.listAll();
        allProducts = productService.listAllForAdmin();
        allOrders = orderDAO.listAllOrders();
        couponsTable.getItems().setAll(couponDAO.listAllCoupons());
        List<User> carriers = allUsers.stream()
                .filter(u -> u.getRole() == Role.CARRIER && !u.isBanned())
                .collect(java.util.stream.Collectors.toList());
        // The chosen carrier stays selected unless the account was banned meanwhile.
        User chosen = carrierAssignBox.getValue();
        carrierAssignBox.getItems().setAll(carriers);
        carrierAssignBox.setValue(carriers.stream().filter(c -> chosen != null && c.getUserId() == chosen.getUserId())
                .findFirst().orElse(carriers.isEmpty() ? null : carriers.get(0)));
        filterUsers();
        filterProducts();
        filterOrders();
    }

    private void filterOrders() {
        String q = FuzzySearch.fold(orderSearch.getText());
        ordersTable.getItems().setAll(q.isEmpty() ? allOrders : allOrders.stream()
                .filter(o -> FuzzySearch.fold("#" + o.getOrderId() + " " + o.getBuyerName() + " "
                        + (o.getCarrierName() == null ? "" : o.getCarrierName()) + " " + o.getStatus()).contains(q))
                .collect(java.util.stream.Collectors.toList()));
    }

    private void filterUsers() {
        String q = FuzzySearch.fold(userSearch.getText());
        users.getItems().setAll(q.isEmpty() ? allUsers : allUsers.stream()
                .filter(u -> FuzzySearch.fold(u.getUsername() + " " + u.getFullName() + " " + u.getEmail()).contains(q))
                .collect(java.util.stream.Collectors.toList()));
    }

    private void filterProducts() {
        String q = FuzzySearch.fold(productSearch.getText());
        products.getItems().setAll(q.isEmpty() ? allProducts : allProducts.stream()
                .filter(p -> FuzzySearch.fold(p.getName() + " " + p.getSellerName() + " " + p.getMainCategory()).contains(q))
                .collect(java.util.stream.Collectors.toList()));
    }

    // ---------- Seller applications and carriers ----------

    @FXML
    public void approve() {
        review(true);
    }

    @FXML
    public void reject() {
        review(false);
    }

    private void review(boolean approve) {
        SellerApplication selected = applications.getSelectionModel().getSelectedItem();
        Ui.attempt(() -> {
            requireChange(applicationService.review(selected.getUserId(), approve));
            UndoManager.record(admin, approve ? "ADMIN_SELLER_APPROVE" : "ADMIN_SELLER_REJECT",
                    I18n.t(approve ? "done.approve" : "done.reject", selected.getUsername()),
                    () -> applicationService.undoReview(selected.getUserId(), approve));
        });
    }

    @FXML
    public void createCarrier() {
        Ui.attempt(() -> {
            String username = carrierUsername.getText().trim();
            int id = authService.createCarrier(username, carrierPassword.getText(),
                    carrierName.getText(), carrierSurname.getText(), carrierEmail.getText());
            for (TextField f : List.of(carrierUsername, carrierPassword, carrierName, carrierSurname, carrierEmail)) f.clear();
            UndoManager.record(admin, "ADMIN_CREATE_CARRIER", I18n.t("done.carrier", username),
                    () -> UndoManager.require(userDAO.deleteUserById(id)));
        });
    }

    /** Stops an action and shows the current lists if another administrator was faster. */
    private void requireChange(boolean changed) throws Exception {
        if (changed) return;
        refresh();
        throw new IllegalStateException(I18n.t("err.changed"));
    }

    // ---------- Reports ----------

    /** Bans the reported user and closes the report. If the user is banned already, only the report is closed. */
    @FXML
    public void banReported() {
        UserReport report = reports.getSelectionModel().getSelectedItem();
        boolean ban = !report.isReportedBanned();
        Ui.attempt(() -> {
            if (ban) requireChange(userDAO.setBanned(report.getReportedUserId(), true));
            boolean closed = socialDAO.updateReportStatus(report.getReportId(), "RESOLVED");
            if (!ban) requireChange(closed);
            String text = ban ? I18n.t("done.ban", report.getReportedUsername()) : I18n.t("done.resolve", report.getReportId());
            UndoManager.record(admin, "ADMIN_BAN_TOGGLE", text, () -> {
                if (ban) UndoManager.require(userDAO.setBanned(report.getReportedUserId(), false));
                socialDAO.updateReportStatus(report.getReportId(), report.getStatus());
            });
        });
    }

    @FXML
    public void toggleUserBan() {
        User target = users.getSelectionModel().getSelectedItem();
        if (target == null || target.getRole() == Role.ADMIN) return;
        boolean ban = !target.isBanned();
        Ui.attempt(() -> {
            requireChange(userDAO.setBanned(target.getUserId(), ban));
            refresh();
            UndoManager.record(admin, "ADMIN_BAN_TOGGLE",
                    I18n.t(ban ? "done.ban" : "done.unban", target.getUsername()),
                    () -> UndoManager.require(userDAO.setBanned(target.getUserId(), !ban)));
        });
    }

    /** Gives a user who forgot the password a temporary one and shows it once. */
    @FXML
    public void resetPassword() {
        User selected = users.getSelectionModel().getSelectedItem();
        if (selected == null) return;
        Ui.attempt(() -> {
            // The list may be older than the user's last password change.
            User target = userDAO.findById(selected.getUserId());
            String previous = target.getPasswordHash();
            String temporary = authService.resetPassword(target);
            UndoManager.record(admin, "ADMIN_PASSWORD_RESET", I18n.t("done.reset", target.getUsername()),
                    () -> UndoManager.require(userDAO.replacePasswordHash(target.getUserId(), target.getPasswordHash(), previous)));

            TextField field = new TextField(temporary);
            field.setEditable(false);
            Dialog<Void> dialog = new Dialog<>();
            dialog.initOwner(users.getScene().getWindow());
            dialog.setTitle(I18n.t("admin.reset"));
            dialog.setHeaderText(I18n.t("admin.reset.hint", target.getUsername()));
            dialog.getDialogPane().getButtonTypes().add(ButtonType.OK);
            dialog.getDialogPane().setContent(field);
            Ui.styleDialog(dialog, users);
            dialog.showAndWait();
        });
    }

    @FXML
    public void dismissReport() {
        UserReport report = reports.getSelectionModel().getSelectedItem();
        Ui.attempt(() -> {
            requireChange(socialDAO.updateReportStatus(report.getReportId(), "DISMISSED"));
            UndoManager.record(admin, "ADMIN_REPORT_DISMISS", I18n.t("done.dismiss", report.getReportId()),
                    () -> UndoManager.require(socialDAO.updateReportStatus(report.getReportId(), report.getStatus())));
        });
    }

    // ---------- Campaigns ----------

    private void showPercent() {
        percentLabel.setText(I18n.t("admin.percent", (int) percentSlider.getValue()));
    }

    @FXML
    public void toggleCampaign() {
        Campaign campaign = campaigns.getSelectionModel().getSelectedItem();
        boolean active = !campaign.isActive();
        Ui.attempt(() -> {
            requireChange(campaignDAO.setActive(campaign.getCampaignId(), active));
            UndoManager.record(admin, "ADMIN_CAMPAIGN_TOGGLE",
                    I18n.t(active ? "done.campaign.on" : "done.campaign.off", campaign.getTitle()),
                    () -> UndoManager.require(campaignDAO.setActive(campaign.getCampaignId(), !active)));
        });
    }

    @FXML
    public void deleteCampaign() {
        Campaign c = campaigns.getSelectionModel().getSelectedItem();
        if (c == null) return;
        Ui.attempt(() -> {
            requireChange(campaignDAO.delete(c.getCampaignId()));
            refresh();
            UndoManager.record(admin, "ADMIN_CAMPAIGN_DELETE", I18n.t("done.campaign.delete", c.getTitle()),
                    () -> campaignDAO.create(c.getTitleTr(), c.getTitleEn(), c.getTargetCategory(),
                            c.getDiscountPercent(), c.getStartAt(), c.getEndAt(), c.isActive(), admin.getUserId()));
        });
    }

    // ---------- Admin Orders & Coupons ----------

    @FXML
    public void assignCarrier() {
        Order order = ordersTable.getSelectionModel().getSelectedItem();
        User targetCarrier = carrierAssignBox.getValue();
        if (order == null || targetCarrier == null) return;
        Integer previousCarrier = order.getCarrierId();
        Ui.attempt(() -> {
            boolean assigned = orderDAO.adminAssignCarrier(order.getOrderId(), previousCarrier, targetCarrier.getUserId(), order.getStatus());
            refresh();
            if (!assigned) throw new IllegalStateException(I18n.t("delivery.changed"));
            UndoManager.record(admin, "ADMIN_ASSIGN_CARRIER",
                    I18n.t("done.admin.assign", order.getOrderId(), targetCarrier.getFullName()),
                    () -> UndoManager.require(orderDAO.adminAssignCarrier(order.getOrderId(), targetCarrier.getUserId(), previousCarrier, order.getStatus())));
        });
    }

    @FXML
    public void cancelAdminOrder() {
        Order order = ordersTable.getSelectionModel().getSelectedItem();
        if (order == null) return;
        Ui.attempt(() -> {
            Integer giftCoupon = checkoutService.adminCancelOrder(order, I18n.t("admin.cancelled.note"));
            refresh();
            UndoManager.record(admin, "ADMIN_CANCEL_ORDER", I18n.t("done.cancel", order.getOrderId()),
                    () -> checkoutService.undoAdminCancel(order, giftCoupon));
        });
    }

    @FXML
    public void toggleCoupon() {
        Coupon coupon = couponsTable.getSelectionModel().getSelectedItem();
        if (coupon == null) return;
        boolean next = !coupon.isActive();
        Ui.attempt(() -> {
            requireChange(couponDAO.setActive(coupon.getCouponId(), next));
            refresh();
            UndoManager.record(admin, "ADMIN_COUPON_TOGGLE",
                    I18n.t(next ? "done.coupon.on" : "done.coupon.off", coupon.getCode()),
                    () -> UndoManager.require(couponDAO.setActive(coupon.getCouponId(), !next)));
        });
    }

    @FXML
    public void createCoupon() {
        Ui.attempt(() -> {
            String code = couponCodeField.getText().trim().toUpperCase();
            if (code.length() < 3 || code.length() > 40) throw new IllegalArgumentException(I18n.t("admin.coupon.error"));
            String type = couponTypeBox.getValue();
            BigDecimal val = Ui.decimal(couponValueField);
            BigDecimal min = Ui.decimal(couponMinField);
            int pts = Ui.integer(couponPointsField);
            // A fixed discount must stay below the smallest order, and a coupon is never free.
            boolean tooHigh = "PERCENT".equals(type) ? val.compareTo(new BigDecimal("90")) > 0 : val.compareTo(min) > 0;
            if (val.signum() <= 0 || tooHigh || min.signum() < 0 || pts < 1) {
                throw new IllegalArgumentException(I18n.t("admin.coupon.error"));
            }
            int id = couponDAO.createCoupon(code, type, val, min, pts);
            couponCodeField.clear();
            couponValueField.clear();
            refresh();
            UndoManager.record(admin, "ADMIN_COUPON_CREATE", I18n.t("done.coupon.add", code),
                    () -> UndoManager.require(couponDAO.deleteCoupon(id)));
        });
    }

    @FXML
    public void createCampaign() {
        Ui.attempt(() -> {
            String title = campaignTitle.getText().trim();
            String titleEn = campaignTitleEn.getText().trim();
            if (title.isEmpty() || titleEn.isEmpty()) throw new IllegalArgumentException(I18n.t("admin.error.title"));
            if (title.length() > 120 || titleEn.length() > 120) throw new IllegalArgumentException(I18n.t("admin.error.title.long"));
            LocalDateTime start = dateTime(startDate, startTime);
            LocalDateTime end = dateTime(endDate, endTime);
            if (!end.isAfter(start)) throw new IllegalArgumentException(I18n.t("admin.error.order"));
            if (!end.isAfter(LocalDateTime.now())) throw new IllegalArgumentException(I18n.t("admin.error.past"));

            int id = campaignDAO.create(title, titleEn, campaignCategory.getValue(),
                    BigDecimal.valueOf((int) percentSlider.getValue()), start, end, true, admin.getUserId());
            campaignTitle.clear();
            campaignTitleEn.clear();
            UndoManager.record(admin, "ADMIN_CAMPAIGN_CREATE", I18n.t("done.campaign.add", I18n.isTurkish() ? title : titleEn),
                    () -> UndoManager.require(campaignDAO.delete(id)));
        });
    }

    private static LocalDateTime dateTime(DatePicker date, TextField time) {
        try {
            return LocalDateTime.of(date.getValue(), LocalTime.parse(time.getText().trim()));
        } catch (DateTimeParseException | NullPointerException e) {
            throw new IllegalArgumentException(I18n.t("admin.error.time"));
        }
    }
}
