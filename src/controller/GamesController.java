package controller;

import dao.SocialGameDAO;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import model.User;
import ui.Navigator;
import ui.Page;
import ui.Ui;
import util.I18n;
import util.Motion;
import util.UndoManager;

/**
 * Game Center: hosts the three games and the rewards tab and shows the user's points.
 */
public class GamesController implements Page {

    private static GamesController active;

    @FXML private Label pointsLabel;
    @FXML private RewardsController rewardsController;
    @FXML private RewardPathController pathController;

    private final SocialGameDAO dao = new SocialGameDAO();
    private final User user = Navigator.getCurrentUser();

    @FXML
    public void initialize() {
        active = this;
    }

    @Override
    public void refresh() throws Exception {
        user.setGamePoints(dao.getUserGamePoints(user.getUserId()));
        String text = I18n.t("games.points", user.getGamePoints());
        if (!text.equals(pointsLabel.getText())) Motion.pulse(pointsLabel);
        pointsLabel.setText(text);
        rewardsController.refresh();
        pathController.refresh();
    }

    /** Shows the points again after a game has changed them, unless another user has signed in meanwhile. */
    static void showPoints(User player) {
        if (active != null && active.user == player && Navigator.getCurrentUser() == player) Ui.attempt(active::refresh);
    }

    /**
     * Saves a finished match and gives the earned points.
     *
     * @param player user who has played the match
     * @param game   name stored in the database
     * @param result {@code WIN} or {@code LOSS}
     * @param points earned points
     * @return message for the player
     */
    static String finish(User player, String game, String result, int points) {
        String message = I18n.t("games." + result, points);
        Ui.attempt(() -> {
            new SocialGameDAO().recordGameMatch(player.getUserId(), game, result, points);
            showPoints(player);
            if (Navigator.getCurrentUser() == player) UndoManager.showInfoToast(message);
        });
        return message;
    }
}
