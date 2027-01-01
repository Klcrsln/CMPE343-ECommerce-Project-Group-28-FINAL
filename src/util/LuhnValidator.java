package util;

import java.time.YearMonth;

/**
 * Validates credit card numbers using the Luhn checksum algorithm, plus expiry and transient CVV format checks.
 */
public final class LuhnValidator {

    private LuhnValidator() {
    }

    /**
     * Strips spaces and dashes from a card number string.
     *
     * @param rawCardNumber user-supplied card number
     * @return digits-only string
     */
    public static String normalize(String rawCardNumber) {
        if (rawCardNumber == null) return "";
        return rawCardNumber.replaceAll("[\\s-]+", "");
    }

    /**
     * Validates a 13-to-19 digit card number using the standard Luhn algorithm. A number that repeats one digit,
     * such as 0000 0000 0000 0000, may pass the checksum but is not a real card.
     *
     * @param rawCardNumber card number string
     * @return true if valid under Luhn checksum
     */
    public static boolean isValidCardNumber(String rawCardNumber) {
        String digits = normalize(rawCardNumber);
        if (!digits.matches("\\d{13,19}") || digits.matches("(\\d)\\1+")) {
            return false;
        }
        int sum = 0;
        boolean doubleDigit = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (doubleDigit) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            sum += d;
            doubleDigit = !doubleDigit;
        }
        return sum % 10 == 0;
    }

    /**
     * Masks a card number so only the last 4 digits are displayed.
     *
     * @param rawCardNumber card number
     * @return masked representation e.g. {@code **** **** **** 4242}
     */
    public static String mask(String rawCardNumber) {
        String digits = normalize(rawCardNumber);
        if (digits.length() < 4) return "****";
        return "**** **** **** " + digits.substring(digits.length() - 4);
    }

    /**
     * Validates an expiry date in {@code MM/YY} format that is not expired.
     *
     * @param expiry expiry string
     * @return true if valid and not in the past
     */
    public static boolean isValidExpiry(String expiry) {
        if (expiry == null || !expiry.trim().matches("(0[1-9]|1[0-2])/\\d{2}")) {
            return false;
        }
        String[] parts = expiry.trim().split("/");
        int month = Integer.parseInt(parts[0]);
        int year = 2000 + Integer.parseInt(parts[1]);
        return !YearMonth.of(year, month).isBefore(YearMonth.now());
    }

    /**
     * Validates a 3-or-4 digit CVV in memory (never stored in the database).
     *
     * @param cvv CVV input
     * @return true if 3 or 4 digits
     */
    public static boolean isValidCvv(String cvv) {
        return cvv != null && cvv.trim().matches("\\d{3,4}");
    }

    /**
     * Checks all fields of a card form.
     *
     * @throws IllegalArgumentException with a localized message for the first wrong field
     */
    public static void requireValidCard(String number, String expiry, String cvv) {
        if (!isValidCardNumber(number)) throw new IllegalArgumentException(I18n.t("wallet.error.number"));
        if (!isValidExpiry(expiry)) throw new IllegalArgumentException(I18n.t("wallet.error.expiry"));
        if (!isValidCvv(cvv)) throw new IllegalArgumentException(I18n.t("wallet.error.cvv"));
    }
}
