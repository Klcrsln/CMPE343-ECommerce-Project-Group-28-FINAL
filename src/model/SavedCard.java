package model;

import java.math.BigDecimal;

/**
 * Saved credit card whose PAN is stored only as a cryptographic hash plus last-4 mask (no CVV stored).
 */
public class SavedCard {
    private final int cardId;
    private final int userId;
    private final String cardAlias;
    private final String cardholderName;
    private final String maskedNumber;
    private final String cardNumberHash;
    private final String expiryDate;
    private final BigDecimal cardLimit;
    private final BigDecimal availableLimit;

    /**
     * Constructs a SavedCard model.
     */
    public SavedCard(int cardId, int userId, String cardAlias, String cardholderName,
                     String maskedNumber, String cardNumberHash, String expiryDate,
                     BigDecimal cardLimit, BigDecimal availableLimit) {
        this.cardId = cardId;
        this.userId = userId;
        this.cardAlias = cardAlias;
        this.cardholderName = cardholderName;
        this.maskedNumber = maskedNumber;
        this.cardNumberHash = cardNumberHash;
        this.expiryDate = expiryDate;
        this.cardLimit = cardLimit;
        this.availableLimit = availableLimit;
    }

    public int getCardId() { return cardId; }
    public int getUserId() { return userId; }
    public String getCardAlias() { return cardAlias; }
    public String getCardholderName() { return cardholderName; }
    public String getMaskedNumber() { return maskedNumber; }
    public String getCardNumberHash() { return cardNumberHash; }
    public String getExpiryDate() { return expiryDate; }
    public BigDecimal getCardLimit() { return cardLimit; }
    public BigDecimal getAvailableLimit() { return availableLimit; }

    /** @return last 4 digits of the masked number safely */
    public String lastFour() {
        if (maskedNumber == null || maskedNumber.length() < 4) return "****";
        return maskedNumber.substring(maskedNumber.length() - 4);
    }

    @Override
    public String toString() {
        return cardAlias + " (" + maskedNumber + ")";
    }
}
