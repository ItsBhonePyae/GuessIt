package MainApp.controller;

import MainApp.dao.GameDao;
import MainApp.util.ModalPositioning;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.stage.Stage;

import java.util.LinkedHashMap;
import java.util.Map;

/** Game-settings modal — category, rounds, timer and answer mode. */
public class GameSetupController {

    @FXML private Spinner<Integer> roundsSpinner;
    @FXML private ComboBox<Integer> secondsBox;
    @FXML private ToggleButton choiceToggle;
    @FXML private ToggleButton searchToggle;
    @FXML private ToggleGroup modeGroup;
    @FXML private ToggleButton allToggle;
    @FXML private ToggleButton internationalToggle;
    @FXML private ToggleButton domesticToggle;
    @FXML private ToggleGroup categoryGroup;
    @FXML private Label lblAvailable;
    @FXML private Label subtitleLabel;
    @FXML private Label errorLabel;
    @FXML private Button startButton;

    private final Map<String, Integer> counts = new LinkedHashMap<>();
    private GameHost host;
    private Stage stage;
    private String contentType = "movie";
    private String category = "all";
    private boolean ready;

    public void init(GameHost host, Map<String, Integer> counts, String contentType) {
        this.host = host;
        this.counts.clear();
        this.counts.putAll(counts);
        this.contentType = "song".equalsIgnoreCase(contentType) ? "song"
                : "celebrity".equalsIgnoreCase(contentType) ? "celebrity" : "movie";
        if (subtitleLabel != null) {
            subtitleLabel.setText("One " + contentType + " per round. Choose your rounds, timer and answer mode.");
        }
        secondsBox.setItems(javafx.collections.FXCollections.observableArrayList(30, 45, 60, 90, 120));
        secondsBox.setValue(60);
        choiceToggle.setSelected(true);
        errorLabel.setText("");
        if (categoryGroup != null) {
            categoryGroup.selectedToggleProperty().addListener(
                    (observable, oldValue, newValue) -> {
                        if (ready) {
                            applyCategory();
                        }
                    });
        }
        allToggle.setSelected(true);
        ready = true;
        applyCategory();
    }

    public void setStage(Stage value) {
        stage = value;
    }

    /** Updates the catalogue note, round limit and start button for the category. */
    private void applyCategory() {
        category = selectedCategory();
        int available = counts.getOrDefault(category, 0);
        String suffix = "all".equals(category) ? "" : " · " + categoryLabel(category);
        lblAvailable.setText(available + " playable " + plural() + suffix);
        roundsSpinner.setValueFactory(
                new SpinnerValueFactory.IntegerSpinnerValueFactory(
                        1, Math.max(1, Math.min(10, available)),
                        Math.min(3, Math.max(1, available))));
        startButton.setDisable(available == 0);
        if (available == 0 && stage != null) {
            showEmptyAlert();
        }
    }

    private String selectedCategory() {
        if (internationalToggle.isSelected()) {
            return "international";
        }
        if (domesticToggle.isSelected()) {
            return "domestic";
        }
        return "all";
    }

    private static String categoryLabel(String category) {
        return switch (category) {
            case "international" -> "International";
            case "domestic" -> "Domestic";
            default -> "All";
        };
    }

    private String plural() {
        return switch (contentType) {
            case "song" -> "songs";
            case "celebrity" -> "celebrities";
            default -> "movies";
        };
    }

    private void showEmptyAlert() {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("No " + categoryLabel(category) + " assets yet");
        alert.setHeaderText(null);
        alert.setContentText("There are no " + plural()
                + " in the " + categoryLabel(category)
                + " category yet. We will add these later.");
        ModalPositioning.configureDialog(alert, stage);
        alert.showAndWait();
    }

    @FXML
    void onStart() {
        if (host == null || counts.getOrDefault(category, 0) == 0) {
            return;
        }
        String mode = searchToggle.isSelected() ? GameDao.MODE_SEARCH : GameDao.MODE_CHOICE;
        Integer selectedRounds = roundsSpinner.getValue();
        int rounds = selectedRounds == null ? 1 : selectedRounds;
        int seconds = secondsBox.getValue() == null ? 60 : secondsBox.getValue();
        errorLabel.setText("");
        try {
            host.startMatch(rounds, seconds, mode, category);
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
