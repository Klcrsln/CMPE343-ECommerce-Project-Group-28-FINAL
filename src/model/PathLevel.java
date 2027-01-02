package model;

/**
 * One level of the free reward path with its coupon.
 */
public class PathLevel {
    private final int number;
    private final int pointsNeeded;
    private final Coupon coupon;
    private final boolean claimed;

    public PathLevel(int number, int pointsNeeded, Coupon coupon, boolean claimed) {
        this.number = number;
        this.pointsNeeded = pointsNeeded;
        this.coupon = coupon;
        this.claimed = claimed;
    }

    public int getNumber() { return number; }
    public int getPointsNeeded() { return pointsNeeded; }
    public Coupon getCoupon() { return coupon; }
    public boolean isClaimed() { return claimed; }
}
