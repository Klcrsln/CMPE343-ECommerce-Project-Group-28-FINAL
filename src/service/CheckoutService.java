package service;

import dao.CampaignDAO;
import dao.CartDAO;
import dao.CouponDAO;
import dao.OrderDAO;
import dao.UserDAO;
import dao.WalletCardDAO;
import database.DatabaseConnection;
import database.Transaction;
import model.Campaign;
import model.CartItem;
import model.Coupon;
import model.LoyaltyTier;
import model.Order;
import model.OrderItem;
import model.OrderStatus;
import model.PriceQuote;
import model.User;
import model.UserCoupon;
import util.ErrorText;
import util.I18n;
import util.LuhnValidator;
import util.PdfInvoiceGenerator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Transactional checkout engine supporting:
 * - Dynamic 2x pricing when {@code stock <= stock_threshold}
 * - Scheduled Admin campaigns (automatically active within start/end timestamps)
 * - Automatic Loyalty tier cart discounts (Bronze 0%, Silver 3%, Gold 5%, HepsiTrend Premium 8%)
 * - Wallet or Credit Card payment ONLY (replacing Cash on Delivery)
 * - CLOB invoice persistence in MySQL + post-purchase coupon reward
 */
public class CheckoutService {

    /** How often a transaction runs at most if MySQL stops it because of a deadlock. */
    private static final int MAX_ATTEMPTS = 3;

    private final CartDAO cartDAO = new CartDAO();
    private final OrderDAO orderDAO = new OrderDAO();
    private final CouponDAO couponDAO = new CouponDAO();
    private final CampaignDAO campaignDAO = new CampaignDAO();
    private final WalletCardDAO walletCardDAO = new WalletCardDAO();
    private final CartService cartService = new CartService();
    private final CouponService couponService = new CouponService();

    /** Result of a completed checkout including the awarded post-purchase coupon. */
    public static class CheckoutResult {
        public final Order order;
        public final Coupon awardedCoupon;

        public CheckoutResult(Order order, Coupon awardedCoupon) {
            this.order = order;
            this.awardedCoupon = awardedCoupon;
        }
    }

    /**
     * Determines the user's loyalty tier name based on lifetime spending.
     */
    public String getLoyaltyTier(BigDecimal lifetimeSpend) {
        LoyaltyTier tier = LoyaltyTier.of(lifetimeSpend);
        return tier.getTitle() + " (" + I18n.t("percent", tier.getPercent()) + ")";
    }

    /**
     * Determines the automatic loyalty discount rate for the user's tier.
     */
    public BigDecimal getLoyaltyRate(BigDecimal lifetimeSpend) {
        return BigDecimal.valueOf(LoyaltyTier.of(lifetimeSpend).getPercent(), 2);
    }

    /**
     * Builds a live price quote for the user's cart items.
     */
    public PriceQuote buildQuote(int userId, List<CartItem> items, Coupon coupon) throws SQLException {
        BigDecimal subtotal = cartService.calculateSubtotal(items);
        BigDecimal vat = cartService.calculateTotalVat(items);
        BigDecimal grossItems = subtotal.add(vat);

        // 1) Scheduled campaigns: every product gets the best running campaign for its category
        List<Campaign> running = campaignDAO.listCurrentlyRunning();
        BigDecimal campaignDisc = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        Set<String> titles = new LinkedHashSet<>();
        for (CartItem ci : items) {
            Campaign camp = Campaign.bestFor(running, ci.getMainCategory());
            // A price that was doubled for low stock gets no campaign, exactly as the shop shows it.
            if (camp == null || ci.isLowStock()) continue;
            BigDecimal lineSub = cartService.calculateLineSubtotal(ci.getUnitPrice(), ci.getQuantity());
            BigDecimal lineGross = lineSub.add(cartService.calculateLineVat(lineSub, ci.getVatRate()));
            campaignDisc = campaignDisc.add(lineGross.multiply(camp.getDiscountPercent())
                    .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP));
            titles.add(camp.getTitle() + " (−" + I18n.t("percent", camp.getDiscountPercent().stripTrailingZeros().toPlainString()) + ")");
        }
        String campaignTitle = titles.size() == 1 ? titles.iterator().next() : I18n.t("cart.campaigns");

