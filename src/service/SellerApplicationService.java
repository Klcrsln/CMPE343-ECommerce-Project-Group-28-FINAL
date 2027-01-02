package service;

import dao.SellerApplicationDAO;
import dao.UserDAO;
import model.Role;
import model.SellerApplication;
import model.SellerStatus;
import model.User;

import util.I18n;
import java.sql.SQLException;
import java.util.List;

/**
 * Service handling Customer Seller applications, Admin approvals/rejections, and Undo reversals.
 */
public class SellerApplicationService {

    private final UserDAO userDAO = new UserDAO();
    private final SellerApplicationDAO appDAO = new SellerApplicationDAO();

    public boolean submit(User customer) throws SQLException {
        if (customer == null || customer.getRole() != Role.CUSTOMER) {
            throw new IllegalArgumentException(I18n.t("err.apply"));
        }
        userDAO.requireActive(customer.getUserId());
        boolean ok = userDAO.submitSellerApplication(customer.getUserId(), customer.getSellerStatus());
        if (ok) {
            customer.setSellerStatus(SellerStatus.PENDING);
        }
        return ok;
    }

    public void undoSubmit(User customer, SellerStatus previousStatus) throws SQLException {
        if (!userDAO.withdrawSellerApplication(customer.getUserId(), previousStatus)) {
            throw new IllegalStateException(I18n.t("undo.toolate"));
        }
        customer.setSellerStatus(previousStatus);
    }

    public List<SellerApplication> listPending() throws SQLException {
        return appDAO.findPending();
    }

    public boolean review(int applicantUserId, boolean approve) throws SQLException {
        return appDAO.review(applicantUserId, approve);
    }

    /** Undoes a review, unless the customer has applied again and got another answer since. */
    public void undoReview(int applicantUserId, boolean approved) throws SQLException {
        if (!userDAO.reopenSellerApplication(applicantUserId, approved ? Role.SELLER : Role.CUSTOMER,
                approved ? SellerStatus.APPROVED : SellerStatus.REJECTED)) {
            throw new IllegalStateException(I18n.t("undo.toolate"));
        }
    }
}
