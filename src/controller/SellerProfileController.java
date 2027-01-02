package controller;

import dao.FavoritesDAO;
import dao.FollowDAO;
import dao.StoryDAO;
import dao.UserDAO;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tab;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import model.Product;
import model.Rating;
import model.Role;
import model.Story;
import model.User;
import service.ProductService;
import ui.Avatar;
import ui.Navigator;
import ui.Page;
import ui.ProductCard;
import ui.SellerActions;
import ui.StoryRow;
import ui.Ui;
import util.I18n;
import util.UndoManager;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Public profile of a seller: average rating, all products on sale and the reviews of these products.
 */
public class SellerProfileController implements Page {

    private static final double CARD_WIDTH = 210;

    @FXML private StackPane avatar;
    @FXML private Label nameLabel;
    @FXML private Label sinceLabel;
    @FXML private Button followButton;
    @FXML private Hyperlink messageLink;
    @FXML private Hyperlink reportLink;
    @FXML private HBox facts;
    @FXML private VBox highlightBox;
    @FXML private HBox highlights;
    @FXML private Tab productsTab;
    @FXML private ComboBox<String> productSort;
    @FXML private Label noProducts;
    @FXML private TilePane products;
    @FXML private Tab reviewsTab;
    @FXML private VBox scores;
    @FXML private ComboBox<String> reviewSort;
    @FXML private VBox reviews;

    private final ProductService productService = new ProductService();
    private final User user = Navigator.getCurrentUser();
    private final FollowDAO followDAO = new FollowDAO();
    private final StoryDAO storyDAO = new StoryDAO();
    private int sellerId;
    private boolean following;
    private User seller;

    @FXML
    public void initialize() {
        Ui.options(productSort, code -> I18n.t("sort." + code),
                "RECOMMENDED", "PRICE_ASC", "PRICE_DESC", "RATING_DESC", "NAME_ASC");
        Ui.options(reviewSort, code -> I18n.t("reviews." + code), "NEWEST", "RATING_DESC", "RATING_ASC");
    }

    /**
     * Opens the profile of a seller.
     *
     * @param sellerId user ID of the seller
     */
    public static void open(int sellerId) {
        Navigator.go("SellerProfile", (SellerProfileController page) -> page.sellerId = sellerId);
    }

    @Override
    public void refresh() throws Exception {
        seller = new UserDAO().findById(sellerId);
        nameLabel.setText(seller.getFullName());
        DateTimeFormatter month = DateTimeFormatter.ofPattern("MMMM yyyy", new Locale(I18n.isTurkish() ? "tr" : "en"));
        sinceLabel.setText(I18n.t("profile.since", seller.getCreatedAt().format(month)));
        boolean selling = seller.getRole() == Role.SELLER && !seller.isBanned();
        Ui.show(user.canShop() && user.getUserId() != sellerId && selling, messageLink, reportLink);
        following = followDAO.isFollowing(user.getUserId(), sellerId);
        followButton.setText(I18n.t(following ? "profile.unfollow" : "profile.follow"));
        followButton.getStyleClass().removeAll("primary", "secondary");
        followButton.getStyleClass().add(following ? "secondary" : "primary");
        Ui.show(user.canShop() && user.getUserId() != sellerId && (following || selling), followButton);
        showStories();
        showProducts();
        showReviews();
    }

    /** The picture of the seller opens the current stories; the kept ones stand below. */
    private void showStories() throws Exception {
        List<Story> current = storyDAO.listCurrent(user.getUserId(), sellerId);
        avatar.getChildren().setAll(Avatar.of(sellerId, seller.getFullName(), 72));
        avatar.getStyleClass().removeAll("story-new", "story-seen", "clickable");
        if (!current.isEmpty()) {
            avatar.getStyleClass().addAll(current.stream().allMatch(Story::isSeen) ? "story-seen" : "story-new", "clickable");
        }
        avatar.setOnMouseClicked(e -> {
            if (!current.isEmpty()) Navigator.openStories(current, 0);
        });
        List<Story> kept = storyDAO.listHighlights(user.getUserId(), sellerId);
        StoryRow.fillHighlights(highlights, kept);
        Ui.show(!kept.isEmpty(), highlightBox);
    }

