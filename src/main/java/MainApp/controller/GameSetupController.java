package MainApp.controller;

import MainApp.dao.GameDao;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.stage.Stage;

/** Game-settings modal — rounds, timer and answer mode. */
public class GameSetupController {

    @FXML private Spinner<Integer> roundsSpinner;
    @FXML private ComboBox<Integer> secondsBox;
    @FXML private ToggleButton choiceToggle;
    @FXML private ToggleButton searchToggle;
    @FXML private ToggleGroup modeGroup;
    @FXML private Label lblAvailable;
    @FXML private Label errorLabel;
    @FXML private Button startButton;

    private GameHost host;
    private Stage stage;

    public void init(GameHost host, int available, String contentType) {
        this.host = host;
        lblAvailable.setText(available + ("celebrity".equals(contentType)
                ? " playable celebrities" : " playable movies"));
        roundsSpinner.setValueFactory(new javafx.scene.control.SpinnerValueFactory.IntegerSpinnerValueFactory(
                1, Math.max(1, Math.min(10, available)), Math.min(3, Math.max(1, available))));
        secondsBox.setItems(javafx.collections.FXCollections.observableArrayList(30, 45, 60, 90, 120));
        secondsBox.setValue(60);
        choiceToggle.setSelected(true);
        errorLabel.setText("");
        startButton.setDisable(available == 0);
    }

    public void setStage(Stage value) {
        stage = value;
    }

    @FXML
    void onStart() {
        if (host == null) {
            return;
        }
        String mode = searchToggle.isSelected() ? GameDao.MODE_SEARCH : GameDao.MODE_CHOICE;
        Integer selectedRounds = roundsSpinner.getValue();
        int rounds = selectedRounds == null ? 1 : selectedRounds;
        int seconds = secondsBox.getValue() == null ? 60 : secondsBox.getValue();
        errorLabel.setText("");
        try {
            host.startMatch(rounds, seconds, mode);
            if (stage != null) {
                stage.close();
            }
        } catch (RuntimeException e) {
            errorLabel.setText(e.getMessage() == null
                    ? "Could not start the match. Please try again." : e.getMessage());
        }
    }

    @FXML
    void onExit() {
        if (stage != null) {
            stage.close();
        }
        if (host != null) {
            host.exitSetup();
        }
    }
}
