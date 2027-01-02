package controller;

import dao.SocialGameDAO;
import dao.UserDAO;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.fxml.FXML;
import javafx.geometry.Point2D;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;
import model.User;
import service.game.GiftRain;
import ui.CourierGrandpa;
import ui.Navigator;
import ui.Ui;
import util.I18n;
import util.Motion;

import java.io.File;
import java.util.Random;

/**
 * Draws the game Gift Rain. The points are saved before the animation starts, so closing the page changes nothing.
 */
public class GiftRainController {

    /** Pictures of the products, from the most common to the rarest one. */
    private static final int[] PICTURES = {31, 20, 15, 61, 54, 62, 35, 46};
    /** Background of every product, which makes equal ones easy to find. */
    private static final Color[] TINTS = {
        Color.web("#DCE6EC"), Color.web("#F6DDE8"), Color.web("#F7E6BE"), Color.web("#CFE0F5"),
        Color.web("#E9DFD0"), Color.web("#F3CFCF"), Color.web("#D8D3E6"), Color.web("#CFE6D4")};
    private static final Color BOARD = Color.web("#4A1C08");
    private static final Color HOLE = Color.web("#5E260D");
    private static final Color GOLD = Color.web("#F2C14B");
    private static final Color ORANGE = Color.web("#F27A1A");

    /** Width of the board and of the courier beside it, both compared with the height. */
    private static final double BOARD_RATIO = 1.16, COURIER_RATIO = 0.4;

    /** Parts of the animation of one step. */
    private enum Phase { REST, FALL, SHOW, POP, BOOST }

    @FXML private StackPane area;
    @FXML private Canvas board;
    @FXML private VBox side;
    @FXML private Label statusLabel;
    @FXML private Label turnsLabel;
    @FXML private Label pointsLabel;
    @FXML private Button playButton;

    private final SocialGameDAO dao = new SocialGameDAO();
    private final User user = Navigator.getCurrentUser();
    private final Random random = new Random();
    private final Image[] pictures = new Image[PICTURES.length];
    private final DoubleProperty progress = new SimpleDoubleProperty();
    private Phase phase = Phase.REST;
    private GiftRain game;
    private GiftRain.Step step;
    private int points;
    private Timeline line = new Timeline();

    @FXML
    public void initialize() {
        Ui.addGamePhoto(side, statusLabel, "game_giftrain.jpg", 206);
        for (int i = 0; i < PICTURES.length; i++) {
            String file = new File("GroupImages28/product_" + PICTURES[i] + ".png").toURI().toString();
            pictures[i] = trim(new Image(file, 360, 270, true, true));
        }
        // Before the first turn the board shows products that do not match.
        GiftRain example = new GiftRain(random);
        step = example.getSteps().get(example.getSteps().size() - 1);

        progress.addListener(o -> draw());
        area.widthProperty().addListener(o -> resize());
        area.heightProperty().addListener(o -> resize());
        board.sceneProperty().addListener((obs, old, scene) -> {
            if (scene == null && phase != Phase.REST) skip();
        });
        statusLabel.setText(I18n.t("giftrain.start"));
        Ui.attempt(this::showTurns);
    }

