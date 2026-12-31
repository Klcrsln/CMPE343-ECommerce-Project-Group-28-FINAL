package model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Platform Administrator retaining all Customer capabilities plus Seller approvals, Carrier creation,
 * user moderation/banning, scheduled campaigns, and system-wide statistical charts.
 */
public class Admin extends Customer {

    /**
     * Creates an Admin account.
     */
    public Admin(int userId, String username, String passwordHash,
                 String name, String surname, String email,
                 BigDecimal walletBalance, int gamePoints,
                 boolean banned, LocalDateTime createdAt) {
        super(userId, username, passwordHash, name, surname, email,
              Role.ADMIN, SellerStatus.NONE, walletBalance, gamePoints, banned, createdAt);
    }

    @Override
    public boolean canAdminister() {
        return true;
    }
}
