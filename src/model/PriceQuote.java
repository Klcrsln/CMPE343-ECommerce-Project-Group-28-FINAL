package model;

import java.math.BigDecimal;

/**
 * Immutable cart pricing breakdown including VAT, active scheduled campaign discount,
 * loyalty tier automatic discount, coupon discount, and shipping fee.
 */
public class PriceQuote {

    private final BigDecimal subtotal;
    private final BigDecimal vat;
    private final BigDecimal campaignDiscount;
    private final String campaignTitle;
    private final BigDecimal loyaltyDiscount;
    private final String loyaltyTier;
    private final BigDecimal couponDiscount;
    private final BigDecimal shippingFee;
    private final BigDecimal total;

    /**
     * Constructs a full price quote.
     */
    public PriceQuote(BigDecimal subtotal, BigDecimal vat,
                      BigDecimal campaignDiscount, String campaignTitle,
                      BigDecimal loyaltyDiscount, String loyaltyTier,
                      BigDecimal couponDiscount, BigDecimal shippingFee, BigDecimal total) {
        this.subtotal = subtotal;
        this.vat = vat;
        this.campaignDiscount = campaignDiscount;
        this.campaignTitle = campaignTitle;
        this.loyaltyDiscount = loyaltyDiscount;
        this.loyaltyTier = loyaltyTier;
        this.couponDiscount = couponDiscount;
        this.shippingFee = shippingFee;
        this.total = total;
    }

    public BigDecimal getSubtotal() { return subtotal; }
    public BigDecimal getVat() { return vat; }
    public BigDecimal getCampaignDiscount() { return campaignDiscount; }
    public String getCampaignTitle() { return campaignTitle; }
    public BigDecimal getLoyaltyDiscount() { return loyaltyDiscount; }
    public String getLoyaltyTier() { return loyaltyTier; }
    public BigDecimal getCouponDiscount() { return couponDiscount; }
    public BigDecimal getShippingFee() { return shippingFee; }
    public BigDecimal getTotal() { return total; }
}
