package controller;

import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Polyline;
import javafx.util.Duration;
import model.Coupon;
import model.Order;
import service.CheckoutService;
import ui.Navigator;
import ui.Page;
import ui.Ui;
import util.I18n;
import util.Motion;

import java.io.File;

/**
 * Confirmation after checkout: a tick draws itself, then the order and the coupon that was won appear.
 */
public class OrderPlacedController implements Page {

    /** Longer than the tick, so one dash hides or shows it completely. */
    private static final double DASH = 130;

    @FXML private StackPane badge;
    @FXML private Polyline tick;
    @FXML private VBox details;
    @FXML private Label orderLabel;
    @FXML private Label addressLabel;
    @FXML private Label invoiceLabel;
    @FXML private VBox couponCard;
    @FXML private Label couponCode;
    @FXML private Label couponText;

    @FXML
    public void initialize() {
        badge.setScaleX(0);
        badge.setScaleY(0);
        ScaleTransition grow = new ScaleTransition(Duration.millis(520), badge);
        grow.setToX(1);
        grow.setToY(1);
        grow.setInterpolator(Motion.EASE);
        grow.play();

        tick.getStrokeDashArray().setAll(DASH, DASH);
        tick.setStrokeDashOffset(DASH);
        Timeline draw = new Timeline(new KeyFrame(Duration.millis(480), new KeyValue(tick.strokeDashOffsetProperty(), 0, Motion.EASE)));
        draw.setDelay(Duration.millis(380));
        draw.play();
        Motion.stagger(details.getChildren(), 450, 90);
    }

    /**
     * Fills the page with the finished order.
     *
     * @param result  finished checkout
     * @param invoice saved PDF invoice, or null if it could not be written
     */
    public void show(CheckoutService.CheckoutResult result, File invoice) {
        Order order = result.order;
        orderLabel.setText(I18n.t("placed.text", order.getOrderId(), Ui.money(order.getTotalAmount())));
        addressLabel.setText(order.getDeliveryAddress());
        invoiceLabel.setText(invoice == null ? I18n.t("placed.noinvoice") : invoice.getPath());
        Coupon coupon = result.awardedCoupon;
        Ui.show(coupon != null, couponCard);
        if (coupon != null) {
            couponCode.setText(coupon.getCode());
            couponText.setText(I18n.t("placed.coupontext", coupon.getDiscountLabel(), Ui.money(coupon.getMinOrderAmount())));
        }
    }

    @Override
    public void refresh() {
        // Nothing to read again: a finished order does not change on this page.
    }

    @FXML
    public void openOrders() {
        Navigator.go("Orders");
    }

    @FXML
    public void openShop() {
        Navigator.go("Shop");
    }
}
