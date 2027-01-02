package controller;

import dao.SocialGameDAO;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ListView;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import model.Coupon;
import model.LeaderboardEntry;
import model.User;
import model.UserCoupon;
import service.CouponService;
import ui.Navigator;
import ui.Page;
import ui.Ui;
import util.I18n;
import util.UndoManager;

/**
 * Leaderboard, coupon shop and the user's own coupons.
 */
public class RewardsController implements Page {

    @FXML private TableView<LeaderboardEntry> leaderboard;
    @FXML private VBox shop;
    @FXML private ListView<String> mine;

    private final SocialGameDAO dao = new SocialGameDAO();
    private final CouponService couponService = new CouponService();
    private final User user = Navigator.getCurrentUser();

    @FXML
    public void initialize() {
        Ui.column(leaderboard, "col.rank", 40, e -> String.valueOf(e.getRank()));
        Ui.column(leaderboard, "col.player", 180, LeaderboardEntry::getFullName);
        Ui.column(leaderboard, "col.wins", 70, e -> String.valueOf(e.getWins()));
        Ui.column(leaderboard, "col.points", 70, e -> String.valueOf(e.getPoints()));
    }

    @Override
    public void refresh() throws Exception {
        leaderboard.getItems().setAll(dao.getLeaderboard());

        shop.getChildren().clear();
        for (Coupon coupon : couponService.getShopCoupons()) {
            Button buy = Ui.button(I18n.t("rewards.buy", coupon.getPointsCost()), "secondary", () -> buy(coupon));
            buy.setDisable(user.getGamePoints() < coupon.getPointsCost());
            VBox text = new VBox(2, Ui.label(coupon.getCode(), "strong"), Ui.label(describe(coupon), "muted"));
            HBox row = new HBox(10, text, Ui.spacer(), buy);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("row");
            shop.getChildren().add(row);
        }

        mine.getItems().clear();
        for (UserCoupon owned : couponService.getAllCoupons(user.getUserId())) {
            Coupon coupon = owned.getCouponDetails();
            mine.getItems().add(coupon.getCode() + "  ·  " + describe(coupon)
                    + (owned.isUsed() ? "  ·  " + I18n.t("rewards.used")
                    : coupon.isActive() ? "" : "  ·  " + I18n.t("rewards.off")));
        }
    }

    static String describe(Coupon coupon) {
        if (coupon.getMinOrderAmount().signum() == 0) return I18n.t("rewards.anycoupon", coupon.getDiscountLabel());
        return I18n.t("rewards.coupon", coupon.getDiscountLabel(), Ui.money(coupon.getMinOrderAmount()));
    }

    private void buy(Coupon coupon) throws Exception {
        int id = couponService.buyCoupon(user.getUserId(), coupon);
        UndoManager.record(user, "COUPON_BUY", I18n.t("done.coupon", coupon.getCode()),
                () -> couponService.undoBuyCoupon(user.getUserId(), id, coupon.getPointsCost()));
    }
}
