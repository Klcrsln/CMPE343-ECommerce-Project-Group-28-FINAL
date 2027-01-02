package controller;

import dao.AddressDAO;
import dao.FavoritesDAO;
import dao.OrderDAO;
import dao.WalletCardDAO;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import model.CartItem;
import model.Coupon;
import model.Order;
import model.PriceQuote;
import model.Product;
import model.SavedAddress;
import model.SavedCard;
import model.User;
import model.UserCoupon;
import service.CartService;
import service.CheckoutService;
import service.CouponService;
import service.ProductService;
import ui.CartActions;
import ui.Navigator;
import ui.Page;
import ui.ProductCard;
import ui.Ui;
import util.ErrorText;
import util.I18n;
import util.Motion;
import util.PdfInvoiceGenerator;
import util.UndoManager;

import java.io.File;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/**
 * Cart, favorites and checkout: quantities, coupon, loyalty and campaign discounts, wallet or credit card payment.
 */
public class CartController implements Page {

    @FXML private ToggleButton cartTab;
    @FXML private ToggleButton favoritesTab;
    @FXML private VBox noFavorites;
    @FXML private TilePane favorites;
    @FXML private VBox emptyBox;
    @FXML private HBox body;
    @FXML private VBox items;
    @FXML private VBox summary;
    @FXML private ComboBox<UserCoupon> couponBox;
    @FXML private RadioButton walletOption;
    @FXML private RadioButton cardOption;
    @FXML private ComboBox<SavedCard> cardBox;
    @FXML private VBox newCard;
    @FXML private TextField holderField;
    @FXML private TextField numberField;
    @FXML private TextField expiryField;
    @FXML private PasswordField cvvField;
    @FXML private CheckBox saveCard;
    @FXML private ComboBox<SavedAddress> addressBookBox;
    @FXML private TextArea addressArea;

    private static final double FAVORITE_WIDTH = 210;

    private final CartService cartService = new CartService();
    private final CheckoutService checkoutService = new CheckoutService();
    private final CouponService couponService = new CouponService();
    private final User user = Navigator.getCurrentUser();
    /** Last choice of the card list: the customer types the card details. */
    private final SavedCard otherCard = new SavedCard(0, 0, "", "", "", "", "", BigDecimal.ZERO, BigDecimal.ZERO);
    private List<CartItem> cart = List.of();
    /** Total on the screen, which the customer confirms by paying. */
    private BigDecimal shownTotal = BigDecimal.ZERO;

    @FXML
    public void initialize() {
        emptyBox.getChildren().add(0, Ui.drawing("cart"));
        noFavorites.getChildren().add(0, Ui.drawing("favorites"));
        cardOption.selectedProperty().addListener(o -> showCardForm());
        holderField.setText(user.getFullName().toUpperCase());
        Ui.attempt(() -> {
            // Coupons, cards and the last delivery address are prepared once, so choices survive cart changes.
            Ui.options(couponBox, this::couponText, new UserCoupon());
            couponBox.getItems().addAll(couponService.getAvailableCoupons(user.getUserId()));
            Ui.options(cardBox, card -> card == otherCard ? I18n.t("cart.newcard")
                    : card.getCardAlias() + " ·· " + card.lastFour());
            cardBox.getItems().setAll(new WalletCardDAO().listCards(user.getUserId()));
            cardBox.getItems().add(otherCard);
            cardBox.getSelectionModel().selectFirst();
            Ui.options(addressBookBox, SavedAddress::toString);
            List<SavedAddress> savedAddrs = new AddressDAO().listByUser(user.getUserId());
            addressBookBox.getItems().setAll(savedAddrs);
            Ui.show(!savedAddrs.isEmpty(), addressBookBox);
            if (!savedAddrs.isEmpty()) {
                addressBookBox.getSelectionModel().selectFirst();
                addressArea.setText(savedAddrs.get(0).getFullAddress());
            } else {
                List<Order> orders = new OrderDAO().listOrdersByUser(user.getUserId());
                if (!orders.isEmpty()) addressArea.setText(orders.get(0).getDeliveryAddress());
            }
        });
        showCardForm();
    }

    @FXML
    public void pickSavedAddress() {
        SavedAddress chosen = addressBookBox.getValue();
        if (chosen != null) addressArea.setText(chosen.getFullAddress());
    }

    /** Shows the saved cards, and the empty card form if the customer has none or picks another card. */
    @FXML
    public void showCardForm() {
        boolean byCard = cardOption.isSelected();
        boolean typed = byCard && cardBox.getValue() == otherCard;
        Ui.show(byCard && cardBox.getItems().size() > 1, cardBox);
        if (typed && !newCard.isVisible()) Motion.enter(newCard, 0);
        Ui.show(typed, newCard);
    }