    /** Follows the seller, or stops following. */
    @FXML
    public void follow() {
        boolean now = !following;
        Ui.attempt(() -> {
            UndoManager.require(followDAO.setFollowing(user.getUserId(), sellerId, now));
            UndoManager.record(user, "FOLLOW", I18n.t(now ? "done.follow" : "done.unfollow", seller.getFullName()),
                    () -> UndoManager.require(followDAO.setFollowing(user.getUserId(), sellerId, !now)));
        });
    }

    private void showProducts() throws Exception {
        Set<Integer> favorites = user.canShop() ? new FavoritesDAO().listProductIds(user.getUserId()) : Set.of();
        products.getChildren().clear();
        for (Product product : productService.liveSearchAndSort("", "ALL", productSort.getValue())) {
            if (product.getSellerId() == sellerId) {
                products.getChildren().add(new ProductCard(product, CARD_WIDTH, favorites.contains(product.getProductId())));
            }
        }
        int count = products.getChildren().size();
        Ui.show(count == 0, noProducts);
        productsTab.setText(I18n.t("profile.products", count));
    }

    private void showReviews() throws Exception {
        List<Rating> list = productService.listSellerReviews(sellerId, reviewSort.getValue());
        reviews.getChildren().clear();
        for (Rating rating : list) {
            VBox row = ProductDetailController.reviewRow(rating);
            row.getChildren().add(1, Ui.label(rating.getProductName(), "muted"));
            reviews.getChildren().add(row);
        }
        if (list.isEmpty()) reviews.getChildren().add(Ui.label(I18n.t("profile.noreviews"), "muted"));
        reviewsTab.setText(I18n.t("detail.tab.reviews", list.size()));

        double average = productService.sellerRating(sellerId);
        facts.getChildren().setAll(
                fact(String.valueOf(followDAO.countFollowers(sellerId)), "profile.followers"),
                fact(list.isEmpty() ? "—" : String.format("★ %.1f", average), "profile.rating"),
                fact(String.valueOf(list.size()), "profile.reviews"),
                fact(String.valueOf(productService.countSold(sellerId)), "profile.sold"));
        showScores(list);
    }

    private static VBox fact(String value, String titleKey) {
        VBox box = new VBox(2, Ui.label(value, "h2"), Ui.label(I18n.t(titleKey), "muted"));
        box.setAlignment(Pos.CENTER);
        box.setMinWidth(VBox.USE_PREF_SIZE);
        return box;
    }

    /** Shows how many reviews gave five stars, four stars and so on. */
    private void showScores(List<Rating> list) {
        scores.getChildren().clear();
        Ui.show(!list.isEmpty(), scores);
        for (int score = 5; score >= 1; score--) {
            int stars = score;
            long count = list.stream().filter(r -> r.getScore() == stars).count();
            ProgressBar bar = new ProgressBar(list.isEmpty() ? 0 : (double) count / list.size());
            bar.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(bar, Priority.ALWAYS);
            Label number = Ui.label(String.valueOf(count), "muted");
            number.setMinWidth(22);
            HBox row = new HBox(8, Ui.label(score + " ★", "stars"), bar, number);
            row.setAlignment(Pos.CENTER_LEFT);
            scores.getChildren().add(row);
        }
    }

    @FXML
    public void sortProducts() {
        if (seller != null) Ui.attempt(this::showProducts);
    }

    @FXML
    public void sortReviews() {
        if (seller != null) Ui.attempt(this::showReviews);
    }

    @FXML
    public void ask() {
        SellerActions.ask(sellerId, seller.getFullName(), nameLabel);
    }

    @FXML
    public void report() {
        SellerActions.report(sellerId, seller.getFullName(), I18n.t("profile.report"), nameLabel);
    }

    @FXML
    public void back() {
        Navigator.back();
    }
}
