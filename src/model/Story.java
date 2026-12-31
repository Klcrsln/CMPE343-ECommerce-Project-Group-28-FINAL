package model;

import java.time.LocalDateTime;

/**
 * Photo that a seller shares for one day. The picture itself is read from the database when the story is opened.
 */
public class Story {

    private final int storyId;
    private final int sellerId;
    private final String sellerName;
    private final String caption;
    private final Integer productId;
    private final LocalDateTime createdAt;
    private final boolean seen;
    private boolean highlight;

    /**
     * @param productId product that the story shows, or null
     * @param seen      true if the current user has already opened the story
     * @param highlight true if the story stays on the profile of the seller
     */
    public Story(int storyId, int sellerId, String sellerName, String caption, Integer productId,
                 LocalDateTime createdAt, boolean seen, boolean highlight) {
        this.storyId = storyId;
        this.sellerId = sellerId;
        this.sellerName = sellerName;
        this.caption = caption;
        this.productId = productId;
        this.createdAt = createdAt;
        this.seen = seen;
        this.highlight = highlight;
    }

    public int getStoryId() { return storyId; }

    public int getSellerId() { return sellerId; }

    public String getSellerName() { return sellerName; }

    public String getCaption() { return caption; }

    public Integer getProductId() { return productId; }

    public LocalDateTime getCreatedAt() { return createdAt; }

    public boolean isSeen() { return seen; }

    public boolean isHighlight() { return highlight; }

    public void setHighlight(boolean highlight) { this.highlight = highlight; }
}
