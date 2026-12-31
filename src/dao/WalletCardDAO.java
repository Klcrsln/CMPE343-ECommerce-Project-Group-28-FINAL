package dao;

import database.DatabaseConnection;
import database.Transaction;
import model.SavedCard;
import model.WalletTransaction;

import util.I18n;
import util.LuhnValidator;
import util.PasswordUtil;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Database operations for in-app Hepsipay Wallet balances, bonus top-ups, and hashed credit cards.
 */
public class WalletCardDAO {

    /** Top-ups of 1,000 TL or more automatically award a 10% extra bonus balance. */
    public static final BigDecimal BONUS_THRESHOLD = new BigDecimal("1000.00");
    public static final BigDecimal BONUS_RATE = new BigDecimal("0.10");
    /** Limit of every new card. It is never shown to the user, because only the bank knows the real limit. */
    public static final BigDecimal NEW_CARD_LIMIT = new BigDecimal("50000.00");
    /** Upper cap for a single wallet top-up so balances never overflow DECIMAL(12,2). */
    public static final BigDecimal MAX_TOPUP = new BigDecimal("100000.00");

    /**
     * Lists all saved credit cards belonging to a user.
     */
    public List<SavedCard> listCards(int userId) throws SQLException {
        List<SavedCard> list = new ArrayList<>();
        String sql = "SELECT * FROM saved_cards WHERE user_id = ? AND is_active = TRUE ORDER BY card_id DESC";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    list.add(mapCard(rs));
                }
            }
        }
        return list;
    }

    /**
     * Saves a new card. A card that was deleted before comes back with its old limit,
     * so deleting and adding it again never gives new money.
     *
     * @param digits card number without spaces; only its hash and masked form are stored
     * @return card ID
     * @throws IllegalArgumentException if the card is already in the wallet
     */
    public int saveNewCard(int userId, String alias, String holder, String digits, String expiry) throws SQLException {
        return Transaction.get(c -> {
            // Two windows of the same user save one after the other, so the second one finds the card of the first.
            new UserDAO().lockActive(c, userId);
            Integer known = findCardId(c, userId, digits);
            if (known == null) {
                return addCard(c, userId, alias, holder, LuhnValidator.mask(digits), PasswordUtil.hashCardNumber(digits), expiry);
            }
            String restore = "UPDATE saved_cards SET is_active = TRUE, card_alias = ?, cardholder_name = ?, expiry_date = ? "
                    + "WHERE card_id = ? AND is_active = FALSE";
            try (PreparedStatement s = c.prepareStatement(restore)) {
                s.setString(1, alias);
                s.setString(2, holder);
                s.setString(3, expiry);
                s.setInt(4, known);
                if (s.executeUpdate() != 1) throw new IllegalArgumentException(I18n.t("wallet.error.duplicate"));
            }
            return known;
        });
    }

    /** Stores the date of a card that the user has typed again. */
    public void updateExpiry(int userId, int cardId, String expiry) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("UPDATE saved_cards SET expiry_date = ? WHERE card_id = ? AND user_id = ?")) {
            s.setString(1, expiry);
            s.setInt(2, cardId);
            s.setInt(3, userId);
            s.executeUpdate();
        }
    }

    /** @return ID of a card the user has saved at any time, even if it was deleted; null if it is unknown */
    public Integer findCardId(int userId, String digits) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection()) {
            return findCardId(c, userId, digits);
        }
    }

    private Integer findCardId(Connection c, int userId, String digits) throws SQLException {
        // Hashes are salted, so they cannot be compared directly; the last digits spare the slow check for other cards.
        String sql = "SELECT card_id, card_number_hash FROM saved_cards WHERE user_id = ? AND masked_number = ? ORDER BY is_active DESC";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            s.setString(2, LuhnValidator.mask(digits));
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    if (PasswordUtil.verifyCardNumber(digits, rs.getString("card_number_hash"))) return rs.getInt("card_id");
                }
                return null;
            }
        }
    }

    /** Shows a deleted card again (Undo). */
    public boolean restoreCard(int userId, int cardId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("UPDATE saved_cards SET is_active = TRUE WHERE card_id = ? AND user_id = ? AND is_active = FALSE")) {
            s.setInt(1, cardId);
            s.setInt(2, userId);
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Saves a credit card storing only its salted BCrypt hash and masked last 4 digits (CVV is never persisted).
     */
    private int addCard(Connection c, int userId, String alias, String holder, String maskedNumber,
                        String cardHash, String expiry) throws SQLException {
        String sql = "INSERT INTO saved_cards (user_id, card_alias, cardholder_name, masked_number, "
                + "card_number_hash, expiry_date, card_limit, available_limit) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            s.setInt(1, userId);
            s.setString(2, alias);
            s.setString(3, holder);
            s.setString(4, maskedNumber);
            s.setString(5, cardHash);
            s.setString(6, expiry);
            s.setBigDecimal(7, NEW_CARD_LIMIT);
            s.setBigDecimal(8, NEW_CARD_LIMIT);
            s.executeUpdate();
            try (ResultSet keys = s.getGeneratedKeys()) {
                keys.next();
                return keys.getInt(1);
            }
        }
    }

    /**
     * Takes a saved card out of the wallet. Its row stays hidden in the database to remember the used limit. A card that paid an unfinished order stays,
     * because a cancellation must be able to refund it.
     *
     * @return {@code false} if the card is still needed or does not exist
     */
    public boolean deleteCard(int userId, int cardId) throws SQLException {
        new UserDAO().requireActive(userId);
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("UPDATE saved_cards SET is_active = FALSE WHERE card_id = ? AND user_id = ? AND is_active = TRUE "
                     + "AND NOT EXISTS (SELECT 1 FROM orders o WHERE o.card_id = saved_cards.card_id "
                     + "AND o.cancelled_at IS NULL AND o.status NOT IN ('DELIVERED', 'REJECTED'))")) {
            s.setInt(1, cardId);
            s.setInt(2, userId);
            return s.executeUpdate() == 1;
        }
    }

    /**
     * Tops up the user's wallet by charging a saved credit card (checking available card limit) and awarding
     * +10% bonus money when {@code amount >= 1000 TL}. Returns total credited amount (principal + bonus).
     */
    public BigDecimal topUpWallet(int userId, int cardId, BigDecimal amount) throws SQLException {
        if (amount == null || amount.compareTo(new BigDecimal("10.00")) < 0) {
            throw new IllegalArgumentException(I18n.t("err.topup.min"));
        }
        if (amount.compareTo(MAX_TOPUP) > 0) {
            throw new IllegalArgumentException(I18n.t("err.topup.max"));
        }
        BigDecimal cleanAmt = amount.setScale(2, RoundingMode.HALF_UP);
        BigDecimal bonus = cleanAmt.compareTo(BONUS_THRESHOLD) >= 0
                ? cleanAmt.multiply(BONUS_RATE).setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2);
        BigDecimal totalCredit = cleanAmt.add(bonus);

        return Transaction.get(c -> {
            // Every payment locks the user first and the card second; another order could end in a deadlock.
            new UserDAO().lockActive(c, userId);
            chargeSavedCardInTx(c, userId, cardId, cleanAmt, false);
            try (PreparedStatement s = c.prepareStatement(
                    "UPDATE users SET wallet_balance = wallet_balance + ? WHERE user_id = ?")) {
                s.setBigDecimal(1, totalCredit);
                s.setInt(2, userId);
                s.executeUpdate();
            }
            insertWalletTx(c, userId, "TOPUP", cleanAmt, I18n.t("tx.topup"));
            if (bonus.signum() > 0) {
                insertWalletTx(c, userId, "BONUS", bonus, I18n.t("tx.bonus"));
            }
            return totalCredit;
        });
    }

    /**
     * Reverses a wallet top-up when the user clicks Undo (deducting wallet balance and refunding card limit).
     */
    public void undoTopUpWallet(int userId, int cardId, BigDecimal principal, BigDecimal totalCredited) throws SQLException {
        Transaction.run(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "UPDATE users SET wallet_balance = wallet_balance - ? WHERE user_id = ? AND wallet_balance >= ?")) {
                s.setBigDecimal(1, totalCredited);
                s.setInt(2, userId);
                s.setBigDecimal(3, totalCredited);
                if (s.executeUpdate() != 1) {
                    throw new IllegalStateException(I18n.t("err.topup.spent"));
                }
            }
            // Without the card the money would be lost, so the top-up stays in the wallet.
            if (!refundSavedCardInTx(c, userId, cardId, principal)) {
                throw new IllegalStateException(I18n.t("undo.toolate"));
            }
            insertWalletTx(c, userId, "PAYMENT", totalCredited, I18n.t("tx.topup.undo"));
        });
    }

    /**
     * Deducts an order payment from the user's wallet inside an existing checkout transaction.
     */
    public void chargeWalletInTx(Connection c, int userId, BigDecimal amount, String desc) throws SQLException {
        String sql = "UPDATE users SET wallet_balance = wallet_balance - ? WHERE user_id = ? AND wallet_balance >= ?";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setBigDecimal(1, amount);
            s.setInt(2, userId);
            s.setBigDecimal(3, amount);
            if (s.executeUpdate() != 1) {
                throw new IllegalStateException(I18n.t("err.wallet"));
            }
        }
        insertWalletTx(c, userId, "PAYMENT", amount, desc);
    }

    /**
     * Charges a saved credit card inside an existing transaction if not expired and {@code available_limit >= amount}.
     *
     * @param allowDeleted true if the buyer has typed the number again or the card has paid the same order before
     */
    public void chargeSavedCardInTx(Connection c, int userId, int cardId, BigDecimal amount, boolean allowDeleted) throws SQLException {
        try (PreparedStatement check = c.prepareStatement(
                "SELECT expiry_date FROM saved_cards WHERE card_id = ? AND user_id = ? AND (is_active = TRUE OR ?) FOR UPDATE")) {
            check.setInt(1, cardId);
            check.setInt(2, userId);
            check.setBoolean(3, allowDeleted);
            try (ResultSet rs = check.executeQuery()) {
                if (!rs.next()) throw new IllegalStateException(I18n.t("err.card.deleted"));
                if (!LuhnValidator.isValidExpiry(rs.getString(1))) {
                    throw new IllegalStateException(I18n.t("wallet.error.expiry"));
                }
            }
        }
        String sql = "UPDATE saved_cards SET available_limit = available_limit - ? "
                + "WHERE card_id = ? AND user_id = ? AND available_limit >= ?";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setBigDecimal(1, amount);
            s.setInt(2, cardId);
            s.setInt(3, userId);
            s.setBigDecimal(4, amount);
            if (s.executeUpdate() != 1) {
                throw new IllegalStateException(I18n.t("err.card.limit"));
            }
        }
    }

    /**
     * Lists recent wallet ledger entries for a user.
     */
    public List<WalletTransaction> listTransactions(int userId) throws SQLException {
        List<WalletTransaction> list = new ArrayList<>();
        String sql = "SELECT * FROM wallet_transactions WHERE user_id = ? ORDER BY tx_id DESC LIMIT 40";
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    list.add(new WalletTransaction(
                            rs.getInt("tx_id"),
                            rs.getInt("user_id"),
                            rs.getString("tx_type"),
                            rs.getBigDecimal("amount"),
                            rs.getString("description"),
                            rs.getTimestamp("created_at") != null ? rs.getTimestamp("created_at").toLocalDateTime() : null
                    ));
                }
            }
        }
        return list;
    }

    /**
     * Reads the current wallet balance directly from MySQL.
     */
    public BigDecimal getWalletBalance(int userId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT wallet_balance FROM users WHERE user_id = ?")) {
            s.setInt(1, userId);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getBigDecimal(1) : BigDecimal.ZERO;
            }
        }
    }

    public void insertWalletTx(Connection c, int userId, String type, BigDecimal amount, String desc) throws SQLException {
        String sql = "INSERT INTO wallet_transactions (user_id, tx_type, amount, description) VALUES (?, ?, ?, ?)";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, userId);
            s.setString(2, type);
            s.setBigDecimal(3, amount);
            s.setString(4, desc);
            s.executeUpdate();
        }
    }

    private SavedCard mapCard(ResultSet rs) throws SQLException {
        return new SavedCard(
                rs.getInt("card_id"),
                rs.getInt("user_id"),
                rs.getString("card_alias"),
                rs.getString("cardholder_name"),
                rs.getString("masked_number"),
                rs.getString("card_number_hash"),
                rs.getString("expiry_date"),
                rs.getBigDecimal("card_limit"),
                rs.getBigDecimal("available_limit")
        );
    }

    /** Returns the payment of a cancelled order to the wallet. */
    public void refundWalletInTx(Connection conn, int userId, BigDecimal amount, String description) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement("UPDATE users SET wallet_balance = wallet_balance + ? WHERE user_id = ?")) {
            s.setBigDecimal(1, amount);
            s.setInt(2, userId);
            s.executeUpdate();
            insertWalletTx(conn, userId, "REFUND", amount, description);
        }
    }

    /** Returns the payment of a cancelled order to the card; false if the card was deleted. */
    public boolean refundSavedCardInTx(Connection conn, int userId, int cardId, BigDecimal amount) throws SQLException {
        try (PreparedStatement s = conn.prepareStatement("UPDATE saved_cards SET available_limit = LEAST(card_limit, available_limit + ?) WHERE card_id = ? AND user_id = ?")) {
            s.setBigDecimal(1, amount);
            s.setInt(2, cardId);
            s.setInt(3, userId);
            return s.executeUpdate() == 1;
        }
    }
}
