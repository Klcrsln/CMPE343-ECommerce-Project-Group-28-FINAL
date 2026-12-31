package model;

import java.time.LocalDateTime;

/**
 * Direct chat message between a Customer and a Seller stored persistently in MySQL.
 */
public class Message {
    private final int messageId;
    private final int senderId;
    private final String senderName;
    private final int receiverId;
    private final String receiverName;
    private final Integer productId;
    private final String productName;
    private final String content;
    private final boolean read;
    private final LocalDateTime createdAt;

    public Message(int messageId, int senderId, String senderName,
                   int receiverId, String receiverName, Integer productId,
                   String productName, String content, boolean read, LocalDateTime createdAt) {
        this.messageId = messageId;
        this.senderId = senderId;
        this.senderName = senderName;
        this.receiverId = receiverId;
        this.receiverName = receiverName;
        this.productId = productId;
        this.productName = productName;
        this.content = content;
        this.read = read;
        this.createdAt = createdAt;
    }

    public int getMessageId() { return messageId; }
    public int getSenderId() { return senderId; }
    public String getSenderName() { return senderName; }
    public int getReceiverId() { return receiverId; }
    public String getReceiverName() { return receiverName; }
    public Integer getProductId() { return productId; }
    public String getProductName() { return productName; }
    public String getContent() { return content; }
    public boolean isRead() { return read; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
