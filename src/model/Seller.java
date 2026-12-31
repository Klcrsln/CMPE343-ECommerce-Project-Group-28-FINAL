package model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Approved Seller retaining all Customer capabilities plus product management, stock thresholds, and sales charts.
 */
public class Seller extends Customer {

    /**
     * Creates a Seller account.
     */
    public Seller(int userId, String username, String passwordHash,
                  String name, String surname, String email,
                  BigDecimal walletBalance, int gamePoints,
                  boolean banned, LocalDateTime createdAt) {
        super(userId, username, passwordHash, name, surname, email,
              Role.SELLER, SellerStatus.APPROVED, walletBalance, gamePoints, banned, createdAt);
    }

    @Override
    public boolean canSell() {
        return true;
    }
}
