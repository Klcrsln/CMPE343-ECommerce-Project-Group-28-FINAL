package model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * In-app wallet ledger entry (TOPUP, BONUS, PAYMENT, or REFUND).
 */
public class WalletTransaction {
    private final int txId;
    private final int userId;
    private final String txType;
    private final BigDecimal amount;
    private final String description;
    private final LocalDateTime createdAt;

    public WalletTransaction(int txId, int userId, String txType, BigDecimal amount,
                             String description, LocalDateTime createdAt) {
        this.txId = txId;
        this.userId = userId;
        this.txType = txType;
        this.amount = amount;
        this.description = description;
        this.createdAt = createdAt;
    }

    public int getTxId() { return txId; }
    public int getUserId() { return userId; }
    public String getTxType() { return txType; }
    public BigDecimal getAmount() { return amount; }
    public String getDescription() { return description; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
