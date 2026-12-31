package util;

import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.text.Font;

import java.io.File;

/**
 * Applies {@code GroupFxml/hepsitrend.css}, dark mode and a font size that grows with the window.
 */
public final class ThemeManager {

    private static final String CSS = new File("GroupFxml/hepsitrend.css").toURI().toString();
    private static final String TITLE_FONT = new File("GroupFxml/fonts.css").toURI().toString();
    private static boolean dark = false;

    private ThemeManager() {
    }

    /** @return true when dark mode is active */
    public static boolean isDarkMode() {
        return dark;
    }

    /**
     * Styles a scene. All sizes in the stylesheet are in {@code em}, so the whole interface scales
     * together when the window is enlarged.
     *
     * @param scene scene to style
     */
    public static void apply(Scene scene) {
        scene.getStylesheets().setAll(CSS);
        if (Font.getFamilies().contains("Didot")) scene.getStylesheets().add(TITLE_FONT);
        scene.widthProperty().addListener((obs, old, width) -> style(scene));
        scene.rootProperty().addListener((obs, old, root) -> style(scene));
        style(scene);
    }

    /**
     * Switches between light and dark mode.
     *
     * @param scene active scene
     */
    public static void toggleDarkMode(Scene scene) {
        dark = !dark;
        style(scene);
    }

    private static void style(Scene scene) {
        Parent root = scene.getRoot();
        double growth = Math.max(0, Math.min(1, (scene.getWidth() - 960) / 960));
        root.setStyle("-fx-font-size: " + (13 + growth * 3.5) + "px;");
        root.getStyleClass().remove("dark");
        if (dark) root.getStyleClass().add("dark");
    }
}
