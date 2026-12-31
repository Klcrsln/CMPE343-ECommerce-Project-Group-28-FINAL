package model;

import util.I18n;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Discount coupon definition supporting wheel rewards and Game Center point purchases.
 */
public class Coupon {
    private int couponId;
    private String code;
    private String discountType;
    private BigDecimal discountValue;
    private BigDecimal minOrderAmount;
    private int pointsCost;
    private int wheelWeight;
    private boolean active;
    private LocalDateTime createdAt;

    /** Creates an empty coupon. */
    public Coupon() {}

    public int getCouponId() { return couponId; }
    public void setCouponId(int couponId) { this.couponId = couponId; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getDiscountType() { return discountType; }
    public void setDiscountType(String discountType) { this.discountType = discountType; }

    public BigDecimal getDiscountValue() { return discountValue; }
    public void setDiscountValue(BigDecimal discountValue) { this.discountValue = discountValue; }

    public BigDecimal getMinOrderAmount() { return minOrderAmount; }
    public void setMinOrderAmount(BigDecimal minOrderAmount) { this.minOrderAmount = minOrderAmount; }

    public int getPointsCost() { return pointsCost; }
    public void setPointsCost(int pointsCost) { this.pointsCost = pointsCost; }

    public int getWheelWeight() { return wheelWeight; }
    public void setWheelWeight(int wheelWeight) { this.wheelWeight = wheelWeight; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public boolean isPercent() {
        return "PERCENT".equalsIgnoreCase(discountType);
    }

    public String getDiscountLabel() {
        if (discountValue == null) return "";
        String val = discountValue.stripTrailingZeros().toPlainString();
        return isPercent() ? I18n.t("percent", val) : val + " TL";
    }
}
