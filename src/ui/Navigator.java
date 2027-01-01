package ui;

import controller.MainController;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import model.Story;
import model.User;
import util.ThemeManager;
import util.UndoManager;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.function.Consumer;

/**
 * Loads FXML files and moves between windows and pages.
 */
public final class Navigator {

    /** Initial window size required by the project. */
    public static final double WIDTH = 960, HEIGHT = 540;

    private static User currentUser;
    private static MainController shell;

    private Navigator() {
    }

    /** @return signed-in user, or a Guest */
    public static User getCurrentUser() {
        return currentUser;
    }

    /**
     * Prepares a loader for a file in {@code GroupFxml} with the texts of the active language.
     *
     * @param fxml file name without extension
     * @return loader that has already loaded the file
     */
    public static FXMLLoader load(String fxml) {
        try {
            FXMLLoader loader = new FXMLLoader(new File("GroupFxml", fxml + ".fxml").toURI().toURL());
            loader.setResources(util.I18n.bundle());
            loader.load();
            return loader;
        } catch (IOException e) {
            throw new UncheckedIOException(fxml + ".fxml", e);
        }
    }

    /**
     * Opens the login view.
     *
     * @param window window of the closed view, or null at startup
     */
    public static void openLoginWindow(Stage window) {
        currentUser = null;
        shell = null;
        UndoManager.clearSession();
        openWindow("LoginView", "HepsiTrend", window);
    }

    /**
     * Closes the login view and opens the main view for the user's role.
     *
     * @param user  authenticated user or Guest
     * @param window window of the login view
     */
    public static void openMainWindow(User user, Stage window) {
        currentUser = user;
        shell = openWindow("MainView", "HepsiTrend — " + user.getFullName(), window);
        shell.openHome();
    }

    /** Replaces the content of the window, so its size and full screen mode stay the same. */
    private static <T> T openWindow(String fxml, String title, Stage window) {
        FXMLLoader loader = load(fxml);
        if (window != null) {
            window.setTitle(title);
            window.getScene().setRoot(loader.getRoot());
            window.getScene().getRoot().requestFocus();
            return loader.getController();
        }
        Scene scene = new Scene(loader.getRoot(), WIDTH, HEIGHT);
        ThemeManager.apply(scene);
        Stage stage = new Stage();
        stage.setTitle(title);
        stage.setMinWidth(WIDTH);
        stage.setMinHeight(HEIGHT);
        stage.setScene(scene);
        stage.show();
        stage.centerOnScreen();
        scene.getRoot().requestFocus();
        return loader.getController();
    }

    /**
     * Loads the window content again, used after the language changes.
     *
     * @param scene active scene
     * @param fxml  view shown in that scene
     */
    public static void reload(Scene scene, String fxml) {
        FXMLLoader loader = load(fxml);
        scene.setRoot((Parent) loader.getRoot());
        if (loader.getController() instanceof MainController) {
            MainController old = shell;
            shell = loader.getController();
            shell.continueFrom(old);
        }
    }

    /** Adapts the cart to the current stock; returns true if the cart has changed. */
    public static boolean matchStock() {
        return shell.matchStock();
    }

    /** Opens the support chat over the current page. */
    public static void openSupport() {
        shell.openSupport();
    }

    /** Shows stories over the current page, starting with one of them. */
    public static void openStories(List<Story> stories, int start) {
        shell.openStories(stories, start);
    }

    /** Reads the numbers in the header again, for example after messages have been read. */
    public static void updateCounters() {
        shell.updateCounters();
    }

    /** Opens a page of the main window. */
    public static void go(String page) {
        shell.open(page, c -> { });
    }

    /** Returns to the page from which the current one was opened. */
    public static void back() {
        shell.back();
    }

    /**
     * Opens a page and passes data to its controller before it is shown.
     *
     * @param page  page name, for example {@code ProductDetail}
     * @param setup receives the page controller
     * @param <T>   controller type
     */
    public static <T extends Page> void go(String page, Consumer<T> setup) {
        shell.open(page, setup);
    }
}
