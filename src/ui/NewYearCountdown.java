package ui;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import util.I18n;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.temporal.ChronoUnit;

/**
 * Counts down the days, hours, minutes and seconds to the new year; in January it is a greeting.
 */
public class NewYearCountdown extends HBox {

    private final Label[] numbers = new Label[4];

    public NewYearCountdown() {
        super(8);
        getStyleClass().add("countdown");
        setAlignment(Pos.CENTER_LEFT);
        LocalDate today = LocalDate.now();
        if (today.getMonth() == Month.JANUARY) {
            getChildren().add(Ui.label(I18n.t("newyear.happy", today.getYear()), "countdown-greeting"));
            return;
        }
        String[] units = {"newyear.days", "newyear.hours", "newyear.minutes", "newyear.seconds"};
        for (int i = 0; i < units.length; i++) {
            numbers[i] = Ui.label("", "countdown-number");
            VBox box = new VBox(numbers[i], Ui.label(I18n.t(units[i]), "countdown-unit"));
            box.setAlignment(Pos.CENTER);
            box.getStyleClass().add("countdown-box");
            getChildren().add(box);
        }
        Timeline clock = new Timeline(new KeyFrame(Duration.seconds(1), e -> tick()));
        clock.setCycleCount(Animation.INDEFINITE);
        sceneProperty().addListener((obs, old, scene) -> {
            if (scene == null) clock.stop();
            else clock.play();
        });
        tick();
    }

    private void tick() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime midnight = LocalDate.of(now.getYear() + 1, 1, 1).atStartOfDay();
        long seconds = now.getMonth() == Month.JANUARY ? 0 : ChronoUnit.SECONDS.between(now, midnight);
        long[] values = {seconds / 86400, seconds / 3600 % 24, seconds / 60 % 60, seconds % 60};
        for (int i = 0; i < values.length; i++) numbers[i].setText(String.format("%02d", values[i]));
    }
}
