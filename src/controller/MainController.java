package controller;

import dao.SocialGameDAO;
import dao.UserDAO;
import dao.WalletCardDAO;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.css.PseudoClass;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import model.CartItem;
import model.Role;
import model.Story;
import model.User;
import service.CartService;
import ui.Avatar;
import ui.Navigator;
import ui.Page;
import ui.Ui;
import util.I18n;
import util.Motion;
import util.SmoothScroll;
import util.ThemeManager;
import util.UndoManager;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Main window: header, role-based navigation and the area in which pages are shown.
 */
public class MainController {

    private static final PseudoClass ACTIVE = PseudoClass.getPseudoClass("active");

    @FXML private StackPane root;
    @FXML private HBox header;
    @FXML private HBox nav;
    @FXML private TextField searchField;
    @FXML private Region gap;
    @FXML private Button undoButton;
    @FXML private Button cartButton;
    @FXML private MenuButton userMenu;
    @FXML private MenuItem walletItem;
    @FXML private MenuItem statsItem;
    @FXML private Button signInButton;
    @FXML private StackPane content;
    @FXML private Button supportButton;

    private final User user = Navigator.getCurrentUser();
    private final CartService cartService = new CartService();
    private final WalletCardDAO walletDAO = new WalletCardDAO();
    private final SocialGameDAO socialDAO = new SocialGameDAO();
    private final UserDAO userDAO = new UserDAO();

    /** A page the user can return to; it is kept in memory with its scroll position and open tab. */
    private static class Visit {
        private final String name;
        private final Consumer<Page> setup;
        private final FXMLLoader loader;

        private Visit(String name, Consumer<Page> setup, FXMLLoader loader) {
            this.name = name;
            this.setup = setup;
            this.loader = loader;
        }
    }

    /** Pages with a back button; every other page starts a new way through the shop. */
    private static final Set<String> SUB_PAGES = Set.of("ProductDetail", "SellerProfile", "TryOn");

    private final Deque<Visit> history = new ArrayDeque<>();
    private Visit current;
    private FXMLLoader shop;
    private FXMLLoader support;
    private Page page;
    /** Unread messages shown in the header. */
    private int unread;
    private String messageState = "";

    @FXML
    public void initialize() {
        UndoManager.bindHost(root, this::refresh);

        Set<String> allowed = new HashSet<>();
        if (user.canShop()) allowed.addAll(List.of("Shop", "Orders", "Messages", "Games"));
        if (user.canSell()) allowed.add("Seller");
        if (user.canAdminister()) allowed.add("Admin");
        if (user.canDeliver()) allowed.add("Deliveries");
        nav.getChildren().forEach(n -> Ui.show(allowed.contains(n.getUserData()), n));

        Ui.show(!allowed.isEmpty(), nav);
        boolean member = user.getUserId() > 0;
        Ui.show(user.canShop(), cartButton);
        Ui.show(member, undoButton, userMenu);
        Ui.show(!member, signInButton);
        Ui.show(!user.canDeliver(), searchField);
        Ui.show(user.canDeliver(), gap);
        walletItem.setVisible(user.canShop());
        statsItem.setVisible(member);

        // Live search: results follow every typed letter, Enter is not needed.
        searchField.textProperty().addListener((obs, old, text) -> {
            // After a language change the old text is put back before any page is open.
            if (current == null) return;
            if (!"Shop".equals(current.name)) open("Shop", p -> { });
            ((ShopController) page).search(text);
        });
        Motion.stagger(header.getChildren(), 100, 40);
        if (member) watchAccount();
    }

    /**
     * Checks the account and the cart every few seconds: an admin may ban the user, and other customers
     * may buy the last items meanwhile.
     */
    private void watchAccount() {
        Timeline timer = new Timeline();
        timer.getKeyFrames().add(new KeyFrame(Duration.seconds(5), e -> {
            // The timer ends with its window, or when the language change replaces this view.
            if (root.getScene() == null || !root.getScene().getWindow().isShowing()) timer.stop();
            else if (!leaveIfBlocked()) {
                matchStock();
                checkMessages();
            }
        }));
        timer.setCycleCount(Timeline.INDEFINITE);
        timer.play();
    }