    /** Cuts the transparent edges off, so that narrow products fill their tile too. */
    private static Image trim(Image image) {
        int left = (int) image.getWidth(), top = (int) image.getHeight(), right = 0, bottom = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (image.getPixelReader().getColor(x, y).getOpacity() < 0.3) continue;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
            }
        }
        if (right < left || bottom < top) return image;
        return new WritableImage(image.getPixelReader(), left, top, right - left + 1, bottom - top + 1);
    }

    private void resize() {
        double ratio = BOARD_RATIO + COURIER_RATIO;
        double height = Math.min(area.getHeight(), area.getWidth() / ratio);
        board.setHeight(Math.max(1, height));
        board.setWidth(Math.max(1, height * ratio));
        draw();
    }

    private void showTurns() throws Exception {
        int left = Math.max(0, GiftRain.DAILY_TURNS - dao.countGiftRainTurns(user.getUserId()));
        turnsLabel.setText(I18n.t("giftrain.turns", left, GiftRain.DAILY_TURNS));
        playButton.setDisable(left == 0);
        if (left == 0 && game == null) statusLabel.setText(I18n.t("giftrain.over"));
    }

    @FXML
    public void play() {
        Ui.attempt(() -> {
            new UserDAO().requireActive(user.getUserId());
            GiftRain next = new GiftRain(random);
            if (!dao.recordGiftRain(user.getUserId(), next.isWin(), next.getPoints(), GiftRain.DAILY_TURNS)) {
                showTurns();
                statusLabel.setText(I18n.t("giftrain.over"));
                return;
            }
            showTurns();
            playButton.setDisable(true);
            game = next;
            points = 0;
            pointsLabel.setText("");
            statusLabel.setText(I18n.t("giftrain.falling"));
            showStep(0);
        });
    }

    /** Lets the products of a step fall, shows the equal ones and removes them. */
    private void showStep(int number) {
        step = game.getSteps().get(number);
        animate(Phase.FALL, number == 0 ? 900 : 600, () -> {
            if (step.getPoints() == 0) {
                // At the end of a won turn the lightning strikes the multiplier boxes.
                if (game.isWin() && game.getMultiplier() > 1) animate(Phase.BOOST, 1100, this::end);
                else end();
                return;
            }
            points += step.getPoints();
            pointsLabel.setText(I18n.t("giftrain.sum", points));
            Motion.pulse(pointsLabel);
            animate(Phase.SHOW, 900, () -> animate(Phase.POP, 300, () -> showStep(number + 1)));
        });
    }

    /** Goes to the end of the turn when the page is left; the points are already saved. */
    private void skip() {
        line.stop();
        step = game.getSteps().get(game.getSteps().size() - 1);
        points = game.getSteps().stream().mapToInt(GiftRain.Step::getPoints).sum();
        pointsLabel.setText(points == 0 ? "" : I18n.t("giftrain.sum", points));
        end();
    }

    private void end() {
        phase = Phase.REST;
        draw();
        if (game.isWin()) {
            if (game.getMultiplier() > 1) pointsLabel.setText(I18n.t("giftrain.multiplied", points, game.getMultiplier()));
            statusLabel.setText(I18n.t("giftrain.win", game.getPoints()));
        } else {
            statusLabel.setText(I18n.t("giftrain.none", game.getPoints()));
        }
        Motion.pulse(statusLabel);
        Ui.attempt(this::showTurns);
        GamesController.showPoints(user);
    }

    private void animate(Phase next, double ms, Runnable done) {
        phase = next;
        progress.set(0);
        line = new Timeline(new KeyFrame(Duration.millis(ms), new KeyValue(progress, 1, Interpolator.LINEAR)));
        line.setOnFinished(e -> done.run());
        line.play();
    }

    private void draw() {
        GraphicsContext g = board.getGraphicsContext2D();
        double height = board.getHeight(), width = height * BOARD_RATIO;
        double frame = height * 0.025;
        double w = (width - frame * 2) / GiftRain.COLUMNS, h = (height - frame * 2) / GiftRain.ROWS;
        g.clearRect(0, 0, board.getWidth(), height);
        g.setFill(BOARD);
        g.fillRoundRect(0, 0, width, height, frame * 2, frame * 2);
        g.setFill(HOLE);
        for (int c = 0; c < GiftRain.COLUMNS; c++) {
            for (int r = 0; r < GiftRain.ROWS; r++) tile(g, frame + c * w, frame + r * h, w, h);
        }

        g.save();
        g.beginPath();
        g.rect(frame, frame, width - frame * 2, height - frame * 2);
        g.clip();
        for (int c = 0; c < GiftRain.COLUMNS; c++) {
            for (int r = 0; r < GiftRain.ROWS; r++) {
                cell(g, step.getCell(c, r), step.isMatched(c, r), frame + c * w, frame + position(c, r) * h, w, h);
            }
        }
        g.restore();

        double size = height * 0.68;
        Point2D tip = CourierGrandpa.draw(g, width + height * 0.07, height - size, size, lift());
        double t = progress.get();
        if ((phase != Phase.SHOW && phase != Phase.BOOST) || t < 0.25 || t > 0.8) return;
        g.setGlobalAlpha(Math.min(1, (0.8 - t) * 5));
        for (int c = 0; c < GiftRain.COLUMNS; c++) {
            for (int r = 0; r < GiftRain.ROWS; r++) {
                boolean target = phase == Phase.SHOW ? step.isMatched(c, r) : step.getCell(c, r) < 0;
                if (!target) continue;
                CourierGrandpa.bolt(g, tip, frame + (c + 0.5) * w, frame + (r + 0.5) * h, height * 0.006, c * 10 + r);
            }
        }
        g.setGlobalAlpha(1);
    }

    /** @return how far the courier has raised his umbrella, from 0 to 1 */
    private double lift() {
        double t = progress.get();
        if (phase == Phase.SHOW) return Math.min(1, t * 4);
        if (phase == Phase.POP) return 1 - t;
        if (phase == Phase.BOOST) return Math.min(1, Math.min(t, 1 - t) * 4);
        return 0;
    }

    /** @return row in which a cell stands at this moment of its fall */
    private double position(int column, int row) {
        if (phase != Phase.FALL) return row;
        // The columns start one after another.
        double wait = column * 0.06;
        double t = Math.min(1, Math.max(0, (progress.get() - wait) / (1 - 0.06 * (GiftRain.COLUMNS - 1))));
        return step.getFrom(column, row) + (row - step.getFrom(column, row)) * Motion.EASE.interpolate(0.0, 1.0, t);
    }

    private void cell(GraphicsContext g, int cell, boolean matched, double x, double y, double w, double h) {
        double t = progress.get();
        double size = 1;
        g.setGlobalAlpha(1);
        if (matched && phase == Phase.SHOW) size = 1 + 0.07 * Math.sin(t * Math.PI * 3);
        if (matched && phase == Phase.POP) size = 1 - t;
        if (!matched && (phase == Phase.SHOW || phase == Phase.POP)) g.setGlobalAlpha(0.45);

        double cx = x + w / 2, cy = y + h / 2;
        double cw = w * size, ch = h * size;
        if (cell < 0) {
            if (phase == Phase.BOOST) size = 1 + 0.12 * Math.sin(t * Math.PI);
            multiplier(g, -cell, cx, cy, Math.min(w, h) * size * 0.44);
        } else {
            g.setFill(TINTS[cell]);
            tile(g, cx - cw / 2, cy - ch / 2, cw, ch);
            Image picture = pictures[cell];
            double scale = Math.min(cw * 0.84 / picture.getWidth(), ch * 0.84 / picture.getHeight());
            double pw = picture.getWidth() * scale, ph = picture.getHeight() * scale;
            g.drawImage(picture, cx - pw / 2, cy - ph / 2, pw, ph);
        }
        g.setGlobalAlpha(1);
        if (matched && phase == Phase.SHOW) {
            g.setStroke(ORANGE);
            g.setLineWidth(h * 0.05);
            g.strokeRoundRect(cx - cw * 0.46, cy - ch * 0.46, cw * 0.92, ch * 0.92, h * 0.16, h * 0.16);
        }
        if (matched && phase == Phase.POP) sparks(g, cx, cy, h, t);
    }

    private static void tile(GraphicsContext g, double x, double y, double w, double h) {
        g.fillRoundRect(x + w * 0.035, y + h * 0.035, w * 0.93, h * 0.93, h * 0.16, h * 0.16);
    }

    private static void multiplier(GraphicsContext g, int value, double x, double y, double radius) {
        g.setFill(GOLD);
        g.fillOval(x - radius, y - radius, radius * 2, radius * 2);
        g.setFill(ORANGE);
        g.fillOval(x - radius * 0.86, y - radius * 0.86, radius * 1.72, radius * 1.72);
        g.setFill(Color.WHITE);
        g.setFont(Font.font("Arial", FontWeight.BOLD, radius * 0.86));
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        g.fillText("x" + value, x, y);
    }

    /** Small dots that fly away from a product that disappears. */
    private static void sparks(GraphicsContext g, double x, double y, double size, double t) {
        g.setGlobalAlpha(1 - t);
        for (int i = 0; i < 8; i++) {
            double angle = Math.PI / 4 * i;
            double distance = size * (0.15 + 0.45 * t);
            double dot = size * 0.09 * (1 - t * 0.5);
            g.setFill(i % 2 == 0 ? GOLD : ORANGE);
            g.fillOval(x + Math.cos(angle) * distance - dot / 2, y + Math.sin(angle) * distance - dot / 2, dot, dot);
        }
        g.setGlobalAlpha(1);
    }
}
