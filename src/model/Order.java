package model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Represents a customer order tracked across the 4-step delivery lifecycle and backed by a CLOB invoice.
 */
public class Order {
    private int orderId;
    private int userId;
    private String buyerName;
    private Integer carrierId;
    private String carrierName;
    private Integer userCouponId;
    private Integer campaignId;
    private Integer cardId;
    private BigDecimal subtotalAmount;
    private BigDecimal vatAmount;
    private BigDecimal shippingFee;
    private BigDecimal couponDiscount = BigDecimal.ZERO;
    private BigDecimal campaignDiscount = BigDecimal.ZERO;
    private BigDecimal loyaltyDiscount = BigDecimal.ZERO;
    private BigDecimal totalAmount;
    private String paymentMethod;
    private OrderStatus status = OrderStatus.PENDING;
    private String deliveryAddress;
    private String deliveryNote;
    private String invoiceNumber;
    private String invoiceClob;
    private LocalDateTime createdAt;
    private LocalDateTime cancelledAt;
    private List<OrderItem> items = new ArrayList<>();

    /** Creates an empty order. */
    public Order() {}

    public int getOrderId() { return orderId; }
    public void setOrderId(int orderId) { this.orderId = orderId; }

    public int getUserId() { return userId; }
    public void setUserId(int userId) { this.userId = userId; }

    public String getBuyerName() { return buyerName; }
    public void setBuyerName(String buyerName) { this.buyerName = buyerName; }

    public Integer getCarrierId() { return carrierId; }
    public void setCarrierId(Integer carrierId) { this.carrierId = carrierId; }

    public String getCarrierName() { return carrierName; }
    public void setCarrierName(String carrierName) { this.carrierName = carrierName; }

    public Integer getUserCouponId() { return userCouponId; }
    public void setUserCouponId(Integer userCouponId) { this.userCouponId = userCouponId; }

    public Integer getCampaignId() { return campaignId; }
    public void setCampaignId(Integer campaignId) { this.campaignId = campaignId; }

    /** @return saved card that paid the order, or null for the wallet and for cards that were not saved */
    public Integer getCardId() { return cardId; }
    public void setCardId(Integer cardId) { this.cardId = cardId; }

    public BigDecimal getSubtotalAmount() { return subtotalAmount; }
    public void setSubtotalAmount(BigDecimal subtotalAmount) { this.subtotalAmount = subtotalAmount; }

    public BigDecimal getVatAmount() { return vatAmount; }
    public void setVatAmount(BigDecimal vatAmount) { this.vatAmount = vatAmount; }

    public BigDecimal getShippingFee() { return shippingFee; }
    public void setShippingFee(BigDecimal shippingFee) { this.shippingFee = shippingFee; }

    public BigDecimal getCouponDiscount() { return couponDiscount; }
    public void setCouponDiscount(BigDecimal couponDiscount) { this.couponDiscount = couponDiscount; }

    public BigDecimal getCampaignDiscount() { return campaignDiscount; }
    public void setCampaignDiscount(BigDecimal campaignDiscount) { this.campaignDiscount = campaignDiscount; }

    public BigDecimal getLoyaltyDiscount() { return loyaltyDiscount; }
    public void setLoyaltyDiscount(BigDecimal loyaltyDiscount) { this.loyaltyDiscount = loyaltyDiscount; }

    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }

    public String getPaymentMethod() { return paymentMethod; }
    public void setPaymentMethod(String paymentMethod) { this.paymentMethod = paymentMethod; }

    public OrderStatus getStatus() { return status; }
    public void setStatus(OrderStatus status) { this.status = status; }

    public String getDeliveryAddress() { return deliveryAddress; }
    public void setDeliveryAddress(String deliveryAddress) { this.deliveryAddress = deliveryAddress; }

    /** @return carrier delivery note (e.g. recipient not home) or seller rejection reason, or null */
    public String getDeliveryNote() { return deliveryNote; }
    public void setDeliveryNote(String deliveryNote) { this.deliveryNote = deliveryNote; }

    public String getInvoiceNumber() { return invoiceNumber; }
    public void setInvoiceNumber(String invoiceNumber) { this.invoiceNumber = invoiceNumber; }

    public String getInvoiceClob() { return invoiceClob; }
    public void setInvoiceClob(String invoiceClob) { this.invoiceClob = invoiceClob; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    /** @return time the customer cancelled the order, or null */
    public LocalDateTime getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(LocalDateTime cancelledAt) { this.cancelledAt = cancelledAt; }

    /** @return true while the order has not shipped yet and is neither cancelled nor rejected */
    public boolean isChangeable() {
        return carrierId == null && cancelledAt == null
                && (status == OrderStatus.PENDING || status == OrderStatus.PREPARING);
    }

    /** @return true while the buyer can update the delivery address (unshipped or marked undelivered) */
    public boolean canEditAddress() {
        return isChangeable() || (cancelledAt == null && status == OrderStatus.UNDELIVERED);
    }

    /** @return what the customer paid for items of this order after all discounts; their seller receives the same amount */
    public BigDecimal getPaidShare(BigDecimal lineTotals) {
        return lineTotals.multiply(totalAmount.subtract(shippingFee)).divide(subtotalAmount.add(vatAmount), 2, RoundingMode.HALF_UP);
    }

    public List<OrderItem> getItems() { return items; }
    public void setItems(List<OrderItem> items) { this.items = items; }
}