        // 2) Automatic Loyalty tier discount
        BigDecimal lifetime = userId > 0 ? orderDAO.getUserLifetimeSpend(userId) : BigDecimal.ZERO;
        String tierName = getLoyaltyTier(lifetime);
        BigDecimal loyaltyRate = getLoyaltyRate(lifetime);
        BigDecimal afterCamp = grossItems.subtract(campaignDisc).max(BigDecimal.ZERO);
        BigDecimal loyaltyDisc = afterCamp.multiply(loyaltyRate).setScale(2, RoundingMode.HALF_UP);

        // 3) Coupon discount
        BigDecimal afterLoyalty = afterCamp.subtract(loyaltyDisc).max(BigDecimal.ZERO);
        BigDecimal couponDisc = couponService.calculateDiscount(coupon, subtotal, afterLoyalty);

        // 4) Shipping fee
        BigDecimal shipping = cartService.calculateShippingFee(subtotal);
        BigDecimal total = afterLoyalty.subtract(couponDisc).max(BigDecimal.ZERO)
                .add(shipping).setScale(2, RoundingMode.HALF_UP);

        return new PriceQuote(subtotal, vat, campaignDisc, campaignTitle,
                loyaltyDisc, tierName, couponDisc, shipping, total);
    }

    /**
     * Completes an order paid via {@code WALLET} or {@code CREDIT_CARD} (saved card ID, or null for a card that was not saved),
     * saves the Turkish CLOB invoice in MySQL, decrements stock, and awards 1 coupon.
     *
     * @param shownTotal total the customer has confirmed; the order is refused if the prices give another total
     */
    public CheckoutResult processCheckout(User buyer, BigDecimal shownTotal, Integer userCouponId, String paymentMethod,
                                          Integer savedCardId, String deliveryAddress) throws Exception {
        return pay(buyer, shownTotal, userCouponId, paymentMethod, savedCardId, false, deliveryAddress);
    }

    /** @param cardTyped true if the buyer has typed the card number, so the card may be one that was deleted */
    private CheckoutResult pay(User buyer, BigDecimal shownTotal, Integer userCouponId, String paymentMethod,
                               Integer savedCardId, boolean cardTyped, String deliveryAddress) throws Exception {
        for (int attempt = 1; ; attempt++) {
            try {
                return payOnce(buyer, shownTotal, userCouponId, paymentMethod, savedCardId, cardTyped, deliveryAddress);
            } catch (SQLException e) {
                // Nothing was saved or paid, so the order can be tried again.
                if (!ErrorText.isDeadlock(e) || attempt == MAX_ATTEMPTS) throw e;
            }
        }
    }

    /** One try of {@link #pay}: a single transaction. */
    private CheckoutResult payOnce(User buyer, BigDecimal shownTotal, Integer userCouponId, String paymentMethod,
                                   Integer savedCardId, boolean cardTyped, String deliveryAddress) throws Exception {
        String address = cleanAddress(deliveryAddress);
        if (!"WALLET".equals(paymentMethod) && !"CREDIT_CARD".equals(paymentMethod)) {
            throw new IllegalArgumentException(I18n.t("err.payment"));
        }

        int userId = buyer.getUserId();
        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                new UserDAO().lockActive(conn, userId);
                List<CartItem> lockedCart = cartDAO.lockAndGetCartItemsByUserId(conn, userId);
                if (lockedCart.isEmpty()) {
                    throw new IllegalStateException(I18n.t("cart.empty"));
                }
                lockedCart.sort(Comparator.comparingInt(CartItem::getProductId));

                List<CartItem> pricedCart = new ArrayList<>();
                List<OrderItem> orderItems = new ArrayList<>();

                for (CartItem ci : lockedCart) {
                    LockedProduct lp = lockProduct(conn, ci.getProductId(), ci.getQuantity());
                    CartItem enriched = new CartItem(userId, lp.productId, ci.getQuantity());
                    enriched.setProductName(lp.name);
                    enriched.setMainCategory(lp.mainCategory);
                    enriched.setBasePrice(lp.basePrice);
                    enriched.setStockThreshold(lp.stockThreshold);
                    enriched.setAvailableStock(lp.stock);
                    enriched.setVatRate(lp.vatRate);
                    pricedCart.add(enriched);

                    BigDecimal unitEffective = enriched.getUnitPrice();
                    BigDecimal lineSub = cartService.calculateLineSubtotal(unitEffective, ci.getQuantity());
                    BigDecimal lineVat = cartService.calculateLineVat(lineSub, lp.vatRate);

                    OrderItem oi = new OrderItem();
                    oi.setProductId(lp.productId);
                    oi.setProductNameSnapshot(lp.name);
                    oi.setProductNameEn(lp.nameEn);
                    oi.setSelectedSize(ci.getSelectedSize());
                    oi.setSellerName(lp.sellerName);
                    oi.setQuantity(ci.getQuantity());
                    oi.setUnitPriceSnapshot(unitEffective);
                    oi.setVatRateSnapshot(lp.vatRate);
                    oi.setLineTotal(lineSub.add(lineVat).setScale(2, RoundingMode.HALF_UP));
                    orderItems.add(oi);
                }

                Coupon coupon = null;
                if (userCouponId != null) {
                    UserCoupon owned = couponDAO.getAndLockUserCoupon(conn, userId, userCouponId);
                    if (owned == null) {
                        throw new IllegalStateException(I18n.t("err.coupon"));
                    }
                    coupon = owned.getCouponDetails();
                }

                PriceQuote quote = buildQuote(userId, pricedCart, coupon);
                // Prices are locked now: nobody pays another amount than the one they have seen.
                require(quote.getTotal().compareTo(shownTotal) == 0, "err.total");

                // Process payment (Wallet or Saved Credit Card)
                if ("WALLET".equals(paymentMethod)) {
                    walletCardDAO.chargeWalletInTx(conn, userId, quote.getTotal(), I18n.t("tx.order"));
                } else if (savedCardId != null) {
                    walletCardDAO.chargeSavedCardInTx(conn, userId, savedCardId, quote.getTotal(), cardTyped);
                } else {
                    require(quote.getTotal().compareTo(WalletCardDAO.NEW_CARD_LIMIT) <= 0, "err.card.limit");
                }

                if (userCouponId != null && !couponDAO.markCouponAsUsedAtomically(conn, userCouponId, userId)) {
                    throw new IllegalStateException(I18n.t("err.coupon"));
                }

                Order order = new Order();
                order.setUserId(userId);
                order.setBuyerName(buyer.getFullName());
                order.setUserCouponId(userCouponId);
                order.setCardId("CREDIT_CARD".equals(paymentMethod) ? savedCardId : null);
                order.setSubtotalAmount(quote.getSubtotal());
                order.setVatAmount(quote.getVat());
                order.setShippingFee(quote.getShippingFee());
                order.setCouponDiscount(quote.getCouponDiscount());
                order.setCampaignDiscount(quote.getCampaignDiscount());
                order.setLoyaltyDiscount(quote.getLoyaltyDiscount());
                order.setTotalAmount(quote.getTotal());
                order.setPaymentMethod(paymentMethod);
                order.setStatus(OrderStatus.PENDING);
                order.setDeliveryAddress(address);
                order.setCreatedAt(LocalDateTime.now());

                int orderId = orderDAO.insertOrder(conn, order);
                order.setOrderId(orderId);
                order.setItems(orderItems);
                orderDAO.insertOrderItems(conn, orderId, orderItems);

                // Generate and persist CLOB invoice
                String invNo = String.format("HT-%d-%05d", order.getCreatedAt().getYear(), orderId);
                order.setInvoiceNumber(invNo);
                String clob = PdfInvoiceGenerator.buildInvoiceClob(order, buyer.getFullName());
                order.setInvoiceClob(clob);
                orderDAO.insertInvoiceClob(conn, orderId, userId, invNo, clob);

                for (OrderItem oi : orderItems) {
                    if (!orderDAO.decrementStock(conn, oi.getProductId(), oi.getSelectedSize(), oi.getQuantity())) {
                        throw new IllegalStateException(I18n.t("err.stock", oi.getDisplayName()));
                    }
                }
                cartDAO.clearCart(conn, userId);

                // Every completed purchase grants 1 coupon
                Coupon wonCoupon = couponDAO.awardPurchaseCouponInTx(conn, userId, orderId);

                conn.commit();
                buyer.setWalletBalance(walletCardDAO.getWalletBalance(userId));
                return new CheckoutResult(order, wonCoupon);
            } catch (Exception e) {
                conn.rollback();
                throw e;
            }
        }
    }
}
