package controller;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import ui.Navigator;
import ui.Page;
import ui.Ui;
import util.I18n;
import util.SmoothScroll;

/**
 * Company page: what HepsiTrend is, who made it and which libraries it uses.
 */
public class AboutController implements Page {

    /** Group members; the text key describes their part of the project. */
    private static final String[][] TEAM = {
        {"Ada Kılıçarslan", "AK", "about.team.1"},
        {"Ramazan Eray Yanlı", "RY", "about.team.2"},
        {"Yunus Nadir Korkut", "YK", "about.team.3"},
        {"İrem Nur Karahan", "İK", "about.team.4"}
    };
    private static final String[][] LICENCES = {
        {"JavaFX 17", "GPL v2 + Classpath Exception"},
        {"MySQL Connector/J 8.4", "GPL v2 + Universal FOSS Exception"},
        {"OpenPDF 1.3", "LGPL 2.1 / MPL 2.0"},
        {"bcrypt 0.10, bytes 1.5", "Apache License 2.0"},
        {"TwelveMonkeys ImageIO 3.15", "BSD 3-Clause"},
        {"Leffa", "MIT"}
    };

    @FXML private ScrollPane scroll;
    @FXML private HBox hero;
    @FXML private HBox teamRow;
    @FXML private VBox teamBox;
    @FXML private VBox licenceBox;
    @FXML private VBox licenceTable;

    @FXML
    public void initialize() {
        Region photo = Ui.photo("about_hero.jpg", 0);
        photo.setPrefWidth(420);
        photo.setMinWidth(260);
        hero.getChildren().add(photo);
        for (String[] member : TEAM) {
            StackPane initials = new StackPane(Ui.label(member[1], "about-initials"));
            initials.getStyleClass().add("about-avatar");
            initials.setMaxWidth(52);
            VBox card = new VBox(8, initials, Ui.label(member[0], "strong"), Ui.label(I18n.t(member[2]), "muted"));
            card.getStyleClass().add("about-card");
            card.setPrefWidth(100);
            HBox.setHgrow(card, Priority.ALWAYS);
            teamRow.getChildren().add(card);
        }
        for (String[] licence : LICENCES) {
            HBox row = new HBox(16, Ui.label(licence[0], "strong"), Ui.spacer(), Ui.label(licence[1], "muted"));
            row.getStyleClass().add("about-licence");
            licenceTable.getChildren().add(row);
        }
    }

    /** Scrolls to a part of the page: "team", "licences" or anything else for the beginning. */
    public void show(String section) {
        Node target = "team".equals(section) ? teamBox : "licences".equals(section) ? licenceBox : null;
        if (target != null) Platform.runLater(() -> SmoothScroll.to(scroll, target));
    }

    @Override
    public void refresh() {
        // The texts of this page do not change.
    }

    @FXML
    public void openShop() {
        Navigator.go(Navigator.getCurrentUser().getHomePage());
    }
}
