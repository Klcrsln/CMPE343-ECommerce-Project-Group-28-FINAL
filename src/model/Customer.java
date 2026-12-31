package model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Authenticated Customer with shopping, wallet, card, messaging, review, Game Center, and personal chart privileges.
 */
public class Customer extends User {

    /**
     * Creates a Customer account.
     */
    public Customer(int userId, String username, String passwordHash,
                    String name, String surname, String email,
                    SellerStatus sellerStatus, BigDecimal walletBalance,
                    int gamePoints, boolean banned, LocalDateTime createdAt) {
        this(userId, username, passwordHash, name, surname, email,
             Role.CUSTOMER, sellerStatus, walletBalance, gamePoints, banned, createdAt);
    }

    /**
     * Protected constructor for subclasses (Seller and Admin) that inherit all Customer capabilities.
     */
    protected Customer(int userId, String username, String passwordHash,
                       String name, String surname, String email,
                       Role role, SellerStatus sellerStatus, BigDecimal walletBalance,
                       int gamePoints, boolean banned, LocalDateTime createdAt) {
        super(userId, username, passwordHash, name, surname, email,
              role, sellerStatus, walletBalance, gamePoints, banned, createdAt);
    }

    @Override
    public boolean canShop() {
        return true;
    }
}