    /** Fills a valid test card for the demo. */
    @FXML
    public void fillSample() {
        numberField.setText("4532 0151 1283 0366");
        expiryField.setText("11/29");
        cvvField.setText("482");
    }

    private String couponText(UserCoupon owned) {
        Coupon coupon = owned.getCouponDetails();
        return coupon == null ? I18n.t("cart.nocoupon")
                : I18n.t("cart.coupon", coupon.getCode(), coupon.getDiscountLabel(), Ui.money(coupon.getMinOrderAmount()));
    }

    @Override
    public void refresh() throws Exception {
        boolean first = items.getChildren().isEmpty();
        cart = cartService.getCartItems(user.getUserId());
        items.getChildren().clear();
        for (CartItem item : cart) items.getChildren().add(line(item));
        if (first) Motion.stagger(items.getChildren(), 60, 50);
        fillFavorites();
        showView();
        walletOption.setText(I18n.t("cart.wallet", Ui.money(user.getWalletBalance())));
        refreshCouponsAndCards();
        showSummary();
    }

    /** Shows the favorite products that are still on sale. */
    private void fillFavorites() throws Exception {
        Set<Integer> ids = new FavoritesDAO().listProductIds(user.getUserId());
        favorites.getChildren().clear();
        for (Product product : new ProductService().liveSearchAndSort("", "ALL", "RECOMMENDED")) {
            if (ids.contains(product.getProductId())) favorites.getChildren().add(new ProductCard(product, FAVORITE_WIDTH, true));
        }
        cartTab.setText(I18n.t("cart.tab", cart.stream().mapToInt(CartItem::getQuantity).sum()));
        favoritesTab.setText(I18n.t("cart.favorites", favorites.getChildren().size()));
    }

    /** Switches between the cart and the favorites. One of them always stays selected. */
    @FXML
    public void showView() {
        if (!cartTab.isSelected() && !favoritesTab.isSelected()) {
            (favorites.isVisible() || noFavorites.isVisible() ? favoritesTab : cartTab).setSelected(true);
        }
        boolean showFavorites = favoritesTab.isSelected();
        boolean noneSaved = favorites.getChildren().isEmpty();
        Ui.show(showFavorites && noneSaved, noFavorites);
        Ui.show(showFavorites && !noneSaved, favorites);
        Ui.show(!showFavorites && cart.isEmpty(), emptyBox);
        Ui.show(!showFavorites && !cart.isEmpty(), body);
    }

    private void refreshCouponsAndCards() throws Exception {
        UserCoupon prevCoupon = couponBox.getValue();
        int prevCouponId = prevCoupon != null && prevCoupon.getCouponDetails() != null ? prevCoupon.getUserCouponId() : -1;
        List<UserCoupon> freshCoupons = couponService.getAvailableCoupons(user.getUserId());
        couponBox.getItems().setAll(new UserCoupon());
        couponBox.getItems().addAll(freshCoupons);
        couponBox.getItems().stream()
                .filter(c -> c.getCouponDetails() != null && c.getUserCouponId() == prevCouponId)
                .findFirst().ifPresentOrElse(couponBox::setValue, () -> couponBox.getSelectionModel().selectFirst());

        SavedCard prevCard = cardBox.getValue();
        int prevCardId = prevCard != null ? prevCard.getCardId() : -1;
        cardBox.getItems().setAll(new WalletCardDAO().listCards(user.getUserId()));
        cardBox.getItems().add(otherCard);
        if (prevCard == otherCard) {
            cardBox.setValue(otherCard);
        } else {
            cardBox.getItems().stream().filter(c -> c.getCardId() == prevCardId)
                    .findFirst().ifPresentOrElse(cardBox::setValue, () -> cardBox.getSelectionModel().selectFirst());
        }
        showCardForm();
    }

