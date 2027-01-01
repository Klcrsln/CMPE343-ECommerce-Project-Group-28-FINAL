package controller;

import dao.CampaignDAO;
import dao.FavoritesDAO;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;
import model.Campaign;
import model.Product;
import model.User;
import service.ProductService;
import ui.CampaignBanner;
import ui.CollectionSection;
import ui.FestiveBanner;
import ui.FilterPanel;
import ui.Navigator;
import ui.NewYearCountdown;
import ui.Page;
import ui.ProductCard;
import ui.SecondHandSection;
import ui.Snow;
import ui.Ui;
import util.I18n;
import util.Motion;
import util.SmoothScroll;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Marketplace shop page: visual spotlight bar, 2-column split hero + deal-of-the-day panel,
 * recommended products strip, filterable product grid, and a row of promo banners at the bottom.
 */
public class ShopController implements Page {

    private static final double GAP = 16;
    private static final double FILTER_WIDTH = 210;
    /** Product ID of the New Year gift set in the sample data. */
    private static final int GIFT_SET = 46;
    /** Product IDs of the desk collection; the last one is the whole set. */
    private static final int[] COLLECTION = {47, 48, 49, 50};

    @FXML private ScrollPane scroll;
    @FXML private VBox page;
    @FXML private ToggleGroup categories;
    @FXML private StackPane festive;
    @FXML private StackPane collection;
    @FXML private StackPane secondHand;
    @FXML private HBox spotlightRow;
    @FXML private HBox heroRow;
    @FXML private StackPane hero;
    @FXML private VBox dealCard;
    @FXML private VBox recommended;
    @FXML private Label recommendedTitle;
    @FXML private TilePane recommendedGrid;
    @FXML private HBox filterBar;
    @FXML private Label countLabel;
    @FXML private ComboBox<String> sortBox;
    @FXML private HBox results;
    @FXML private VBox emptyBox;
    @FXML private Label emptyLabel;
    @FXML private TilePane grid;
    @FXML private HBox promoRow;

    private final ProductService productService = new ProductService();
    private final FavoritesDAO favoritesDAO = new FavoritesDAO();
    private final User user = Navigator.getCurrentUser();
    private final Timeline rotation = new Timeline(new KeyFrame(Duration.seconds(6), e -> showNextBanner()));
    private final PauseTransition resized = new PauseTransition(Duration.millis(120));

    private final FilterPanel filters = new FilterPanel(this::applyFilters);

    private List<Campaign> campaigns = List.of();
    /** The New Year slide comes before the campaigns while the season lasts. */
    private boolean newYear;
    private int banner = -1;
    private int columns;
    private double cardWidth;
    private double gridCardWidth;
    private String query = "";
    private String shown = "";
    /** Products in the sections above the list, to notice a new price, stock or picture. */
    private String showcase;

    @FXML
    public void initialize() {
        Ui.options(sortBox, code -> I18n.t("sort." + code),
                "RECOMMENDED", "PRICE_ASC", "PRICE_DESC", "RATING_DESC", "NAME_ASC");
        recommendedTitle.setText(I18n.t(user.canShop() ? "shop.foryou" : "shop.popular"));

        emptyBox.getChildren().add(0, Ui.drawing("search"));
        filters.setMinWidth(FILTER_WIDTH);
        filters.setMaxWidth(FILTER_WIDTH);
        results.getChildren().add(0, filters);

        // One category always stays selected.
        categories.selectedToggleProperty().addListener((obs, old, now) -> {
            if (now == null) old.setSelected(true);
        });

        resized.setOnFinished(e -> Ui.attempt(this::refresh));
        scroll.viewportBoundsProperty().addListener((obs, old, now) -> {
            if (old.getWidth() == now.getWidth()) return;
            if (columns == 0 && now.getWidth() >= 100) Ui.attempt(this::refresh);
            else resized.playFromStart();
        });

        rotation.setCycleCount(Animation.INDEFINITE);
        hero.setOnMouseEntered(e -> rotation.pause());
        hero.setOnMouseExited(e -> rotation.play());
    }

    @Override
    public void refresh() throws Exception {
        double width = scroll.getViewportBounds().getWidth();
        if (width < 100) return;
        // After a theme change the padding is zero until the styles are applied again.
        page.applyCss();
        resize(width - page.snappedLeftInset() - page.snappedRightInset());
        List<Campaign> running = new CampaignDAO().listCurrentlyRunning();
        if (banner < 0 || !describeCampaigns(running).equals(describeCampaigns(campaigns))) {
            campaigns = running;
            banner = -1;
            newYear = Snow.isSeason() && !campaigns.isEmpty();
            showNextBanner();
        }
        if (showcase == null) {
            buildSpotlightBar();
            buildPromoRow();
            Motion.revealOnScroll(scroll, List.of(collection, secondHand));
        }
        // These sections are hidden during a search, so typing does not have to load them.
        if (showcase == null || query.isBlank()) {
            List<Product> rated = productService.liveSearchAndSort("", "ALL", "RATING_DESC");
            if (!describe(rated).equals(showcase)) {
                showcase = describe(rated);
                shown = "";
                buildFestiveBanner(rated);
                buildStories(rated);
                buildDealCard(rated);
            }
        }
        if (rotation.getStatus() != Animation.Status.RUNNING) rotation.play();
        fill();
    }

