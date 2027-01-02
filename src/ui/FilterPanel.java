package ui;

import javafx.animation.PauseTransition;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import model.Product;
import util.I18n;

import java.math.BigDecimal;
import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Filters on the left side of a category: subcategory, price, features, condition and seller.
 */
public class FilterPanel extends VBox {

    private final Runnable onChange;
    private final PauseTransition typing = new PauseTransition(Duration.millis(300));
    private final Hyperlink clear = new Hyperlink(I18n.t("filter.clear"));

    private final VBox subcategories = new VBox(9);
    private final VBox sellers = new VBox(9);
    private final TextField minPrice = priceField("filter.min");
    private final TextField maxPrice = priceField("filter.max");
    private final CheckBox onSale = option(I18n.t("filter.sale"), null);
    private final CheckBox topRated = option(I18n.t("filter.rating"), null);
    private final CheckBox inStock = option(I18n.t("filter.stock"), null);
    private final CheckBox brandNew = option(I18n.t("product.new"), "NEW");
    private final CheckBox secondhand = option(I18n.t("product.secondhand"), "SECONDHAND");
    private final VBox conditions = new VBox(9, brandNew, secondhand);
    /** True while several filters change together, so that the products are listed only once. */
    private boolean quiet;
    private String category = "";

    /** @param onChange called when the user changes a filter */
    public FilterPanel(Runnable onChange) {
        this.onChange = onChange;
        getStyleClass().add("filter-panel");
        typing.setOnFinished(e -> onChange.run());
        clear.setOnAction(e -> {
            clear();
            onChange.run();
        });
        Ui.show(false, clear);
        getChildren().addAll(
                clear,
                group("filter.category", subcategories),
                group("filter.price", new HBox(8, minPrice, maxPrice)),
                group("filter.features", new VBox(9, onSale, topRated, inStock)),
                group("filter.condition", conditions),
                group("filter.seller", sellers));
    }

    /**
     * Shows the subcategories and sellers of the listed products and returns the products that pass the filters.
     *
     * @param category selected category
     * @param products products of the selected category and search
     * @return filtered products in the same order
     */
    public List<Product> apply(String category, List<Product> products) {
        // A search may find nothing for a selected option; it still stays until the category changes.
        boolean keep = category.equals(this.category);
        this.category = category;
        fill(subcategories, products, Product::getCategoryName, keep);
        fill(sellers, products, Product::getSellerName, keep);
        Ui.show(isActive(), clear);
        return products.stream().filter(this::matches).collect(Collectors.toList());
    }

    /** @return true if at least one filter is used */
    public boolean isActive() {
        return !selected(subcategories).isEmpty() || !selected(sellers).isEmpty() || !selected(conditions).isEmpty()
                || onSale.isSelected() || topRated.isSelected() || inStock.isSelected()
                || !minPrice.getText().isEmpty() || !maxPrice.getText().isEmpty();
    }

    /** Removes all filters without listing the products again. */
    public void clear() {
        quiet = true;
        for (VBox box : List.of(subcategories, sellers, conditions)) {
            box.getChildren().forEach(node -> ((CheckBox) node).setSelected(false));
        }
        for (CheckBox box : List.of(onSale, topRated, inStock)) box.setSelected(false);
        minPrice.clear();
        maxPrice.clear();
        typing.stop();
        quiet = false;
    }

    private boolean matches(Product product) {
        BigDecimal price = product.getSalePrice();
        return passes(subcategories, product.getCategoryName())
                && passes(sellers, product.getSellerName())
                && passes(conditions, product.getCondition())
                && (!onSale.isSelected() || product.isOnSale())
                && (!topRated.isSelected() || product.getRatingAvg().doubleValue() >= 4)
                && (!inStock.isSelected() || product.getStock() > 0)
                && (minPrice.getText().isEmpty() || price.compareTo(new BigDecimal(minPrice.getText())) >= 0)
                && (maxPrice.getText().isEmpty() || price.compareTo(new BigDecimal(maxPrice.getText())) <= 0);
    }

    /** A group without a selected option lets every product pass. */
    private static boolean passes(VBox group, String value) {
        List<Object> selected = selected(group);
        return selected.isEmpty() || selected.contains(value);
    }

    private static List<Object> selected(VBox group) {
        return group.getChildren().stream().filter(node -> ((CheckBox) node).isSelected())
                .map(Node::getUserData).collect(Collectors.toList());
    }

    /** Creates one option with its number of products for each different value; selected options stay selected. */
    private void fill(VBox group, List<Product> products, Function<Product, String> value, boolean keep) {
        Map<String, Long> counts = products.stream()
                .collect(Collectors.groupingBy(value,
                        () -> new TreeMap<>(Collator.getInstance(new Locale("tr"))), Collectors.counting()));
        List<Object> selected = selected(group);
        if (keep) selected.forEach(name -> counts.putIfAbsent((String) name, 0L));
        List<String> texts = new ArrayList<>();
        counts.forEach((name, count) -> texts.add(name + " (" + count + ")"));
        List<String> old = group.getChildren().stream().map(node -> ((CheckBox) node).getText()).collect(Collectors.toList());
        if (texts.equals(old)) return;

        group.getChildren().clear();
        counts.forEach((name, count) -> {
            CheckBox box = option(name + " (" + count + ")", name);
            quiet = true;
            box.setSelected(selected.contains(name));
            quiet = false;
            group.getChildren().add(box);
        });
    }

    private static VBox group(String titleKey, Node content) {
        VBox group = new VBox(10, Ui.label(I18n.t(titleKey), "strong"), content);
        group.getStyleClass().add("filter-group");
        return group;
    }

    private CheckBox option(String text, String value) {
        CheckBox box = new CheckBox(text);
        box.setUserData(value);
        box.setWrapText(true);
        box.selectedProperty().addListener((obs, old, now) -> {
            if (!quiet) onChange.run();
        });
        return box;
    }

    /** Price field that accepts only digits. */
    private TextField priceField(String promptKey) {
        TextField field = new TextField();
        field.setPromptText(I18n.t(promptKey));
        field.setTextFormatter(new TextFormatter<>(change ->
                change.getControlNewText().matches("\\d{0,7}") ? change : null));
        field.textProperty().addListener((obs, old, now) -> {
            if (!quiet) typing.playFromStart();
        });
        return field;
    }
}
