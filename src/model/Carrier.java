package model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Delivery Carrier who claims orders from the shared pool and advances delivery statuses through Delivered.
 */
public class Carrier extends User {

    /**
     * Creates a Carrier account.
     */
    public Carrier(int userId, String username, String passwordHash,
                   String name, String surname, String email,
                   BigDecimal walletBalance, int gamePoints,
                   boolean banned, LocalDateTime createdAt) {
        super(userId, username, passwordHash, name, surname, email,
              Role.CARRIER, SellerStatus.NONE, walletBalance, gamePoints, banned, createdAt);
    }

    @Override
    public boolean canShop() {
        return false;
    }

    @Override
    public boolean canDeliver() {
        return true;
    }

    @Override
    public String getHomePage() {
        return "Deliveries";
    }
}
