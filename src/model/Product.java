package model;

import util.I18n;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Product entity supporting BLOB image data, stock thresholds, and automatic 2x dynamic pricing on low stock.
 */
public class Product {

    /** A campaign that saves at least this amount is a super deal. */
    private static final BigDecimal SUPER_DEAL = new BigDecimal("300");
    /** A well rated product needs at least this saving to be called good value. */
    private static final BigDecimal GOOD_SAVING = new BigDecimal("80");
    /** Average rating and number of ratings a good value product needs. */
    private static final BigDecimal GOOD_RATING = new BigDecimal("4.5");
    private static final int ENOUGH_RATINGS = 2;

    /** Sizes of every clothing product, from small to large. */
    public static final List<String> SIZES = List.of("S", "M", "L", "XL");

    private final int productId;
    private final int sellerId;
    private final String sellerName;
    private final int categoryId;
    private final String mainCategory;
    private final String categoryName;
    private final String name;
    private final String nameEn;
    private final String description;
    private final String descriptionEn;
    private final BigDecimal price;
    private final int stockThreshold;
    private final String condition;
    private final BigDecimal ratingAvg;
    private final int ratingCount;
    private final BigDecimal vatRate;
    private final int stock;
    private final byte[] imageBytes;
    private final boolean active;
    private final int version;
    private BigDecimal campaignPercent = BigDecimal.ZERO;
    private boolean bestSeller;

    /**
     * Constructs a Product instance.
     */
    public Product(int productId, int sellerId, String sellerName, int categoryId,
                   String mainCategory, String categoryName, String name, String nameEn,
                   String description, String descriptionEn,
                   BigDecimal price, int stockThreshold, String condition,
                   BigDecimal ratingAvg, int ratingCount, BigDecimal vatRate,
                   int stock, byte[] imageBytes, boolean active, int version) {
        this.productId = productId;
        this.sellerId = sellerId;
        this.sellerName = sellerName;
        this.categoryId = categoryId;
        this.mainCategory = mainCategory;
        this.categoryName = categoryName;
        this.name = name;
        this.nameEn = nameEn;
        this.description = description == null ? "" : description;
        this.descriptionEn = descriptionEn;
        this.price = price;
        this.stockThreshold = stockThreshold;
        this.condition = condition;
        this.ratingAvg = ratingAvg == null ? BigDecimal.ZERO : ratingAvg;
        this.ratingCount = ratingCount;
        this.vatRate = vatRate;
        this.stock = stock;
        this.imageBytes = imageBytes;
        this.active = active;
        this.version = version;
    }

    /** @return product ID */
    public int getProductId() { return productId; }
    /** @return owner seller's user ID */
    public int getSellerId() { return sellerId; }
    /** @return owner seller's full name */
    public String getSellerName() { return sellerName; }
    /** @return subcategory ID */
    public int getCategoryId() { return categoryId; }
    /** @return one of Electronics, Home and Furniture, Stationery and Office, or Clothing */
    public String getMainCategory() { return mainCategory; }
    /** @return subcategory name in the active language */
    public String getCategoryName() { return I18n.subcategory(categoryId, categoryName); }
    /** @return product title in the active language */
    public String getName() { return I18n.pick(name, nameEn); }
    /** @return product title as entered in Turkish */
    public String getNameTr() { return name; }
    /** @return English product title, empty if the seller gave none */
    public String getNameEn() { return nameEn; }
    /** @return product description in the active language */
    public String getDescription() { return I18n.pick(description, descriptionEn); }
    /** @return product description as entered in Turkish */
    public String getDescriptionTr() { return description; }
    /** @return English product description, empty if the seller gave none */
    public String getDescriptionEn() { return descriptionEn; }
    /** @return base unit price (before 2x low-stock multiplier) */
    public BigDecimal getBasePrice() { return price; }
    /** @return stock threshold triggering low-stock warning and 2x price */
    public int getStockThreshold() { return stockThreshold; }
    /** @return NEW or SECONDHAND */
    public String getCondition() { return condition; }
    /** @return average star rating (0-5) */
    public BigDecimal getRatingAvg() { return ratingAvg; }
    /** @return number of ratings */
    public int getRatingCount() { return ratingCount; }
    /** @return VAT percentage */
    public BigDecimal getVatRate() { return vatRate; }
    /** @return current stock units */
    /** @return true if products of this main category are sold in sizes */
    public static boolean hasSizes(String mainCategory) { return "Clothing".equals(mainCategory); }

    /** @return true if every size of this product has its own stock */
    public boolean hasSizes() { return hasSizes(mainCategory); }

    /** @return stock of all sizes together */
    public int getStock() { return stock; }
    /** @return PNG/JPEG image bytes stored as BLOB in MySQL */
    public byte[] getImageBytes() { return imageBytes; }
    /** @return true if listed for sale */
    public boolean isActive() { return active; }
    /** @return how often the seller has edited the product */
    public int getVersion() { return version; }

    /**
     * Returns true when stock is positive and at or below {@code stockThreshold}.
     *
     * @return true if low stock warning and 2x dynamic price apply
     */
    public boolean isLowStock() {
        return stock > 0 && stock <= stockThreshold;
    }

    /**
     * Returns the effective selling price: doubled (2x) when {@code stock <= stockThreshold}.
     *
     * @return effective unit price excluding VAT
     */
    public BigDecimal getEffectivePrice() {
        if (stock <= stockThreshold) {
            return price.multiply(new BigDecimal("2")).setScale(2, RoundingMode.HALF_UP);
        }
        return price.setScale(2, RoundingMode.HALF_UP);
    }

    /** Sets the discount of the running campaign for this product, 0 if there is none. */
    public void setCampaignPercent(BigDecimal campaignPercent) { this.campaignPercent = campaignPercent; }

    /** Marks one of the products that were sold most. */
    public void setBestSeller(boolean bestSeller) { this.bestSeller = bestSeller; }

    /** @return sticker of the product, or {@code null} if it has none */
    public ProductBadge getBadge() {
        if (stock <= 0) return null;
        if (bestSeller) return ProductBadge.BEST_SELLER;
        if (!isOnSale()) return null;
        BigDecimal saving = getEffectivePrice().subtract(getSalePrice());
        if (saving.compareTo(SUPER_DEAL) >= 0) return ProductBadge.SUPER_DEAL;
        boolean wellRated = ratingCount >= ENOUGH_RATINGS && ratingAvg.compareTo(GOOD_RATING) >= 0;
        return wellRated && saving.compareTo(GOOD_SAVING) >= 0 ? ProductBadge.GOOD_VALUE : null;
    }

    /** @return true if the campaign price is shown; a price that was raised for low stock is never shown as a bargain */
    public boolean isOnSale() {
        return campaignPercent.signum() > 0 && stock > stockThreshold;
    }

    /** @return price shown to customers, before VAT */
    public BigDecimal getSalePrice() {
        if (!isOnSale()) return getEffectivePrice();
        BigDecimal rest = new BigDecimal("100").subtract(campaignPercent);
        return getEffectivePrice().multiply(rest).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
    }
}