    private HBox line(CartItem item) {
        StackPane tile = new StackPane(Ui.picture(item.getImageBytes(), 76, 60));
        tile.getStyleClass().add("tile");
        tile.setMinSize(96, 76);

        Label unit = Ui.label(Ui.money(item.getUnitPrice()), "muted");
        VBox text = new VBox(4, Ui.label(item.getProductName(), "strong"), unit);
        if (item.isLowStock()) text.getChildren().add(Ui.label(I18n.t("cart.lowstock"), "warning"));
        text.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(text, Priority.ALWAYS);

        int quantity = item.getQuantity();
        Label count = Ui.label(String.valueOf(quantity), "strong");
        count.setMinWidth(22);
        count.setAlignment(Pos.CENTER);
        HBox stepper = new HBox(4,
                Ui.button("−", "step", () -> CartActions.change(item, quantity - 1)), count,
                Ui.button("+", "step", () -> CartActions.change(item, quantity + 1)));
        stepper.setAlignment(Pos.CENTER);

        Label total = Ui.label(Ui.money(item.getUnitPrice().multiply(BigDecimal.valueOf(quantity))), "strong");
        total.setMinWidth(100);
        total.setAlignment(Pos.CENTER_RIGHT);
        HBox row = new HBox(16, tile, text, stepper, total,
                Ui.button(I18n.t("btn.delete"), "ghost", () -> CartActions.change(item, 0)));
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("row");
        return row;
    }

    @FXML
    public void showSummary() {
        if (cart.isEmpty() || couponBox.getValue() == null) return;
        summary.getChildren().clear();
        try {
            PriceQuote q = checkoutService.buildQuote(user.getUserId(), cart, couponBox.getValue().getCouponDetails());
            addAmount(I18n.t("cart.subtotal"), q.getSubtotal(), "");
            addAmount(I18n.t("cart.vat"), q.getVat(), "");
            addAmount(q.getCampaignTitle(), q.getCampaignDiscount(), "−");
            addAmount(I18n.t("cart.loyalty", q.getLoyaltyTier()), q.getLoyaltyDiscount(), "−");
            addAmount(I18n.t("cart.discount"), q.getCouponDiscount(), "−");
            addAmount(I18n.t("cart.shipping"), q.getShippingFee(), "");
            HBox total = new HBox(Ui.label(I18n.t("cart.total"), "h2"), Ui.spacer(), Ui.label(Ui.money(q.getTotal()), "price-big"));
            total.setAlignment(Pos.BASELINE_LEFT);
            summary.getChildren().add(total);
            shownTotal = q.getTotal();
        } catch (Exception e) {
            UndoManager.showInfoToast(ErrorText.of(e));
            couponBox.getSelectionModel().selectFirst();
        }
    }

    private void addAmount(String name, BigDecimal amount, String sign) {
        if (amount.signum() == 0) return;
        Label value = Ui.label(sign + Ui.money(amount));
        value.setMinWidth(Label.USE_PREF_SIZE);
        summary.getChildren().add(new HBox(8, Ui.label(name, sign.isEmpty() ? "muted" : "saving"), Ui.spacer(), value));
    }

    @FXML
    public void pay() {
        Ui.attempt(() -> {
            // If something was sold out meanwhile, the customer sees the new total before paying.
            if (Navigator.matchStock()) return;
            UserCoupon coupon = couponBox.getValue();
            Integer couponId = coupon.getCouponDetails() == null ? null : coupon.getUserCouponId();
            String address = addressArea.getText();
            CheckoutService.CheckoutResult result;
            try {
                result = checkout(couponId, address);
            } catch (Exception e) {
                // Prices or stock may be the reason, so the cart shows the current ones again.
                refresh();
                throw e;
            }
            File invoice = saveInvoice(result.order);
            Navigator.go("OrderPlaced", (OrderPlacedController page) -> page.show(result, invoice));
            UndoManager.record(user, "CHECKOUT", I18n.t("done.order", result.order.getOrderId()), () -> {
                checkoutService.undoCheckout(result);
                // The order no longer exists, so its invoice must not stay behind.
                if (invoice != null) invoice.delete();
                Navigator.go("Cart");
            });
        });
    }

    /** Creates the PDF invoice; the order is already paid, so a file problem must not look like a failed order. */
    private File saveInvoice(Order order) {
        try {
            return PdfInvoiceGenerator.saveInvoice(order, user.getFullName());
        } catch (Exception e) {
            return null;
        }
    }

    /** Pays with the selected method. */
    private CheckoutService.CheckoutResult checkout(Integer couponId, String address) throws Exception {
        if (walletOption.isSelected()) {
            return checkoutService.processCheckout(user, shownTotal, couponId, "WALLET", null, address);
        }
        if (cardBox.getValue() != otherCard) {
            return checkoutService.processCheckout(user, shownTotal, couponId, "CREDIT_CARD", cardBox.getValue().getCardId(), address);
        }
        return checkoutService.processCheckoutWithNewCard(user, shownTotal, couponId, address, holderField.getText(),
                numberField.getText(), expiryField.getText().trim(), cvvField.getText().trim(), saveCard.isSelected());
    }

    @FXML
    public void goShopping() {
        Navigator.go("Shop");
    }
}
