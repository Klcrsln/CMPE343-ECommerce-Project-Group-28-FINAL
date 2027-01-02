package service;

import dao.CampaignDAO;
import dao.ProductDAO;
import dao.UserDAO;
import model.Campaign;
import model.Product;
import model.Rating;
import util.FuzzySearch;

import util.I18n;
import javax.imageio.ImageIO;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Product catalogue service supporting live fuzzy search, dynamic 2x low-stock pricing,
 * personalized recommendations, seller inventory management, and sortable product reviews.
 */
public class ProductService {

    private static final BigDecimal MAX_PRICE = new BigDecimal("1000000.00");
    private static final int MAX_STOCK = 1_000_000;
    /** Number of products with the "best seller" sticker. */
    private static final int BEST_SELLERS = 3;
    private final ProductDAO dao = new ProductDAO();
    private final CampaignDAO campaignDAO = new CampaignDAO();
    private final UserDAO userDAO = new UserDAO();

    public Map<Integer, String> subcategories(String mainCategory) throws SQLException {
        return dao.listSubcategoriesByMain(mainCategory);
    }

    /**
     * Filters and sorts products in memory using live fuzzy matching so results update as the user types
     * while tolerating typos.
     *
     * @param query live search text
     * @param mainCategory {@code ALL} or one of the main categories
     * @param sortMode {@code RECOMMENDED}, {@code PRICE_ASC}, {@code PRICE_DESC}, {@code RATING_DESC}, {@code NAME_ASC}
     * @return filtered and sorted products
     */
    public List<Product> liveSearchAndSort(String query, String mainCategory, String sortMode) throws SQLException {
        List<Product> all = withOffers(dao.listProducts(mainCategory, null, false));
        String q = query == null ? "" : query.trim();

        List<ScoredProduct> matched = new ArrayList<>();
        for (Product p : all) {
            int score = score(q, p);
            if (score > 0) {
                matched.add(new ScoredProduct(p, score));
            }
        }

        Comparator<ScoredProduct> cmp;
        if ("PRICE_ASC".equals(sortMode)) {
            cmp = Comparator.comparing(sp -> sp.product.getSalePrice());
        } else if ("PRICE_DESC".equals(sortMode)) {
            cmp = Comparator.comparing((ScoredProduct sp) -> sp.product.getSalePrice()).reversed();
        } else if ("RATING_DESC".equals(sortMode)) {
            cmp = Comparator.comparing((ScoredProduct sp) -> sp.product.getRatingAvg()).reversed();
        } else if ("NAME_ASC".equals(sortMode)) {
            cmp = Comparator.comparing(sp -> sp.product.getName(), String.CASE_INSENSITIVE_ORDER);
        } else {
            cmp = Comparator.comparingInt((ScoredProduct sp) -> sp.score).reversed()
                    .thenComparing(Comparator.comparing((ScoredProduct sp) -> sp.product.getRatingAvg()).reversed());
        }
        matched.sort(cmp);

        List<Product> result = new ArrayList<>(matched.size());
        for (ScoredProduct sp : matched) {
            result.add(sp.product);
        }
        return result;
    }

    /** Scores a product in the active language; a match in the name counts more than one in the category or description. */
    private static int score(String query, Product p) {
        int score = FuzzySearch.score(query, p.getName() + " " + p.getCategoryName() + " " + p.getMainCategory() + " " + p.getDescription());
        if (score > 0) return FuzzySearch.score(query, p.getName()) > 0 ? score + 10 : score;
        // The name in the other language is found too, but only without typos, so that it adds no unrelated products.
        String q = FuzzySearch.fold(query);
        return q.length() >= 3 && FuzzySearch.fold(p.getNameTr() + " " + p.getNameEn()).contains(q) ? 50 : 0;
    }

    public List<Product> recommend(int userId, int limit) throws SQLException {
        return withOffers(dao.recommendForUser(userId, limit));
    }

    public List<Product> listAllForAdmin() throws SQLException {
        return dao.listProducts("ALL", null, true);
    }

    public List<Product> listSellerProducts(int sellerId) throws SQLException {
        return dao.listProducts("ALL", sellerId, true);
    }

    public Product findById(int productId) throws SQLException {
        Product product = dao.findById(productId);
        if (product != null) withOffers(List.of(product));
        return product;
    }

    /** @return stock of every size; a product without sizes has one entry with an empty size */
    public Map<String, Integer> listStock(int productId) throws SQLException {
        return dao.listStock(productId);
    }

    /** @return photo of a model wearing the product, or {@code null} if it has none */
    public byte[] findModelPhoto(int productId) throws SQLException {
        return dao.findModelPhoto(productId);
    }

    /** Tells every product the best running campaign for its category and whether it is a best seller. */
    private List<Product> withOffers(List<Product> products) throws SQLException {
        List<Campaign> running = campaignDAO.listCurrentlyRunning();
        Set<Integer> bestSellers = dao.listBestSellers(BEST_SELLERS);
        for (Product product : products) {
            product.setBestSeller(bestSellers.contains(product.getProductId()));
            Campaign campaign = Campaign.bestFor(running, product.getMainCategory());
            if (campaign != null) product.setCampaignPercent(campaign.getDiscountPercent());
        }
        return products;
    }

    public int addProduct(int sellerId, int categoryId, String mainCategory, String name, String nameEn,
                          String description, String descriptionEn, double price, int stockThreshold, String condition, double vat,
                          Map<String, Integer> stock, byte[] imageBytes) throws SQLException {
        validate(name, nameEn, price, stockThreshold, condition, vat, stock, imageBytes);
        requireSizes(mainCategory, stock);
        requireShort(description, descriptionEn);
        userDAO.requireSeller(sellerId);
        return dao.insert(sellerId, categoryId, mainCategory, name.trim(), nameEn.trim(),
                description == null ? "" : description.trim(), descriptionEn.trim(),
                money(price), stockThreshold, condition.toUpperCase(), money(vat), stock, imageBytes);
    }