    /** Signs out a user who was banned or is no longer a seller; returns true if the window has been left. */
    private boolean leaveIfBlocked() {
        // An open dialog belongs to this page, so it is closed by the user first.
        if (Window.getWindows().filtered(w -> w instanceof Stage).size() > 1) return false;
        String[] reason = new String[1];
        Ui.attempt(() -> {
            User now = userDAO.findById(user.getUserId());
            if (now == null || now.isBanned()) reason[0] = "err.banned";
            else if (user.getRole() == Role.SELLER && now.getRole() != Role.SELLER) reason[0] = "login.notseller";
        });
        if (reason[0] == null) return false;
        LoginController.openAtForm(I18n.t(reason[0]));
        Navigator.openLoginWindow((Stage) root.getScene().getWindow());
        return true;
    }

    /**
     * Takes sold-out products out of the cart and tells the customer about it.
     *
     * @return true if the cart has changed
     */
    public boolean matchStock() {
        if (!user.canShop()) return false;
        List<String> messages = new ArrayList<>();
        Ui.attempt(() -> messages.addAll(cartService.matchStock(user.getUserId())));
        if (messages.isEmpty()) return false;
        if ("Cart".equals(current.name)) Ui.attempt(page::refresh);
        Ui.attempt(this::refreshCounters);
        UndoManager.showInfoToast(String.join("\n", messages));
        return true;
    }

    /** Opens the first page of the user's role. */
    public void openHome() {
        open(user.getHomePage(), p -> { });
    }

    /** Shows the page that was open before the language changed. */
    public void continueFrom(MainController old) {
        searchField.setText(old.searchField.getText());
        // The kept pages are in the old language, so they are loaded again when the user returns to them.
        for (Visit visit : old.history) history.addLast(new Visit(visit.name, visit.setup, null));
        show(old.current.name, old.current.setup, null);
    }

    /**
     * Replaces the current page.
     *
     * @param name  page name; {@code name + "View.fxml"} is loaded
     * @param setup receives the controller before the page is shown
     * @param <T>   controller type
     */
    @SuppressWarnings("unchecked")
    public <T extends Page> void open(String name, Consumer<T> setup) {
        if (!SUB_PAGES.contains(name)) history.clear();
        else if (current != null) history.push(current);
        show(name, (Consumer<Page>) setup, null);
    }

    /** Returns to the page from which the current one was opened. */
    public void back() {
        if (history.isEmpty()) {
            openHome();
            return;
        }
        Visit visit = history.pop();
        show(visit.name, visit.setup, visit.loader);
    }

    /** @param kept page that is still in memory, or null to load it */
    private void show(String name, Consumer<Page> setup, FXMLLoader kept) {
        // The shop always stays in memory, because it is the largest page.
        FXMLLoader loader = kept != null ? kept : "Shop".equals(name) && shop != null ? shop : Navigator.load(name + "View");
        if ("Shop".equals(name) && shop == null) {
            shop = loader;
            ((ShopController) shop.getController()).startWith(searchField.getText());
        }

        current = new Visit(name, setup, loader);
        page = loader.getController();
        if (kept == null) setup.accept(page);

        Node view = loader.getRoot();
        if (view instanceof ScrollPane && !view.getProperties().containsKey("smooth")) {
            SmoothScroll.install((ScrollPane) view);
        }
        content.getChildren().setAll(view);
        Motion.enter(view, 0);
        nav.getChildren().forEach(n -> n.pseudoClassStateChanged(ACTIVE, name.equals(n.getUserData())));
        showSupportButton();
        refresh();
        matchStock();
    }

