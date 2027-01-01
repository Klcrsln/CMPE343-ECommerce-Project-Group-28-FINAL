import database.DatabaseInitializer;
import javafx.application.Application;
import javafx.scene.control.Alert;
import javafx.stage.Stage;
import ui.Navigator;

/**
 * JavaFX Application entry point for the HepsiTrend e-commerce application (CMPE 343 Final Project).
 * Launches the initial {@code 960x540} centered authentication interface after checking database connectivity.
 */
public class Main extends Application {

    /**
     * Initializes the primary JavaFX stage with the Login interface ({@code 960x540}, centered on screen).
     *
     * @param primaryStage initial JavaFX stage
     */
    @Override
    public void start(Stage primaryStage) {
        if (!DatabaseInitializer.initialize()) {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Veritabanı Bağlantı Hatası");
            alert.setHeaderText("Veritabanına bağlanılamadı ya da veritabanı eski sürüm.");
            alert.setContentText("Lütfen MySQL servisinin açık olduğundan ve 'mysql -u root < Group28.sql' komutunun çalıştırıldığından emin olun.");
            alert.showAndWait();
            return;
        }
        Navigator.openLoginWindow(null);
    }

    /**
     * Standard main method launching the JavaFX runtime.
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        launch(args);
    }
}
