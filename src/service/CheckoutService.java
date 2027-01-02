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

    /**
     * Completes an order with a card typed at checkout. The card is stored only if the buyer wants it,
     * and its CVV is never stored.
     *
     * @param shownTotal total the customer has confirmed
     * @param saveCard true to keep the card for later orders
     */
    public CheckoutResult processCheckoutWithNewCard(User buyer, BigDecimal shownTotal, Integer userCouponId, String deliveryAddress, String holder,
                                                     String number, String expiry, String cvv, boolean saveCard) throws Exception {
        if (holder.isBlank()) throw new IllegalArgumentException(I18n.t("wallet.error.holder"));
        LuhnValidator.requireValidCard(number, expiry, cvv);
        String digits = LuhnValidator.normalize(number);

        // A card that was saved before keeps its own limit, even if it was deleted meanwhile.
        Integer known = walletCardDAO.findCardId(buyer.getUserId(), digits);
        if (known != null) {
            // The bank may have renewed the card since it was saved.
            walletCardDAO.updateExpiry(buyer.getUserId(), known, expiry);
            CheckoutResult result = pay(buyer, shownTotal, userCouponId, "CREDIT_CARD", known, true, deliveryAddress);
            if (saveCard) walletCardDAO.restoreCard(buyer.getUserId(), known);
            return result;
        }
        if (!saveCard) return processCheckout(buyer, shownTotal, userCouponId, "CREDIT_CARD", null, deliveryAddress);

        int cardId = walletCardDAO.saveNewCard(buyer.getUserId(), I18n.t("wallet.mycard"), holder.trim(), digits, expiry);
        try {
            return processCheckout(buyer, shownTotal, userCouponId, "CREDIT_CARD", cardId, deliveryAddress);
        } catch (Exception e) {
            walletCardDAO.deleteCard(buyer.getUserId(), cardId);
            throw e;
        }
    }

    /**
     * Undoes a checkout in one transaction: gives back the payment, stock, used coupon and cart items, and
     * removes the order with its invoice and gift coupon. Not possible once a carrier has taken the order
     * or the gift coupon has been spent.
     *
     * @param result result returned by {@link #processCheckout}
     */
    public void undoCheckout(CheckoutResult result) throws SQLException {
        Order order = result.order;
        int userId = order.getUserId();
        Transaction.run(conn -> {
            new UserDAO().lockActive(conn, userId);
            // Deleting first also locks the row, so a carrier cannot accept the order meanwhile.
            require(orderDAO.deleteWaitingOrder(conn, order.getOrderId(), userId), "order.taken");
            require(result.awardedCoupon == null || couponDAO.removeGiftCoupon(conn, userId, order.getOrderId()), "order.giftused");
            giveBack(conn, order);
            for (OrderItem item : order.getItems()) {
                cartDAO.addOrUpdateItem(conn, userId, item.getProductId(), item.getQuantity(), item.getSelectedSize());
            }
        });
    }

    /**
     * Cancels an order that no carrier has accepted: payment, stock and the used coupon are given back and the
     * gift coupon is taken back. The order stays in the history as cancelled.
     *
     * @return coupon ID of the removed gift coupon, needed by {@link #undoCancel}; null if there was none
     */
    public Integer cancelOrder(Order order) throws SQLException {
        Integer[] gift = new Integer[1];
        Transaction.run(conn -> {
            new UserDAO().lockActive(conn, order.getUserId());
            require(orderDAO.cancelOrder(conn, order.getOrderId(), order.getUserId()), "order.taken");
            gift[0] = couponDAO.findGiftCoupon(conn, order.getUserId(), order.getOrderId());
            require(gift[0] == null || couponDAO.removeGiftCoupon(conn, order.getUserId(), order.getOrderId()), "order.giftused");
            giveBack(conn, order);
        });
        return gift[0];
    }

    /** Undoes a cancellation: the order is active again and is paid once more. */
    public void undoCancel(Order order, Integer giftCouponId) throws SQLException {
        Transaction.run(conn -> {
            new UserDAO().lockActive(conn, order.getUserId());
            require(orderDAO.restoreOrder(conn, order.getOrderId(), order.getUserId()), "order.taken");
            reapplyCharges(conn, order, giftCouponId);
        });
    }

    /**
     * Rejects a waiting order on behalf of a seller and refunds payment, stock and coupon to the buyer.
     * An order that also contains other sellers' products cannot be rejected by one of them.
     *
     * @param sellerId signed-in seller
     * @param order    order that no carrier has accepted yet
     * @param reason   note for the customer
     * @return coupon ID of any removed gift coupon (for undo), or null
     */
    public Integer rejectOrderBySeller(int sellerId, Order order, String reason) throws SQLException {
        new UserDAO().requireSeller(sellerId);
        Integer[] gift = new Integer[1];
        Transaction.run(conn -> {
            orderDAO.lockUser(conn, order.getUserId());
            require(orderDAO.ownsWholeOrder(conn, order.getOrderId(), sellerId), "order.shared");
            require(orderDAO.rejectOrder(conn, order.getOrderId(), reason), "order.taken");
            gift[0] = couponDAO.findGiftCoupon(conn, order.getUserId(), order.getOrderId());
            // A gift that is already spent stays spent, so undo must not hand out a second one.
            if (gift[0] != null && !couponDAO.removeGiftCoupon(conn, order.getUserId(), order.getOrderId())) gift[0] = null;
            giveBack(conn, order);
        });
        return gift[0];
    }

    /** Undoes a seller rejection: restores the order status and re-applies stock/payment. */
    public void undoRejectBySeller(int sellerId, Order order, Integer giftCouponId) throws SQLException {
        new UserDAO().requireSeller(sellerId);
        Transaction.run(conn -> {
            orderDAO.lockUser(conn, order.getUserId());
            require(orderDAO.restoreRejectedOrder(conn, order.getOrderId()), "order.taken");
            reapplyCharges(conn, order, giftCouponId);
        });
    }

    /** Returns an undelivered order back to the seller and refunds payment, stock, and coupon to the buyer. */
    public Integer returnUndelivered(int carrierId, Order order) throws SQLException {
        Integer[] gift = new Integer[1];
        Transaction.run(conn -> {
            orderDAO.lockUser(conn, order.getUserId());
            require(orderDAO.returnUndeliveredOrder(conn, carrierId, order.getOrderId()), "order.taken");
            gift[0] = couponDAO.findGiftCoupon(conn, order.getUserId(), order.getOrderId());
            if (gift[0] != null && !couponDAO.removeGiftCoupon(conn, order.getUserId(), order.getOrderId())) gift[0] = null;
            giveBack(conn, order);
        });
        return gift[0];
    }

    /** Undoes a carrier return of an undelivered order. */
    public void undoReturnUndelivered(int carrierId, Order order, Integer giftCouponId) throws SQLException {
        Transaction.run(conn -> {
            orderDAO.lockUser(conn, order.getUserId());
            require(orderDAO.restoreUndeliveredReturn(conn, carrierId, order.getOrderId()), "order.taken");
            reapplyCharges(conn, order, giftCouponId);
        });
    }

    private void reapplyCharges(Connection conn, Order order, Integer giftCouponId) throws SQLException {
        int userId = order.getUserId();
        for (OrderItem item : order.getItems()) {
            if (!orderDAO.decrementStock(conn, item.getProductId(), item.getSelectedSize(), item.getQuantity())) {
                throw new IllegalStateException(I18n.t("err.stock", item.getDisplayName()));
            }
        }
        if ("WALLET".equals(order.getPaymentMethod())) {
            walletCardDAO.chargeWalletInTx(conn, userId, order.getTotalAmount(), I18n.t("tx.order"));
        } else if (order.getCardId() != null) {
            walletCardDAO.chargeSavedCardInTx(conn, userId, order.getCardId(), order.getTotalAmount(), true);
        }
        if (order.getUserCouponId() != null) {
            require(couponDAO.markCouponAsUsedAtomically(conn, order.getUserCouponId(), userId), "err.coupon");
        }
        if (giftCouponId != null) couponDAO.addGiftCoupon(conn, userId, giftCouponId, order.getOrderId());
    }

    /** Processes a buyer's post-delivery return request: refunds payment, restores stock, and reverses seller payout. */
    public Integer returnDeliveredOrder(Order order, String reason) throws SQLException {
        Integer[] gift = new Integer[1];
        Transaction.run(conn -> {
            new UserDAO().lockActive(conn, order.getUserId());
            require(orderDAO.returnDeliveredOrder(conn, order.getOrderId(), order.getUserId(), reason), "order.taken");
            gift[0] = couponDAO.findGiftCoupon(conn, order.getUserId(), order.getOrderId());
            // The customer decides about this return, so a gift that is already spent cannot be kept for free.
            require(gift[0] == null || couponDAO.removeGiftCoupon(conn, order.getUserId(), order.getOrderId()), "order.giftused.return");
            giveBack(conn, order);
        });
        return gift[0];
    }

    /** Undoes a post-delivery return request. */
    public void undoReturnDelivered(Order order, Integer giftCouponId) throws SQLException {
        Transaction.run(conn -> {
            new UserDAO().lockActive(conn, order.getUserId());
            require(orderDAO.restoreDeliveredReturn(conn, order.getOrderId(), order.getUserId()), "order.taken");
            reapplyCharges(conn, order, giftCouponId);
        });
    }

    /** Admin cancels and refunds any unfinished active order. */
    public Integer adminCancelOrder(Order order, String note) throws SQLException {
        Integer[] gift = new Integer[1];
        Transaction.run(conn -> {
            orderDAO.lockUser(conn, order.getUserId());
            require(orderDAO.adminCancelOrder(conn, order.getOrderId(), note), "order.taken");
            gift[0] = couponDAO.findGiftCoupon(conn, order.getUserId(), order.getOrderId());
            if (gift[0] != null && !couponDAO.removeGiftCoupon(conn, order.getUserId(), order.getOrderId())) gift[0] = null;
            giveBack(conn, order);
        });
        return gift[0];
    }

    /** Undoes an admin order cancellation. */
    public void undoAdminCancel(Order order, Integer giftCouponId) throws SQLException {
        Transaction.run(conn -> {
            orderDAO.lockUser(conn, order.getUserId());
            require(orderDAO.restoreAdminCancel(conn, order.getOrderId(), order.getDeliveryNote()), "order.taken");
            reapplyCharges(conn, order, giftCouponId);
        });
    }

    /** Sends an order that no carrier has accepted to another address and corrects its invoice. */
    public void changeAddress(Order order, String oldAddress, String newAddress) throws SQLException {
        changeAddress(order, oldAddress, newAddress, null, "order.address.changed");
    }

    /**
     * Undoes an address change; {@code order} still has the address and the delivery note from before.
     * If the address was changed once more, that change has to be undone first.
     */
    public void undoChangeAddress(Order order, String newAddress) throws SQLException {
        changeAddress(order, cleanAddress(newAddress), order.getDeliveryAddress(), order.getDeliveryNote(), "undo.newer");
    }

    /** @param changedKey message if the order no longer has the old address, which the invoice needs too */
    private void changeAddress(Order order, String oldAddress, String newAddress, String note, String changedKey) throws SQLException {
        String address = cleanAddress(newAddress);
        Transaction.run(conn -> {
            new UserDAO().lockActive(conn, order.getUserId());
            require(oldAddress.equals(orderDAO.lockAddress(conn, order.getOrderId())), changedKey);
            require(orderDAO.updateAddress(conn, order.getOrderId(), order.getUserId(), address, note), "order.taken");
            orderDAO.updateInvoiceAddress(conn, order.getOrderId(), oldAddress, address);
        });
    }

    /** Returns the payment, the used coupon and the stock of an order. */
    private void giveBack(Connection conn, Order order) throws SQLException {
        int userId = order.getUserId();
        if (order.getUserCouponId() != null) couponDAO.markCouponAsUnused(conn, order.getUserCouponId(), userId);
        if ("WALLET".equals(order.getPaymentMethod())) {
            walletCardDAO.refundWalletInTx(conn, userId, order.getTotalAmount(), I18n.t("tx.refund", order.getOrderId()));
        } else if (order.getCardId() != null) {
            // Cards that were not saved have no limit in our database, so there is nothing to raise.
            walletCardDAO.refundSavedCardInTx(conn, userId, order.getCardId(), order.getTotalAmount());
        }
        for (OrderItem item : order.getItems()) {
            orderDAO.incrementStock(conn, item.getProductId(), item.getSelectedSize(), item.getQuantity());
        }
    }

    /** Checks an address and puts it on one line, as the invoice and the lists show it. */
    private static String cleanAddress(String address) {
        if (address == null || address.isBlank()) throw new IllegalArgumentException(I18n.t("err.address.empty"));
        String clean = address.trim().replaceAll("\\s+", " ");
        if (clean.length() > 500) throw new IllegalArgumentException(I18n.t("err.address.long"));
        return clean;
    }

    private static void require(boolean done, String messageKey) {
        if (!done) throw new IllegalStateException(I18n.t(messageKey));
    }

    private LockedProduct lockProduct(Connection conn, int productId, int qty) throws SQLException {
        String sql = "SELECT p.name, p.name_en, CONCAT(u.name, ' ', u.surname) AS seller_name, p.main_category, p.price, p.stock_threshold, p.vat_rate, p.stock, "
                + "(p.is_active AND NOT u.is_banned AND u.role = 'SELLER') AS on_sale "
                + "FROM products p JOIN users u ON u.user_id = p.seller_id WHERE p.product_id = ? FOR UPDATE OF p";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setInt(1, productId);
            try (ResultSet rs = s.executeQuery()) {
                if (!rs.next() || !rs.getBoolean("on_sale")) {
                    throw new IllegalStateException(I18n.t("err.product.gone"));
                }
                int stock = rs.getInt("stock");
                if (stock < qty) {
                    throw new IllegalStateException(I18n.t("err.stock", I18n.pick(rs.getString("name"), rs.getString("name_en"))));
                }
                LockedProduct lp = new LockedProduct();
                lp.productId = productId;
                lp.name = rs.getString("name");
                lp.nameEn = rs.getString("name_en");
                lp.sellerName = rs.getString("seller_name");
                lp.mainCategory = rs.getString("main_category");
                lp.basePrice = rs.getBigDecimal("price");
                lp.stockThreshold = rs.getInt("stock_threshold");
                lp.vatRate = rs.getBigDecimal("vat_rate");
                lp.stock = stock;
                return lp;
            }
        }
    }

    private static class LockedProduct {
        int productId;
        String name;
        String nameEn;
        String sellerName;
        String mainCategory;
        BigDecimal basePrice;
        int stockThreshold;
        BigDecimal vatRate;
        int stock;
    }
}
