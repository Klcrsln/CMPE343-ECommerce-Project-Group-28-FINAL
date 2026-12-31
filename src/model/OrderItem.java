package model;

import util.I18n;

import java.math.BigDecimal;

/**
 * Represents a single purchased product snapshot inside an {@link Order}.
 */
public class OrderItem {
    private int orderItemId;
    private int orderId;
    private int productId;
    private String productNameSnapshot;
    private String productNameEn;
    private String selectedSize;
    private int sellerId;
    private String sellerName;
    private int quantity;
    private BigDecimal unitPriceSnapshot;
    private BigDecimal vatRateSnapshot;
    private BigDecimal lineTotal;

    /** Creates an empty order item. */
    public OrderItem() {}

    /** @return order item ID */
    public int getOrderItemId() { return orderItemId; }
    /** @param orderItemId order item ID */
    public void setOrderItemId(int orderItemId) { this.orderItemId = orderItemId; }

    /** @return parent order ID */
    public int getOrderId() { return orderId; }
    /** @param orderId parent order ID */
    public void setOrderId(int orderId) { this.orderId = orderId; }

    /** @return purchased product ID */
    public int getProductId() { return productId; }
    /** @param productId purchased product ID */
    public void setProductId(int productId) { this.productId = productId; }

    /** @return product name at time of purchase */
    public String getProductNameSnapshot() { return productNameSnapshot; }
    /** @param productNameSnapshot product name at time of purchase */
    public void setProductNameSnapshot(String productNameSnapshot) { this.productNameSnapshot = productNameSnapshot; }

    /** @param productNameEn English product name, empty if there is none or the product was renamed since */
    public void setProductNameEn(String productNameEn) { this.productNameEn = productNameEn; }

    /** @return selected clothing size, or null for non-clothing items */
    public String getSelectedSize() { return selectedSize; }
    /** @param selectedSize selected clothing size */
    public void setSelectedSize(String selectedSize) { this.selectedSize = selectedSize; }

    /** @return user ID of the seller */
    public int getSellerId() { return sellerId; }
    /** @param sellerId user ID of the seller */
    public void setSellerId(int sellerId) { this.sellerId = sellerId; }

    /** @return name for the invoice: always the name at the time of purchase, with the chosen size */
    public String getInvoiceName() { return withSize(productNameSnapshot); }

    /** @return product name in the active language; appends clothing size when present */
    public String getDisplayName() {
        return withSize(I18n.pick(productNameSnapshot, productNameEn));
    }

    private String withSize(String name) {
        return selectedSize != null && !selectedSize.isBlank() ? name + " (" + selectedSize + ")" : name;
    }

    /** @return full name of the seller */
    public String getSellerName() { return sellerName; }
    /** @param sellerName full name of the seller */
    public void setSellerName(String sellerName) { this.sellerName = sellerName; }

    /** @return quantity purchased */
    public int getQuantity() { return quantity; }
    /** @param quantity quantity purchased */
    public void setQuantity(int quantity) { this.quantity = quantity; }

    /** @return unit price at time of purchase */
    public BigDecimal getUnitPriceSnapshot() { return unitPriceSnapshot; }
    /** @param unitPriceSnapshot unit price at time of purchase */
    public void setUnitPriceSnapshot(BigDecimal unitPriceSnapshot) { this.unitPriceSnapshot = unitPriceSnapshot; }

    /** @return VAT percentage at time of purchase */
    public BigDecimal getVatRateSnapshot() { return vatRateSnapshot; }
    /** @param vatRateSnapshot VAT percentage at time of purchase */
    public void setVatRateSnapshot(BigDecimal vatRateSnapshot) { this.vatRateSnapshot = vatRateSnapshot; }

    /** @return total line price including VAT */
    public BigDecimal getLineTotal() { return lineTotal; }
    /** @param lineTotal total line price including VAT */
    public void setLineTotal(BigDecimal lineTotal) { this.lineTotal = lineTotal; }
}
