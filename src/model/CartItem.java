package model;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Represents a shopping cart line item aware of dynamic 2x low-stock pricing and BLOB thumbnails.
 */
public class CartItem {
    private int userId;
    private int productId;
    private int quantity;
    private String selectedSize;
    private String productName;
    private String mainCategory;
    private BigDecimal basePrice;
    private BigDecimal vatRate;
    private int availableStock;
    private int stockThreshold;
    private byte[] imageBytes;
    private boolean active = true;

    /** Creates an empty cart item. */
    public CartItem() {}

    /**
     * Creates a cart item with owner, product and quantity.
     */
    public CartItem(int userId, int productId, int quantity) {
        this.userId = userId;
        this.productId = productId;
        this.quantity = quantity;
    }

    public int getUserId() { return userId; }
    public void setUserId(int userId) { this.userId = userId; }

    public int getProductId() { return productId; }
    public void setProductId(int productId) { this.productId = productId; }

    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }

    public String getSelectedSize() { return selectedSize; }
    public void setSelectedSize(String selectedSize) { this.selectedSize = selectedSize; }

    public String getProductName() {
        return selectedSize != null && !selectedSize.isBlank()
                ? productName + " (" + selectedSize + ")" : productName;
    }
    public void setProductName(String productName) { this.productName = productName; }

    public String getMainCategory() { return mainCategory; }
    public void setMainCategory(String mainCategory) { this.mainCategory = mainCategory; }

    public BigDecimal getBasePrice() { return basePrice; }
    public void setBasePrice(BigDecimal basePrice) { this.basePrice = basePrice; }

    /**
     * Returns effective unit price (doubled 2x when available stock is at or below stock threshold).
     *
     * @return effective unit price excluding VAT
     */
    public BigDecimal getUnitPrice() {
        if (basePrice == null) return BigDecimal.ZERO;
        if (availableStock <= stockThreshold) {
            return basePrice.multiply(new BigDecimal("2")).setScale(2, RoundingMode.HALF_UP);
        }
        return basePrice.setScale(2, RoundingMode.HALF_UP);
    }

    public boolean isLowStock() {
        return availableStock > 0 && availableStock <= stockThreshold;
    }

    public BigDecimal getVatRate() { return vatRate; }
    public void setVatRate(BigDecimal vatRate) { this.vatRate = vatRate; }

    public int getAvailableStock() { return availableStock; }
    public void setAvailableStock(int availableStock) { this.availableStock = availableStock; }

    public int getStockThreshold() { return stockThreshold; }
    public void setStockThreshold(int stockThreshold) { this.stockThreshold = stockThreshold; }

    public byte[] getImageBytes() { return imageBytes; }
    public void setImageBytes(byte[] imageBytes) { this.imageBytes = imageBytes; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
