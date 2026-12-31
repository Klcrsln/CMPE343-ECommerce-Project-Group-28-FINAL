package model;

import java.util.List;

/**
 * Order lifecycle: an order waits in the shared pool as {@code PENDING}; the carrier who accepts it moves it on until {@code DELIVERED}.
 */
public enum OrderStatus {
    PENDING,
    PREPARING,
    ON_THE_WAY,
    DELIVERED,
    UNDELIVERED,
    REJECTED;

    /** The four sequential progress bar steps shown to customers. */
    public static final List<OrderStatus> PROGRESS_STEPS =
            List.of(PENDING, PREPARING, ON_THE_WAY, DELIVERED);

    /**
     * Returns the next lifecycle stage; an undelivered order goes on the way again.
     *
     * @return next order status
     */
    public OrderStatus next() {
        switch (this) {
            case PENDING:
                return PREPARING;
            case PREPARING:
                return ON_THE_WAY;
            case UNDELIVERED:
                return ON_THE_WAY;
            default:
                return DELIVERED;
        }
    }

    /**
     * Returns the previous lifecycle stage for undo operations.
     *
     * @return previous order status
     */
    public OrderStatus previous() {
        switch (this) {
            case DELIVERED:
            case UNDELIVERED:
                return ON_THE_WAY;
            case ON_THE_WAY:
                return PREPARING;
            case PREPARING:
            case PENDING:
            case REJECTED:
            default:
                return PENDING;
        }
    }
}
