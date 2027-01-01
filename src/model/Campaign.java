package model;

import util.I18n;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Scheduled promotional campaign configured by Admins that starts and ends automatically at set timestamps.
 */
public class Campaign {
    private final int campaignId;
    private final String title;
    private final String titleEn;
    private final String targetCategory;
    private final BigDecimal discountPercent;
    private final LocalDateTime startAt;
    private final LocalDateTime endAt;
    private final boolean active;

    public Campaign(int campaignId, String title, String titleEn, String targetCategory,
                    BigDecimal discountPercent, LocalDateTime startAt,
                    LocalDateTime endAt, boolean active) {
        this.campaignId = campaignId;
        this.title = title;
        this.titleEn = titleEn;
        this.targetCategory = targetCategory;
        this.discountPercent = discountPercent;
        this.startAt = startAt;
        this.endAt = endAt;
        this.active = active;
    }

    public int getCampaignId() { return campaignId; }
    /** @return campaign name in the active language */
    public String getTitle() { return I18n.isTurkish() ? title : titleEn; }
    /** @return Turkish campaign name */
    public String getTitleTr() { return title; }
    /** @return English campaign name */
    public String getTitleEn() { return titleEn; }
    public String getTargetCategory() { return targetCategory; }
    public BigDecimal getDiscountPercent() { return discountPercent; }
    public LocalDateTime getStartAt() { return startAt; }
    public LocalDateTime getEndAt() { return endAt; }
    public boolean isActive() { return active; }

    /**
     * Checks if the campaign is enabled and the current clock falls within {@code [startAt, endAt]}.
     *
     * @return true if currently running
     */
    public boolean isCurrentlyRunning() {
        if (!active || startAt == null || endAt == null) return false;
        LocalDateTime now = LocalDateTime.now();
        return !now.isBefore(startAt) && !now.isAfter(endAt);
    }

    /**
     * Finds the best campaign for a category.
     *
     * @param running      running campaigns, largest discount first
     * @param mainCategory category of a product
     * @return campaign, or null if none covers the category
     */
    public static Campaign bestFor(List<Campaign> running, String mainCategory) {
        for (Campaign campaign : running) {
            if ("ALL".equals(campaign.targetCategory) || campaign.targetCategory.equals(mainCategory)) return campaign;
        }
        return null;
    }
}
