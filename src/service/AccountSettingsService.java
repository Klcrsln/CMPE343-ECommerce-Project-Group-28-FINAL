package service;

import dao.UserDAO;
import model.ProfileChange;
import model.Role;
import model.User;
import util.PasswordUtil;
import util.ProfileValidator;

import util.I18n;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;

/**
 * Manages profile updates, password updates, and undo restoration across all authenticated roles
 * (Customer, Seller, Carrier, and Admin).
 */
public class AccountSettingsService {

    private final UserDAO userDAO = new UserDAO();

    /**
     * Updates a user's first name, surname, and email, returning a {@link ProfileChange} snapshot for Undo.
     */
    public ProfileChange updateProfile(User current, String name, String surname, String email) throws SQLException {
        if (current == null || current.getRole() == Role.GUEST) {
            throw new IllegalArgumentException(I18n.t("err.signin"));
        }
        String newName = (name == null || name.isBlank()) ? current.getName() : name.trim();
        String newSurname = (surname == null || surname.isBlank()) ? current.getSurname() : surname.trim();
        String newEmail = (email == null || email.isBlank()) ? current.getEmail() : email.trim();

        if (newName.equals(current.getName())
                && newSurname.equals(current.getSurname())
                && newEmail.equals(current.getEmail())) {
            return null;
        }
        ProfileValidator.validateName(newName);
        ProfileValidator.validateSurname(newSurname);
        ProfileValidator.validateEmail(newEmail);

        ProfileChange change = new ProfileChange(current, newName, newSurname, newEmail);
        save(current, newName, newSurname, newEmail);
        return change;
    }

    /**
     * Restores previous profile values when Undo is triggered, unless the profile was changed again since.
     */
    public void undoProfile(User current, ProfileChange change) throws SQLException {
        if (!change.matches(userDAO.findById(current.getUserId()))) throw new IllegalStateException(I18n.t("undo.newer"));
        save(current, change.getPreviousName(), change.getPreviousSurname(), change.getPreviousEmail());
    }

    /**
     * Changes the user's password after verifying the current password, returning the old hash for Undo.
     */
    public String changePassword(User current, String oldPassword, String newPassword) throws SQLException {
        userDAO.requireActive(current.getUserId());
        // The password may have been changed in another window, so the stored one is read again.
        String oldHash = userDAO.findById(current.getUserId()).getPasswordHash();
        if (!PasswordUtil.verifyPassword(oldPassword, oldHash)) {
            throw new IllegalArgumentException(I18n.t("err.password.current"));
        }
        if (newPassword == null || newPassword.trim().length() < 6) {
            throw new IllegalArgumentException(I18n.t("err.password.short"));
        }
        if (newPassword.equals(oldPassword)) {
            throw new IllegalArgumentException(I18n.t("err.password.same"));
        }
        String newHash = PasswordUtil.hashPassword(newPassword);
        if (!userDAO.replacePasswordHash(current.getUserId(), oldHash, newHash)) {
            throw new IllegalArgumentException(I18n.t("err.password.current"));
        }
        current.setPasswordHash(newHash);
        return oldHash;
    }

    /** Undoes a password change, unless the password was changed again since. */
    public void restorePasswordHash(User current, String changedHash, String previousHash) throws SQLException {
        if (!userDAO.replacePasswordHash(current.getUserId(), changedHash, previousHash)) {
            throw new IllegalStateException(I18n.t("undo.toolate"));
        }
        current.setPasswordHash(previousHash);
    }

    private void save(User current, String name, String surname, String email) throws SQLException {
        userDAO.requireActive(current.getUserId());
        try {
            userDAO.updateProfile(current, name, surname, email);
        } catch (SQLIntegrityConstraintViolationException e) {
            throw new IllegalArgumentException(I18n.t("err.email.taken"), e);
        }
        current.setName(name);
        current.setSurname(surname);
        current.setEmail(email);
    }
}
