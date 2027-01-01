package ui;

import javafx.geometry.Point2D;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

import java.util.Random;

/**
 * Draws the old courier of the game Gift Rain, who throws lightning with his umbrella. He is made of simple shapes
 * on a field of 100 x 200 units.
 */
public final class CourierGrandpa {

    private static final Color SKIN = Color.web("#F1C7A0");
    private static final Color HAIR = Color.web("#F3F0EA");
    private static final Color SHADE = Color.web("#C9C2B8");
    private static final Color COAT = Color.web("#2F7F86");
    private static final Color SLEEVE = Color.web("#276C72");
    private static final Color ORANGE = Color.web("#F27A1A");
    private static final Color DARK_ORANGE = Color.web("#C9551A");
    private static final Color GOLD = Color.web("#F2C14B");
    private static final Color INK = Color.web("#3A2A20");

    private CourierGrandpa() {
    }

    /**
     * Draws the courier.
     *
     * @param x      left edge
     * @param y      top edge
     * @param height height of the figure
     * @param lift   0 if the umbrella stands on the floor, 1 if it is raised
     * @return tip of the umbrella, where the lightning starts
     */
    public static Point2D draw(GraphicsContext g, double x, double y, double height, double lift) {
        double unit = height / 200;
        g.save();
        g.translate(x, y);
        g.scale(unit, unit);
        g.setLineCap(StrokeLineCap.ROUND);
        body(g);
        head(g, lift);
        Point2D tip = arm(g, lift);
        g.restore();
        return new Point2D(x + tip.getX() * unit, y + tip.getY() * unit);
    }

    private static void body(GraphicsContext g) {
        g.setFill(Color.web("#46536A"));
        g.fillRect(33, 145, 15, 45);
        g.fillRect(53, 145, 15, 45);
        g.setFill(Color.web("#6B4226"));
        g.fillRoundRect(25, 186, 24, 12, 11, 11);
        g.fillRoundRect(47, 186, 24, 12, 11, 11);
        g.setFill(COAT);
        g.fillRoundRect(22, 84, 57, 76, 40, 40);
        g.setFill(GOLD);
        for (int i = 0; i < 3; i++) g.fillOval(44, 110 + i * 14, 5, 5);
        // The parcel under his other arm.
        g.setFill(Color.web("#D9A566"));
        g.fillRoundRect(60, 116, 34, 28, 3, 3);
        g.setFill(ORANGE);
        g.fillRect(74, 116, 6, 28);
        line(g, SLEEVE, 13, 73, 98, 86, 122);
        line(g, SLEEVE, 13, 86, 122, 72, 133);
        g.setFill(SKIN);
        g.fillOval(62, 127, 13, 13);
    }

    private static void head(GraphicsContext g, double lift) {
        g.setFill(HAIR);
        g.fillOval(62, 46, 16, 22);
        g.fillOval(22, 48, 12, 18);
        g.setFill(SKIN);
        g.fillOval(26, 34, 46, 50);
        // Scarf
        g.setFill(ORANGE);
        g.fillRoundRect(28, 81, 44, 13, 12, 12);
        g.fillRoundRect(57, 86, 12, 26, 5, 5);
        // Cap with its peak
        g.fillArc(24, 18, 50, 48, 0, 180, ArcType.CHORD);
        g.setFill(DARK_ORANGE);
        g.fillRoundRect(10, 38, 48, 7, 7, 7);
        g.setFill(GOLD);
        g.fillOval(34, 25, 9, 9);
        // Eyes and glasses; the brows rise together with the umbrella.
        g.setFill(INK);
        g.fillOval(35, 53, 4, 5);
        g.fillOval(52, 53, 4, 5);
        g.setStroke(INK);
        g.setLineWidth(1.4);
        g.strokeOval(30, 49, 13, 13);
        g.strokeOval(48, 49, 13, 13);
        g.strokeLine(43, 55, 48, 55);
        double brow = 48 - lift * 2;
        line(g, SHADE, 3, 31, brow, 41, brow - 1);
        line(g, SHADE, 3, 49, brow - 1, 60, brow);
        // Moustache and nose
        g.setFill(HAIR);
        g.setStroke(SHADE);
        g.setLineWidth(1);
        for (int left : new int[]{21, 44}) {
            g.fillOval(left, 65, 26, 12);
            g.strokeOval(left, 65, 26, 12);
        }
        g.setFill(Color.web("#E5A67F"));
        g.fillOval(39, 57, 13, 12);
    }

    /** Draws the arm with the umbrella and returns the tip of the umbrella. */
    private static Point2D arm(GraphicsContext g, double lift) {
        double handX = 14 - 4 * lift, handY = 130 - 48 * lift;
        double angle = 95 + 150 * lift;
        g.save();
        g.translate(handX, handY);
        g.rotate(angle);
        line(g, INK, 3, -10, 0, 62, 0);
        g.setFill(ORANGE);
        g.fillPolygon(new double[]{10, 18, 54, 18, 10}, new double[]{0, -8, 0, 8, 0}, 5);
        g.setFill(DARK_ORANGE);
        g.fillPolygon(new double[]{10, 18, 54}, new double[]{0, 8, 0}, 3);
        g.setFill(GOLD);
        g.fillOval(58, -3, 6, 6);
        g.restore();
        line(g, SLEEVE, 13, 30, 99, handX + 4, handY);
        g.setFill(SKIN);
        g.fillOval(handX - 7, handY - 7, 14, 14);
        double radians = Math.toRadians(angle);
        return new Point2D(handX + 62 * Math.cos(radians), handY + 62 * Math.sin(radians));
    }

    private static void line(GraphicsContext g, Color color, double width, double x1, double y1, double x2, double y2) {
        g.setStroke(color);
        g.setLineWidth(width);
        g.strokeLine(x1, y1, x2, y2);
    }

    /**
     * Draws one lightning bolt.
     *
     * @param seed the same number always gives the same bends, so the bolt does not flicker
     */
    public static void bolt(GraphicsContext g, Point2D from, double toX, double toY, double width, long seed) {
        Random random = new Random(seed);
        int parts = 7;
        double dx = toX - from.getX(), dy = toY - from.getY();
        double[] xs = new double[parts + 1], ys = new double[parts + 1];
        for (int i = 0; i <= parts; i++) {
            // The bends stand across the direction of the bolt; both ends stay in place.
            double bend = i == 0 || i == parts ? 0 : (random.nextDouble() - 0.5) * 0.16;
            xs[i] = from.getX() + dx * i / parts - dy * bend;
            ys[i] = from.getY() + dy * i / parts + dx * bend;
        }
        g.setLineJoin(StrokeLineJoin.ROUND);
        g.setLineCap(StrokeLineCap.ROUND);
        g.setStroke(ORANGE.deriveColor(0, 1, 1, 0.45));
        g.setLineWidth(width * 3);
        g.strokePolyline(xs, ys, parts + 1);
        g.setStroke(GOLD);
        g.setLineWidth(width * 1.7);
        g.strokePolyline(xs, ys, parts + 1);
        g.setStroke(Color.WHITE);
        g.setLineWidth(width * 0.7);
        g.strokePolyline(xs, ys, parts + 1);
    }
}