    /**
     * Updates a seller's own product. Customers may buy it while the form is open, so the stock is not overwritten:
     * only the difference between the two stock values is added to the current stock.
     *
     * @param stock         stock of every size typed by the seller
     * @param previousStock stock the form has shown
     * @param version       version the form has shown
     * @return {@code false} if the product was edited in another window, or so many were sold meanwhile that
     *         the stock would become negative
     */
    public boolean updateProduct(int sellerId, int productId, int categoryId, String mainCategory,
                                 String name, String nameEn, String description, String descriptionEn,
                                 double price, int stockThreshold,
                                 String condition, double vat, Map<String, Integer> stock, Map<String, Integer> previousStock, int version, byte[] imageBytes) throws SQLException {
        validate(name, nameEn, price, stockThreshold, condition, vat, stock, imageBytes);
        requireSizes(mainCategory, stock);
        requireSizes(mainCategory, previousStock);
        Map<String, Integer> change = new LinkedHashMap<>();
        stock.forEach((size, count) -> change.put(size, count - previousStock.get(size)));
        requireShort(description, descriptionEn);
        userDAO.requireSeller(sellerId);
        return dao.update(sellerId, productId, categoryId, mainCategory, name.trim(), nameEn.trim(),
                description == null ? "" : description.trim(), descriptionEn.trim(),
                money(price), stockThreshold, condition.toUpperCase(), money(vat), change, version, imageBytes);
    }

    public boolean setProductActive(int sellerId, int productId, boolean active) throws SQLException {
        userDAO.requireSeller(sellerId);
        return dao.setActive(sellerId, productId, active);
    }

    public List<Rating> listReviews(int productId, String sortMode) throws SQLException {
        return dao.listReviews(productId, sortMode);
    }

    public List<Rating> listSellerReviews(int sellerId, String sortMode) throws SQLException {
        return dao.listSellerReviews(sellerId, sortMode);
    }

    public double sellerRating(int sellerId) throws SQLException {
        return dao.sellerRating(sellerId);
    }

    public int countSold(int sellerId) throws SQLException {
        return dao.countSold(sellerId);
    }

    public boolean hasPurchased(int userId, int productId) throws SQLException {
        return dao.hasPurchased(userId, productId);
    }

    public boolean submitReview(int userId, int productId, int score, String comment) throws SQLException {
        userDAO.requireActive(userId);
        if (score < 1 || score > 5) {
            throw new IllegalArgumentException(I18n.t("err.score"));
        }
        if (comment != null && comment.length() > 600) {
            throw new IllegalArgumentException(I18n.t("err.comment"));
        }
        return dao.saveRating(userId, productId, score, comment == null ? "" : comment.trim());
    }

    public boolean deleteReview(int userId, int productId) throws SQLException {
        userDAO.requireActive(userId);
        return dao.deleteRating(userId, productId);
    }

    private BigDecimal money(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP);
    }

    private void requireShort(String description, String descriptionEn) {
        if ((description != null && description.trim().length() > 600) || descriptionEn.trim().length() > 600) {
            throw new IllegalArgumentException(I18n.t("err.product.description"));
        }
    }

    /** Clothing has a stock for every size, other products have one stock; a product cannot change between the two. */
    private void requireSizes(String mainCategory, Map<String, Integer> stock) {
        Set<String> sizes = Product.hasSizes(mainCategory) ? Set.copyOf(Product.SIZES) : Set.of("");
        if (!stock.keySet().equals(sizes)) throw new IllegalArgumentException(I18n.t("err.product.sizes"));
    }

    private void validate(String name, String nameEn, double price, int threshold, String condition, double vat, Map<String, Integer> stock, byte[] image) {
        if (name == null || name.trim().isEmpty() || name.trim().length() > 150 || nameEn.trim().length() > 150) {
            throw new IllegalArgumentException(I18n.t("err.product.name"));
        }
        if (Double.isNaN(price) || Double.isInfinite(price) || price < 0.01 || money(price).compareTo(MAX_PRICE) > 0) {
            throw new IllegalArgumentException(I18n.t("err.product.price"));
        }
        if (threshold < 0) {
            throw new IllegalArgumentException(I18n.t("err.product.threshold"));
        }
        if (!"NEW".equalsIgnoreCase(condition) && !"SECONDHAND".equalsIgnoreCase(condition)) {
            throw new IllegalArgumentException(I18n.t("err.product.condition"));
        }
        if (Double.isNaN(vat) || Double.isInfinite(vat) || vat < 0 || vat > 100) {
            throw new IllegalArgumentException(I18n.t("err.product.vat"));
        }
        if (stock.values().stream().anyMatch(count -> count < 0 || count > MAX_STOCK)) {
            throw new IllegalArgumentException(I18n.t("err.product.stock"));
        }
        if (image != null && image.length > 0 && !isPicture(image)) {
            throw new IllegalArgumentException(I18n.t("err.image.type"));
        }
    }

    /** Checks the content, because a file name ending in .png proves nothing. */
    private static boolean isPicture(byte[] bytes) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            return ImageIO.getImageReaders(in).hasNext();
        } catch (IOException e) {
            return false;
        }
    }

    private static class ScoredProduct {
        final Product product;
        final int score;
        ScoredProduct(Product product, int score) {
            this.product = product;
            this.score = score;
        }
    }
}
