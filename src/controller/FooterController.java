package controller;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import model.User;
import ui.Navigator;
import ui.Ui;

/**
 * End of the shop pages with the contact and the links to the company and information pages.
 */
public class FooterController {

    @FXML private Hyperlink supportLink;
    @FXML private Hyperlink messagesLink;

    @FXML
    public void initialize() {
        User user = Navigator.getCurrentUser();
        Ui.show(user.canShop() || user.getUserId() == 0, supportLink);
        Ui.show(user.canShop(), messagesLink);
    }

    @FXML
    public void openSupport() {
        Navigator.openSupport();
    }

    @FXML
    public void openMessages() {
        Navigator.go("Messages");
    }

    @FXML
    public void openAbout(ActionEvent e) {
        String section = (String) ((Node) e.getSource()).getUserData();
        Navigator.<AboutController>go("About", page -> page.show(section));
    }

    @FXML
    public void openInfo(ActionEvent e) {
        String topic = (String) ((Node) e.getSource()).getUserData();
        Navigator.<InfoController>go("Info", page -> page.show(topic));
    }
}
