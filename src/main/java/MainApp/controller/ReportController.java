package MainApp.controller;

import MainApp.dao.GameDao;
import MainApp.util.ModalPositioning;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;

import java.util.List;

/** Report dialog used from the result screen. */
public class ReportController {

    @FXML private ComboBox<String> roundBox;
    @FXML private Label sceneLabel;
    @FXML private ComboBox<String> typeBox;
    @FXML private TextArea messageArea;
    @FXML private Label errorLabel;

    private List<GameRoundResult> results;
    private int userId;
    private int contentId;
    private int sceneId;

    public void init(List<GameRoundResult> results, int userId) {
        this.results = results;
        this.userId = userId;
        typeBox.getItems().setAll("Broken file", "Wrong answer", "Bad hint",
                "Inappropriate content", "Other");
        typeBox.setValue("Broken file");
        for (int i = 0; i < results.size(); i++) {
            roundBox.getItems().add("Round " + (i + 1) + " — " + results.get(i).movieTitle());
        }
        if (!results.isEmpty()) {
            roundBox.setValue(roundBox.getItems().get(0));
        }
        roundBox.setOnAction(e -> updateScene());
        updateScene();
    }

    private void updateScene() {
        int index = roundBox.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= results.size()) {
            return;
        }
        GameRoundResult round = results.get(index);
        contentId = round.contentId();
        sceneId = round.sceneId();
        sceneLabel.setText("Scene " + round.sceneNumber() + " of 3");
    }

    @FXML
    void onSubmit() {
        String message = messageArea.getText();
        if (message == null || message.trim().length() < 5) {
            errorLabel.setText("Please describe the problem in at least 5 characters.");
            return;
        }
        String key = switch (typeBox.getValue()) {
            case "Wrong answer" -> "wrong_answer";
            case "Bad hint" -> "bad_hint";
            case "Inappropriate content" -> "inappropriate";
            case "Other" -> "other";
            default -> "broken_file";
        };
        try {
            GameDao.insertReport(userId > 0 ? userId : GameDao.currentUserId(),
                    contentId, sceneId, key, message.trim());
            Alert alert = new Alert(Alert.AlertType.INFORMATION, "Report sent. Thank you!");
            ModalPositioning.configureDialog(alert, ModalPositioning.focusedOwner());
            alert.showAndWait();
            onCancel();
        } catch (Exception e) {
            errorLabel.setText("Could not send: " + e.getMessage());
        }
    }

    @FXML
    void onCancel() {
        Stage stage = (Stage) messageArea.getScene().getWindow();
        stage.close();
    }
}
