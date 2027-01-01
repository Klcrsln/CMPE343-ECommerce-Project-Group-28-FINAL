package service;

import dao.UserDAO;
import model.Role;
import model.User;
import util.PasswordUtil;
import util.ProfileValidator;

import util.I18n;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.regex.Pattern;

/**
 * Handles authentication (enforcing account ban checks), customer registration, and Admin Carrier creation.
 */
public class AuthService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("[A-Za-z0-9_.-]{3,50}");
    /** Without letters that look alike, such as l and 1. */
    private static final String PASSWORD_LETTERS = "abcdefghjkmnpqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();
    private final UserDAO userDAO = new UserDAO();

    /**
     * Authenticates a user and blocks banned accounts from signing in.
     *
     * @param username account username
     * @param password plain-text password
     * @return authenticated User, or {@code null} if credentials do not match
     * @throws IllegalStateException if the account has been banned by an Admin
     * @throws SQLException on database error
     */
    public User login(String username, String password) throws SQLException {
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            return null;
        }
        User user = userDAO.findByUsername(username.trim());
        if (user == null || !PasswordUtil.verifyPassword(password, user.getPasswordHash())) {
            return null;
        }
        if (user.isBanned()) {
            throw new IllegalStateException(I18n.t("err.banned"));
        }
        return user;
    }

    /**
     * Registers a new Customer account with BCrypt password hashing.
     */
    public User register(String username, String password, String name,
                         String surname, String email) throws SQLException {
        ensureUniqueAndValid(username, password, name, surname, email);
        String cleanUn = username.trim();
        try {
            userDAO.registerUser(cleanUn, PasswordUtil.hashPassword(password), name.trim(), surname.trim(), email.trim());
        } catch (SQLIntegrityConstraintViolationException e) {
            throw new IllegalArgumentException(I18n.t("err.account.taken"), e);
        }
        return userDAO.findByUsername(cleanUn);
    }

    /**
     * Creates a new Carrier account (Admin operation) and returns its new user ID.
     */
    public int createCarrier(String username, String password, String name,
                             String surname, String email) throws SQLException {
        ensureUniqueAndValid(username, password, name, surname, email);
        try {
            return userDAO.createCarrier(username.trim(), PasswordUtil.hashPassword(password),
                    name.trim(), surname.trim(), email.trim());
        } catch (SQLIntegrityConstraintViolationException e) {
            throw new IllegalArgumentException(I18n.t("err.account.taken"), e);
        }
    }

    /**
     * Gives a user who forgot the password a random temporary one. Only an admin can do this, after checking
     * who the person is: the application sends no e-mails, and a username with an e-mail address proves nothing.
     *
     * @param user account as it is stored now; it gets the hash of the temporary password
     * @return temporary password, shown to the admin once
     */
    public String resetPassword(User user) throws SQLException {
        if (user.getRole() == Role.ADMIN) throw new IllegalArgumentException(I18n.t("admin.reset.error"));
        StringBuilder password = new StringBuilder();
        for (int i = 0; i < 10; i++) password.append(PASSWORD_LETTERS.charAt(RANDOM.nextInt(PASSWORD_LETTERS.length())));
        String hash = PasswordUtil.hashPassword(password.toString());
        if (!userDAO.replacePasswordHash(user.getUserId(), user.getPasswordHash(), hash)) {
            throw new IllegalStateException(I18n.t("err.busy"));
        }
        user.setPasswordHash(hash);
        return password.toString();
    }

    private void ensureUniqueAndValid(String username, String password,
                                      String name, String surname, String email) throws SQLException {
        validateAccountFields(username, password, name, surname, email);
        if (userDAO.usernameExists(username.trim())) {
            throw new IllegalArgumentException(I18n.t("err.username.taken"));
        }
        if (userDAO.emailExists(email.trim())) {
            throw new IllegalArgumentException(I18n.t("err.email.taken"));
        }
    }

    private void validateAccountFields(String username, String password,
                                       String name, String surname, String email) {
        if (username == null || !USERNAME_PATTERN.matcher(username.trim()).matches()) {
            throw new IllegalArgumentException(I18n.t("err.username"));
        }
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException(I18n.t("err.password"));
        }
        if (password.trim().length() < 6) {
            throw new IllegalArgumentException(I18n.t("err.password.short"));
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException(I18n.t("err.password"));
        }
        ProfileValidator.validateName(name);
        ProfileValidator.validateSurname(surname);
        ProfileValidator.validateEmail(email);
    }
}
