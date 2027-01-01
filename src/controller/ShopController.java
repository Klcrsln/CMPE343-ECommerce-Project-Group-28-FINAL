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

    private void buildDealCard(List<Product> rated) {
        dealCard.getChildren().clear();
        if (rated.isEmpty()) return;

        // Pick first product on sale, or highest-rated product
        Product featured = rated.stream().filter(Product::isOnSale).findFirst().orElse(rated.get(0));

        Label heading = Ui.label(I18n.t("shop.deal.title"), "hb-deal-heading");
        ImageView img = Ui.picture(featured.getImageBytes(), 230, 104);
        img.fitHeightProperty().bind(hero.prefHeightProperty().multiply(0.36));
        StackPane imgWrap = new StackPane(img);
        VBox.setVgrow(imgWrap, Priority.ALWAYS);
        imgWrap.getStyleClass().add("hb-deal-image");

        Label name = Ui.label(featured.getName(), "strong");
        name.setWrapText(true);
        name.setMaxHeight(38);

        HBox priceRow = new HBox(8, Ui.label(Ui.money(featured.getSalePrice()), "price", featured.isOnSale() ? "sale" : "no-sale"));
        if (featured.isOnSale()) priceRow.getChildren().add(Ui.label(Ui.money(featured.getEffectivePrice()), "old-price"));
        priceRow.setAlignment(Pos.CENTER);

        Button cta = Ui.button(I18n.t("shop.deal.cta"), "primary", () -> ProductCard.open(featured));
        cta.setMaxWidth(Double.MAX_VALUE);

        VBox inner = new VBox(8, imgWrap, name, priceRow, cta);
        inner.setAlignment(Pos.CENTER);
        inner.getStyleClass().add("hb-deal-inner");
        VBox.setVgrow(inner, Priority.ALWAYS);

        dealCard.setAlignment(Pos.CENTER);
        dealCard.getChildren().addAll(heading, inner);
        dealCard.setOnMouseEntered(e -> Motion.scale(img, 1.07));
        dealCard.setOnMouseExited(e -> Motion.scale(img, 1.0));
        Motion.enter(dealCard, 140);
    }

    private void buildPromoRow() {
        promoRow.getChildren().clear();
        String[][] promos = {
                {"Clothing", I18n.t("cat.Clothing"), I18n.t("promo.clothing")},
                {"Home and Furniture", I18n.t("cat.HomeandFurniture"), I18n.t("promo.home")},
                {"Electronics", I18n.t("cat.Electronics"), I18n.t("promo.electronics")},
                {"Stationery and Office", I18n.t("cat.StationeryandOffice"), I18n.t("promo.office")}
        };
        for (String[] promo : promos) {
            Region photo = Ui.photo("room_" + photoOf(promo[0]) + ".jpg", 0);
            Region shade = new Region();
            shade.getStyleClass().add("promo-shade");
            VBox text = new VBox(4, Ui.label(promo[1], "h2"), Ui.label(promo[2]));
            text.setAlignment(Pos.BOTTOM_LEFT);
            text.getStyleClass().add("promo-text");

            // The whole card is a button, so it can be used with the keyboard too.
            Button card = Ui.button("", "promo-card", () -> browse(promo[0]));
            card.setGraphic(new StackPane(photo, shade, text));
            card.setAccessibleText(promo[1]);
            card.setPrefWidth(100);
            card.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(card, Priority.ALWAYS);
            photo.prefWidthProperty().bind(card.widthProperty().subtract(8));
            promoRow.getChildren().add(card);
        }
    }

    // ---------- Product grid ----------

    private void fill() throws Exception {
        // The main page has no filters; they appear when a category is selected.
        String cat = selectedCategory();
        boolean inCategory = !"ALL".equals(cat);
        if (!inCategory) filters.clear();
        Ui.show(inCategory, filters);
        double gridCard = inCategory ? gridCardWidth : cardWidth;
        java.util.Set<Integer> favIds = user.canShop() ? favoritesDAO.listProductIds(user.getUserId()) : java.util.Set.of();
        List<Product> products = filters.apply(cat,
                productService.liveSearchAndSort(query, cat, sortBox.getValue()));
        List<Product> picks = productService.recommend(user.getUserId(), columns);

        // Nothing is rebuilt while the same products are on the screen.
        boolean searching = !query.isBlank();
        String state = searching + " " + cardWidth + " " + gridCard + favIds + describe(products) + describe(picks);
        if (state.equals(shown)) return;
        shown = state;

        Ui.show(!searching, spotlightRow, heroRow, recommended, promoRow);
        for (StackPane section : List.of(festive, collection, secondHand)) {
            Ui.show(!searching && !section.getChildren().isEmpty(), section);
        }
        Ui.show(products.isEmpty(), emptyBox);
        emptyLabel.setText(I18n.t(filters.isActive() ? "filter.empty" : "shop.empty"));
        countLabel.setText(I18n.t("shop.count", products.size()));
        show(recommendedGrid, picks, cardWidth, favIds);
        show(grid, products, gridCard, favIds);
    }

    private void show(TilePane pane, List<Product> products, double cardWidth, java.util.Set<Integer> favIds) {
        List<ProductCard> cards = products.stream()
                .map(p -> new ProductCard(p, cardWidth, favIds.contains(p.getProductId())))
                .collect(Collectors.toList());
        pane.getChildren().setAll(cards);
        Motion.revealOnScroll(scroll, cards);
    }

    private static String describe(List<Product> products) {
        return products.stream().map(p -> p.getProductId() + ":" + p.getName() + p.getSalePrice() + p.getStock() + p.getRatingAvg()
                        + "v" + p.getVersion())
                .collect(Collectors.joining(",", "|", ""));
    }

    private String selectedCategory() {
        return (String) categories.getSelectedToggle().getUserData();
    }

    /** Lists the products again and keeps the page where it is, although its height changes. */
    private void applyFilters() {
        double y = scroll.getVvalue() * hiddenHeight();
        Ui.attempt(this::refresh);
        scroll.layout();
        scroll.setVvalue(hiddenHeight() <= 0 ? 0 : Math.min(1, y / hiddenHeight()));
        // After a short list the user would look at an empty area, so the page returns to the first product.
        double productsEnd = grid.localToScene(0, grid.getHeight()).getY() - scroll.localToScene(0, 0).getY();
        if (productsEnd < 200) SmoothScroll.to(scroll, filterBar);
    }

    private double hiddenHeight() {
        return page.getHeight() - scroll.getViewportBounds().getHeight();
    }

    /** Sets the search text before the page is shown for the first time. */
    void startWith(String text) {
        query = text;
    }

    /** Filters the grid while the user types. */
    public void search(String text) {
        query = text;
        scroll.setVvalue(0);
        Ui.attempt(this::refresh);
    }

    @FXML
    public void filter() {
        Ui.attempt(this::refresh);
    }

    @FXML
    public void sort() {
        Ui.attempt(this::refresh);
    }

    @FXML
    public void backToTop() {
        SmoothScroll.to(scroll, scroll.getContent());
    }

    // ---------- Campaign banner ----------

    private void showNextBanner() {
        boolean closed = banner >= 0 && (hero.getScene() == null || !hero.getScene().getWindow().isShowing());
        if (closed) {
            rotation.stop();
            return;
        }
        if (banner >= 0 && slideCount() < 2) return;
        showBanner(slideCount() == 0 ? 0 : (banner + 1) % slideCount());
    }

    /** Text that changes with everything the banners show. */
    private static String describeCampaigns(List<Campaign> campaigns) {
        return campaigns.stream().map(c -> c.getCampaignId() + " " + c.getTitle() + c.getDiscountPercent() + c.getEndAt())
                .collect(Collectors.joining(","));
    }

    private int slideCount() {
        return campaigns.size() + (newYear ? 1 : 0);
    }

    private void showBanner(int index) {
        banner = index;
        Node slide = newYear && index == 0 ? newYearSlide() : campaignSlide(index);
        Node previous = hero.getChildren().isEmpty() ? null : hero.getChildren().get(hero.getChildren().size() - 1);
        hero.getChildren().add(slide);
        slide.setOpacity(0);
        Motion.fade(slide, 1, 450, () -> hero.getChildren().remove(previous));
    }

    /** Creates the buttons that open the slides directly. */
    private HBox dots(int index) {
        HBox dots = new HBox(6);
        for (int i = 0; i < slideCount() && slideCount() > 1; i++) {
            int target = i;
            Button dot = Ui.button("", i == index ? "dot-active" : "dot", () -> {
                rotation.jumpTo(Duration.ZERO);
                showBanner(target);
            });
            dot.setAccessibleText(newYear && i == 0 ? I18n.t("newyear.title") : campaigns.get(newYear ? i - 1 : i).getTitle());
            dots.getChildren().add(dot);
        }
        return dots;
    }

    private Node newYearSlide() {
        BigDecimal highest = campaigns.stream().map(Campaign::getDiscountPercent).max(BigDecimal::compareTo).get();
        CampaignBanner slide = new CampaignBanner("banner_newyear.jpg", true, I18n.t("newyear.title"));
        slide.addDiscount(percent(highest), I18n.t("campaign.discount"), I18n.t("campaign.max"));
        slide.add(new NewYearCountdown());
        slide.add(Ui.button(I18n.t("newyear.browse"), "poster-button", () -> browse("ALL")));
        slide.add(dots(0));
        slide.play();
        return slide;
    }

    private Node campaignSlide(int index) {
        Campaign campaign = campaigns.isEmpty() ? null : campaigns.get(newYear ? index - 1 : index);
        String category = campaign == null ? "ALL" : campaign.getTargetCategory();
        CampaignBanner slide = new CampaignBanner("banner_" + photoOf(category) + ".jpg", "Electronics".equals(category),
                campaign == null ? I18n.t("hero.title") : campaign.getTitle());
        if (campaign == null) {
            slide.add(Ui.label(I18n.t("hero.text")));
        } else {
            slide.addDiscount(percent(campaign.getDiscountPercent()), I18n.t("campaign.discount"), I18n.t("campaign.until",
                    campaign.getEndAt().format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))));
        }
        slide.add(Ui.button(I18n.t("hero.browse"), "poster-button", () -> browse(category)));
        slide.add(dots(index));
        slide.play();
        return slide;
    }

    private static String percent(BigDecimal value) {
        return I18n.t("campaign.percent", value.stripTrailingZeros().toPlainString());
    }

    /** Returns the part of the photo names that belongs to a category. */
    private static String photoOf(String category) {
        switch (category) {
            case "Electronics": return "electronics";
            case "Clothing": return "clothing";
            case "Stationery and Office": return "office";
            default: return "home";
        }
    }

    /** Shows all products of a category. */
    private void browse(String category) {
        filters.clear();
        for (Toggle toggle : categories.getToggles()) {
            if (toggle.getUserData().equals(category)) ((ToggleButton) toggle).setSelected(true);
        }
        filter();
        SmoothScroll.to(scroll, filterBar);
    }
}
