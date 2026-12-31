package model;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Loyalty levels: the more a customer has spent in total, the larger the automatic cart discount.
 */
public enum LoyaltyTier {
    BRONZE("Bronze", 0, 0),
    SILVER("Silver", 1000, 3),
    GOLD("Gold", 4000, 5),
    PREMIUM("Premium", 10000, 8);

    private final String title;
    private final BigDecimal threshold;
    private final int percent;

    LoyaltyTier(String title, int threshold, int percent) {
        this.title = title;
        this.threshold = BigDecimal.valueOf(threshold);
        this.percent = percent;
    }

    /** @return name shown to the customer, the same in both languages */
    public String getTitle() { return title; }

    /** @return total spending in TL from which the level applies */
    public BigDecimal getThreshold() { return threshold; }

    /** @return cart discount in percent */
    public int getPercent() { return percent; }

    /** @return next higher level, or {@code null} for the highest one */
    public LoyaltyTier next() {
        return this == PREMIUM ? null : values()[ordinal() + 1];
    }

    /**
     * Finds the level of a customer.
     *
     * @param spent total spending in TL
     * @return highest level that has been reached
     */
    public static LoyaltyTier of(BigDecimal spent) {
        LoyaltyTier reached = BRONZE;
        for (LoyaltyTier tier : values()) {
            if (spent.compareTo(tier.threshold) >= 0) reached = tier;
        }
        return reached;
    }

    /**
     * Finds the level that gave the discount of an order. The customer may have risen since then.
     *
     * @param discount loyalty discount of the order
     * @param base     amount the discount was calculated from
     * @return level with this percentage, or {@code null} if none fits
     */
    public static LoyaltyTier ofDiscount(BigDecimal discount, BigDecimal base) {
        if (discount.signum() <= 0 || base.signum() <= 0) return null;
        int percent = discount.movePointRight(2).divide(base, 0, RoundingMode.HALF_UP).intValue();
        for (LoyaltyTier tier : values()) {
            if (tier.percent == percent) return tier;
        }
        return null;
    }
}