    /** Reads the visible page and the header counters again. */
    private void refresh() {
        Avatar.clear();
        Ui.attempt(page::refresh);
        userMenu.setText(user.getName());
        if (user.getUserId() > 0) userMenu.setGraphic(Avatar.of(user.getUserId(), user.getFullName(), 24));
        updateCounters();
    }

    /** Reads the numbers in the header again. */
    public void updateCounters() {
        if (user.canShop()) Ui.attempt(this::refreshCounters);
    }

    /** Shows messages that have arrived or were taken back since the last check. */
    private void checkMessages() {
        if (!user.canShop()) return;
        String[] now = {messageState};
        Ui.attempt(() -> now[0] = socialDAO.messageState(user.getUserId()));
        if (now[0].equals(messageState)) return;
        if ("Messages".equals(current.name)) Ui.attempt(page::refresh);
        updateCounters();
    }

    private void refreshCounters() throws Exception {
        user.setWalletBalance(walletDAO.getWalletBalance(user.getUserId()));
        walletItem.setText(I18n.t("nav.wallet") + "  ·  " + Ui.money(user.getWalletBalance()));
        int count = cartService.getCartItems(user.getUserId()).stream().mapToInt(CartItem::getQuantity).sum();
        String text = I18n.t("nav.cart") + " (" + count + ")";
        if (!text.equals(cartButton.getText())) {
            cartButton.setText(text);
            Motion.pulse(cartButton);
        }
        unread = socialDAO.countUnreadMessages(user.getUserId());
        messageState = socialDAO.messageState(user.getUserId());
        for (Node n : nav.getChildren()) {
            if ("Messages".equals(n.getUserData()) && n instanceof Button) {
                ((Button) n).setText(unread > 0 ? I18n.t("nav.messages") + " (" + unread + ")" : I18n.t("nav.messages"));
            }
        }
    }

    @FXML
    public void openPage(ActionEvent e) {
        Object source = e.getSource();
        Object name = source instanceof MenuItem ? ((MenuItem) source).getUserData() : ((Node) source).getUserData();
        open((String) name, p -> { });
    }

    @FXML
    public void goHome() {
        searchField.clear();
        openHome();
    }

    @FXML
    public void openUndoCenter() {
        root.getChildren().add(Navigator.load("UndoView").getRoot());
    }

    /** Shows stories over the whole window; the page below reads its data again afterwards. */
    public void openStories(List<Story> stories, int start) {
        FXMLLoader loader = Navigator.load("StoryView");
        root.getChildren().add(loader.getRoot());
        ((StoryController) loader.getController()).open(stories, start, this::refresh);
    }

    @FXML
    public void openSupport() {
        if (support == null) {
            support = Navigator.load("SupportView");
            StackPane.setAlignment(support.getRoot(), Pos.BOTTOM_RIGHT);
            StackPane.setMargin(support.getRoot(), new Insets(20));
            root.getChildren().add(support.getRoot());
        }
        Ui.show(false, supportButton);
        ((SupportController) support.getController()).open(this::showSupportButton);
    }

    /** The button is hidden while the chat is open and for roles that do not shop. */
    private void showSupportButton() {
        boolean chatOpen = support != null && ((Node) support.getRoot()).isVisible();
        boolean customer = user.canShop() || user.getUserId() == 0;
        Ui.show(customer && !chatOpen, supportButton);
    }

    @FXML
    public void toggleLanguage() {
        I18n.toggle();
        Navigator.reload(root.getScene(), "MainView");
    }

    @FXML
    public void toggleTheme() {
        ThemeManager.toggleDarkMode(root.getScene());
        Ui.attempt(page::refresh);
    }

    @FXML
    public void logout() {
        // A guest presses "Sign in", so the form is shown right away.
        if (user.getUserId() == 0) LoginController.openAtForm(null);
        Navigator.openLoginWindow((Stage) root.getScene().getWindow());
    }
}
