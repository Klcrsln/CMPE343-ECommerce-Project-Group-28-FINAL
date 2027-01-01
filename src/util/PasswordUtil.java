package util;

import at.favre.lib.crypto.bcrypt.BCrypt;

import java.nio.charset.StandardCharsets;

/**
 * Cryptographic helpers for salted BCrypt hashing of passwords and credit card numbers.
 */
public final class PasswordUtil {

    private static final int COST = 12;

    private PasswordUtil() {
    }

    /**
     * Hashes a plain-text password using BCrypt.
     *
     * @param password plain-text password
     * @return BCrypt hash string
     */
    public static String hashPassword(String password) {
        if (!isValidPassword(password)) {
            throw new IllegalArgumentException(I18n.t("err.password"));
        }
        return BCrypt.withDefaults().hashToString(COST, password.toCharArray());
    }

    /**
     * Verifies a plain-text password against a stored BCrypt hash.
     *
     * @param password plain-text password
     * @param passwordHash stored BCrypt hash
     * @return true if matched
     */
    public static boolean verifyPassword(String password, String passwordHash) {
        if (!isValidPassword(password) || passwordHash == null || passwordHash.isBlank()) {
            return false;
        }
        try {
            return BCrypt.verifyer().verify(password.toCharArray(), passwordHash).verified;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Hashes a credit card number with BCrypt. There are few possible card numbers, so a fast hash without salt
     * could be reversed by trying them all; BCrypt adds a random salt and makes every try slow.
     *
     * @param digitsOnly digits-only card number
     * @return BCrypt hash string, different for every call
     */
    public static String hashCardNumber(String digitsOnly) {
        return BCrypt.withDefaults().hashToString(COST, digitsOnly.toCharArray());
    }

    /**
     * Checks whether a stored hash belongs to a card number.
     *
     * @param digitsOnly digits-only card number
     * @param cardHash stored BCrypt hash
     * @return true if matched
     */
    public static boolean verifyCardNumber(String digitsOnly, String cardHash) {
        return verifyPassword(digitsOnly, cardHash);
    }

    private static boolean isValidPassword(String password) {
        return password != null
                && !password.isBlank()
                && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
