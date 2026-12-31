package model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Abstract base class representing any actor in the platform (Guest, Customer, Seller, Carrier, or Admin).
 * Demonstrates abstraction, encapsulation, inheritance, and polymorphism across role capabilities.
 */
public abstract class User {

    private final int userId;
    private String username;
    private String passwordHash;
    private String name;
    private String surname;
    private String email;
    private final Role role;
    private SellerStatus sellerStatus;
    private BigDecimal walletBalance;
    private int gamePoints;
    private boolean banned;
    private final LocalDateTime createdAt;

    /**
     * Constructs a user entity.
     *
     * @param userId unique user ID (0 for Guest)
     * @param username account username
     * @param passwordHash BCrypt password hash
     * @param name first name
     * @param surname surname
     * @param email email address
     * @param role assigned user role
     * @param sellerStatus seller application status
     * @param walletBalance in-app wallet balance
     * @param gamePoints Game Center points balance
     * @param banned true if banned by an administrator
     * @param createdAt account creation timestamp
     */
    protected User(int userId, String username, String passwordHash,
                   String name, String surname, String email,
                   Role role, SellerStatus sellerStatus,
                   BigDecimal walletBalance, int gamePoints,
                   boolean banned, LocalDateTime createdAt) {
        this.userId = userId;
        this.username = username;
        this.passwordHash = passwordHash;
        this.name = name;
        this.surname = surname;
        this.email = email;
        this.role = role;
        this.sellerStatus = sellerStatus == null ? SellerStatus.NONE : sellerStatus;
        this.walletBalance = walletBalance == null ? BigDecimal.ZERO : walletBalance;
        this.gamePoints = gamePoints;
        this.banned = banned;
        this.createdAt = createdAt == null ? LocalDateTime.now() : createdAt;
    }

    /** @return unique user ID */
    public int getUserId() { return userId; }

    /** @return username */
    public String getUsername() { return username; }
    /** @param username new username */
    public void setUsername(String username) { this.username = username; }

    /** @return BCrypt password hash */
    public String getPasswordHash() { return passwordHash; }
    /** @param passwordHash new BCrypt password hash */
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

    /** @return first name */
    public String getName() { return name; }
    /** @param name first name */
    public void setName(String name) { this.name = name; }

    /** @return surname */
    public String getSurname() { return surname; }
    /** @param surname surname */
    public void setSurname(String surname) { this.surname = surname; }

    /** @return email address */
    public String getEmail() { return email; }
    /** @param email email address */
    public void setEmail(String email) { this.email = email; }

    /** @return user role */
    public Role getRole() { return role; }

    /** @return seller application status */
    public SellerStatus getSellerStatus() { return sellerStatus; }
    /** @param sellerStatus seller application status */
    public void setSellerStatus(SellerStatus sellerStatus) { this.sellerStatus = sellerStatus; }

    /** @return wallet balance in TL */
    public BigDecimal getWalletBalance() { return walletBalance; }
    /** @param walletBalance updated wallet balance */
    public void setWalletBalance(BigDecimal walletBalance) { this.walletBalance = walletBalance; }

    /** @return Game Center points */
    public int getGamePoints() { return gamePoints; }
    /** @param gamePoints updated Game Center points */
    public void setGamePoints(int gamePoints) { this.gamePoints = gamePoints; }

    /** @return true if the user is banned */
    public boolean isBanned() { return banned; }
    /** @param banned true if banned */
    public void setBanned(boolean banned) { this.banned = banned; }

    /** @return account creation timestamp */
    public LocalDateTime getCreatedAt() { return createdAt; }

    /** @return full display name */
    public String getFullName() { return (name + " " + surname).trim(); }

    /** @return true if this role can purchase items, manage wallet/cards, message sellers, and play games */
    public abstract boolean canShop();

    /** @return true if this role can manage seller inventory and reply to customer messages */
    public boolean canSell() { return false; }

    /** @return true if this role operates the Carrier delivery pool */
    public boolean canDeliver() { return false; }

    /** @return true if this role has system-wide administrative privileges */
    public boolean canAdminister() { return false; }

    /** @return first page opened after authentication */
    public String getHomePage() { return "Shop"; }
}
