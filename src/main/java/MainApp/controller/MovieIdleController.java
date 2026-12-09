package MainApp.controller;

import MainApp.dao.CatalogDao;
import MainApp.util.Navigator;
import MainApp.util.Session;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;

/** Movie mode idle screen; Play opens the game-settings modal. */
public class MovieIdleController {

    @FXML private Label userLabel;
    @FXML private Label infoLabel;
    @FXML private Button playButton;

    @FXML
    void initialize() {
        userLabel.setText(Session.displayName());
        try {
            int count = CatalogDao.movies("movie", 100).size();
            infoLabel.setText(count + " playable movies in the library");
            playButton.setDisable(count == 0);
        } catch (Exception e) {
            infoLabel.setText("Could not load library: " + e.getMessage());
            playButton.setDisable(true);
        }
    }

    @FXML
    void play() {
        GameHost.openSetup();
    }

    @FXML
    void howTo() {
        new Alert(Alert.AlertType.INFORMATION,
                "Each round plays a short movie scene. Guess the title before the timer ends.\n\n"
                        + "Hint: -1,500 pts   ·   More timeline: -1,000 / -1,500 pts\n"
                        + "Another scene: -1,500 pts (timer resets to 3s)\n"
                        + "Perfect round: 10,000 pts").showAndWait();
    }

    @FXML
    void back() {
        Navigator.go("cards");
    }
}
