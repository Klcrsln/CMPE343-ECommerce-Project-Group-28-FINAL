package service;

import dao.CouponDAO;
import database.DatabaseConnection;
import model.Coupon;
import model.UserCoupon;

import util.I18n;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

/**
 * Business rules for user coupons, discount calculation, and Game Center coupon shop purchases.
 */
public class CouponService {

    private final CouponDAO couponDAO = new CouponDAO();

    public List<UserCoupon> getAvailableCoupons(int userId) throws SQLException {
        try (Connection c = DatabaseConnection.getConnection()) {
            return couponDAO.getAvailableUserCoupons(c, userId);
        }
    }

    public List<UserCoupon> getAllCoupons(int userId) throws SQLException {
        return couponDAO.getAllUserCoupons(userId);
    }

    public List<Coupon> getShopCoupons() throws SQLException {
        return couponDAO.listShopCoupons();
    }

    public int buyCoupon(int userId, Coupon coupon) throws SQLException {
        return couponDAO.buyCouponWithPoints(userId, coupon);
    }

    public void undoBuyCoupon(int userId, int userCouponId, int pointsCost) throws SQLException {
        couponDAO.undoBuyCoupon(userId, userCouponId, pointsCost);
    }

    /**
     * Computes the coupon discount for an order.
     */
    public BigDecimal calculateDiscount(Coupon coupon, BigDecimal subtotal, BigDecimal remainingPayable) {
        if (coupon == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        if (coupon.getMinOrderAmount() != null && subtotal.compareTo(coupon.getMinOrderAmount()) < 0) {
            throw new IllegalStateException(I18n.t("err.coupon.min", coupon.getMinOrderAmount()));
        }
        BigDecimal d;
        if (coupon.isPercent()) {
            BigDecimal rate = coupon.getDiscountValue().divide(new BigDecimal("100"), 6, RoundingMode.HALF_UP);
            d = remainingPayable.multiply(rate);
        } else {
            d = coupon.getDiscountValue();
        }
        return d.min(remainingPayable).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }
}
