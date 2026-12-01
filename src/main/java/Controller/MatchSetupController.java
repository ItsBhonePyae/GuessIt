package Controller;

import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.ToggleButton;
import javafx.util.StringConverter;

/** Lets the player pick the match length, the round timer and the answer mode. */
public class MatchSetupController {

    @FXML private ToggleButton choiceToggle, searchToggle;
    @FXML private Spinner<Integer> roundsSpinner;
    @FXML private ComboBox<Integer> secondsBox;
    @FXML private Label lblAvailable, errorLabel;
    @FXML private Button startButton;

    private MovieMatchApp host;
    private int maxRounds;

    public void init(MovieMatchApp host, int maxRounds) {
        this.host = host;
        this.maxRounds = maxRounds;

        if (maxRounds <= 0) {
            startButton.setDisable(true);
            lblAvailable.setText("No playable movies yet. Add a movie with its scenes in Asset Management first.");
            return;
        }

        roundsSpinner.setValueFactory(
                new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 10, Math.min(3, maxRounds)));
        roundsSpinner.setEditable(false);
        roundsSpinner.valueProperty().addListener((o, a, b) -> updateNote());

        secondsBox.getItems().setAll(30, 45, 60, 90, 120);
        secondsBox.setValue(60);
        secondsBox.setConverter(new StringConverter<>() {
            @Override public String toString(Integer value) {
                return value == null ? "" : value + " seconds";
            }
            @Override public Integer fromString(String text) {
                return 60;
            }
        });
        updateNote();
    }

    private void updateNote() {
        Integer value = roundsSpinner.getValue();
        int requested = value == null ? 1 : value;
        if (requested <= maxRounds) {
            lblAvailable.setText(requested + (requested == 1 ? " round" : " rounds")
                    + " · " + maxRounds + (maxRounds == 1 ? " playable movie" : " playable movies")
                    + " · no movie repeats in this match.");
        } else {
            lblAvailable.setText("Only " + maxRounds + (maxRounds == 1 ? " playable movie"
                    : " playable movies") + " available. Extra rounds reshuffle the deck —"
                    + " no movie repeats back-to-back.");
        }
    }

    @FXML
    private void onStart() {
        if (host == null || maxRounds <= 0) return;
        Integer rounds = roundsSpinner.getValue();
        Integer seconds = secondsBox.getValue();
        String mode = searchToggle.isSelected() ? GameDao.MODE_SEARCH : GameDao.MODE_CHOICE;
        errorLabel.setText("");
        host.startMatch(rounds == null ? 1 : rounds, seconds == null ? 60 : seconds, mode);
    }

    @FXML
    private void onExit() {
        if (host != null) host.exit();
    }
}
