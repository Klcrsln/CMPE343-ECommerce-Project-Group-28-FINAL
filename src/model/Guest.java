package model;

import util.I18n;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Unauthenticated Guest session capable of browsing, fuzzy searching, sorting products, and reading reviews.
 */
public class Guest extends User {

    /** Creates a read-only Guest user instance. */
    public Guest() {
        super(0, "guest", "", I18n.t("guest.name"), I18n.t("guest.surname"), "",
              Role.GUEST, SellerStatus.NONE, BigDecimal.ZERO, 0, false, LocalDateTime.now());
    }

    @Override
    public boolean canShop() {
        return false;
    }
}