    /**
     * Widest card with which the given number fits into one row. On a screen scaled to 125% or 150% the layout
     * rounds every width up, and without this check the last card of each row would not fit any more.
     */
    private double fit(double width, int count) {
        double room = (width - GAP * (count - 1)) / count;
        double card = Math.floor(room);
        return page.snapSizeX(card) > room ? card - 1 : card;
    }

    private void resize(double width) {
        columns = width < 1000 ? 4 : width < 1500 ? 5 : 6;
        cardWidth = fit(width, columns);
        // The filters take the place of one column.
        gridCardWidth = fit(width - page.snapSizeX(FILTER_WIDTH) - GAP, columns - 1);
        double height = Math.min(400, Math.max(300, width * 0.28));
        if (banner >= 0 && height != hero.getPrefHeight()) {
            hero.setPrefHeight(height);
            dealCard.setPrefHeight(height);
            showBanner(banner);
        }
        hero.setPrefHeight(height);
        dealCard.setPrefHeight(height);

        // The New Year banner reaches the edges of the window, so it ignores the padding of the page.
        Insets edge = page.getInsets();
        VBox.setMargin(festive, new Insets(-edge.getTop(), -edge.getRight(), 0, -edge.getLeft()));
        double visible = scroll.getViewportBounds().getHeight();
        double story = Math.max(480, Math.min(680, width * 0.5));
        collection.setPrefHeight(story);
        secondHand.setPrefHeight(story);
        festive.setPrefHeight(Math.max(280, Math.min(visible * 0.82, (width + edge.getLeft() + edge.getRight()) * 0.41)));
    }

    /** Shows the gift set in the New Year season, as long as it is on sale. */
    private void buildFestiveBanner(List<Product> catalogue) {
        festive.getChildren().clear();
        if (!Snow.isSeason()) return;
        Product giftSet = findInCatalogue(catalogue, GIFT_SET);
        if (giftSet != null && giftSet.getStock() > 0) {
            festive.getChildren().setAll(new FestiveBanner(giftSet));
        }
    }

    /** Builds the two sections with a large photo: the desk collection and the second-hand products. */
    private void buildStories(List<Product> catalogue) {
        collection.getChildren().clear();
        secondHand.getChildren().clear();
        List<Product> desk = new ArrayList<>();
        for (int id : COLLECTION) {
            Product product = findInCatalogue(catalogue, id);
            if (product != null) desk.add(product);
        }
        if (!desk.isEmpty()) collection.getChildren().setAll(new CollectionSection(desk));

        List<Product> used = catalogue.stream()
                .filter(p -> "SECONDHAND".equals(p.getCondition()) && p.getStock() > 0)
                .limit(2).collect(Collectors.toList());
        if (!used.isEmpty()) secondHand.getChildren().setAll(new SecondHandSection(used));
    }

    private static Product findInCatalogue(List<Product> catalogue, int productId) {
        for (Product p : catalogue) {
            if (p.getProductId() == productId) return p;
        }
        return null;
    }

    // ---------- Spotlight shortcut bar, Deal of the Day and promo row ----------

    /** Builds the row of shortcuts; every shortcut has its own small scene. */
    private void buildSpotlightBar() {
        spotlightRow.getChildren().clear();

        String[][] items = {
                {"ALL", "RATING_DESC", I18n.t("spot.toprated"), "spot_rated.jpg"},
                {"Clothing", "RECOMMENDED", I18n.t("cat.Clothing"), "spot_clothing.jpg"},
                {"Electronics", "RECOMMENDED", I18n.t("cat.Electronics"), "spot_electronics.jpg"},
                {"Home and Furniture", "RECOMMENDED", I18n.t("cat.HomeandFurniture"), "spot_home.jpg"},
                {"Stationery and Office", "RECOMMENDED", I18n.t("cat.StationeryandOffice"), "spot_office.jpg"},
                {"ALL", "PRICE_ASC", I18n.t("spot.bestprice"), "spot_price.jpg"},
                {"ALL", "PRICE_DESC", I18n.t("spot.premium"), "spot_featured.jpg"}
        };

        for (String[] item : items) {
            String cat = item[0];
            String sortCode = item[1];
            Region scene = Ui.photo(item[3], 0);
            StackPane frame = new StackPane(scene);
            frame.setMinSize(0, 0);
            frame.prefHeightProperty().bind(spotlightRow.widthProperty().multiply(0.06));
            // The scene grows under the mouse, but only inside its frame.
            Rectangle clip = new Rectangle();
            clip.widthProperty().bind(frame.widthProperty());
            clip.heightProperty().bind(frame.heightProperty());
            frame.setClip(clip);
            Label lbl = Ui.label(item[2], "hb-spot-label");
            lbl.setWrapText(true);

            VBox tile = new VBox(8, frame, lbl);
            tile.setPrefWidth(100); // The same width for all, whatever their text is.
            tile.setAlignment(Pos.TOP_CENTER);
            tile.getStyleClass().add("hb-spot-item");
            HBox.setHgrow(tile, Priority.ALWAYS);
            tile.setOnMouseClicked(e -> {
                sortBox.setValue(sortCode);
                browse(cat);
            });
            tile.setOnMouseEntered(e -> Motion.scale(scene, 1.08));
            tile.setOnMouseExited(e -> Motion.scale(scene, 1));
            spotlightRow.getChildren().add(tile);
        }
        Motion.stagger(spotlightRow.getChildren(), 60, 35);
    }
}
