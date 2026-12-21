package MainApp.controller;

import MainApp.dao.GameDao;
import MainApp.util.ModalPositioning;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.List;

/** Report form: choose the round, the problem type and describe what happened. */
public class ReportController {

    @FXML private ComboBox<String> roundBox;
    @FXML private ComboBox<String> typeBox;
    @FXML private TextArea messageArea;
    @FXML private Label errorLabel;

    private List<GameRoundResult> results = List.of();
    private int userId;
    private Stage stage;

    void init(List<GameRoundResult> results, int userId) {
        this.results = results == null ? List.of() : List.copyOf(results);
        this.userId = userId;

        List<String> rounds = new ArrayList<>();
        for (GameRoundResult result : this.results) {
            rounds.add("Round " + result.roundNumber() + "  ·  " + result.movieTitle());
        }
        roundBox.getItems().setAll(rounds);
        if (!rounds.isEmpty()) {
            roundBox.getSelectionModel().select(0);
        }
        typeBox.getItems().setAll("Broken file", "Wrong answer", "Bad hint",
                "Inappropriate content", "Other");
        typeBox.getSelectionModel().select(0);
        errorLabel.setText("");
    }

    void setStage(Stage value) {
        stage = value;
    }

    @FXML
    void onCancel() {
        if (stage != null) {
            stage.close();
        }
    }

    @FXML
    void onSubmit() {
        int index = roundBox.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= results.size()) {
            errorLabel.setText("Choose the round you want to report.");
            return;
        }
        String text = messageArea.getText();
        if (text == null || text.trim().length() < 5) {
            errorLabel.setText("Please write at least 5 characters.");
            messageArea.requestFocus();
            return;
        }
        GameRoundResult round = results.get(index);
        String key = switch (typeBox.getValue() == null ? "" : typeBox.getValue()) {
            case "Wrong answer" -> "wrong_answer";
            case "Bad hint" -> "bad_hint";
            case "Inappropriate content" -> "inappropriate";
            case "Other" -> "other";
            default -> "broken_file";
        };
        Stage parent = stage;
        try {
            GameDao.insertReport(userId > 0 ? userId : GameDao.currentUserId(),
                    round.contentId(), round.sceneId(), key, text.trim());
        } catch (Exception e) {
            errorLabel.setText("Could not send report: "
                    + (e.getMessage() == null ? "please try again." : e.getMessage()));
            return;
        }
        if (parent != null) {
            parent.close();
        }
        Alert alert = new Alert(Alert.AlertType.INFORMATION, "Report sent. Thank you!");
        alert.setHeaderText(null);
        ModalPositioning.configureDialog(alert,
                parent != null && parent.getOwner() != null
                        ? parent.getOwner() : ModalPositioning.focusedOwner());
        alert.showAndWait();
    }
}
