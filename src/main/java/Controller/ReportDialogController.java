package Controller;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.sql.SQLException;
import java.util.List;

/**
 * Modal form used after a match to report a broken clip, a wrong answer or a
 * bad hint. The selected round supplies the movie and the scene ids.
 */
public class ReportDialogController {

    private static final String[] TYPE_LABELS = {
            "Broken file", "Wrong answer", "Bad hint", "Inappropriate content", "Other"
    };
    private static final String[] TYPE_KEYS = {
            "broken_file", "wrong_answer", "bad_hint", "inappropriate", "other"
    };

    @FXML private ComboBox<String> roundBox;
    @FXML private ComboBox<String> typeBox;
    @FXML private Label sceneLabel, errorLabel;
    @FXML private TextArea messageArea;

    private Stage stage;
    private List<GameRoundResult> rounds = List.of();
    private int userId;

    public static void open(Window owner, List<GameRoundResult> rounds, int userId) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    MovieMatchApp.resolveView("Report_Dialog.fxml").toUri().toURL());
            Parent root = loader.load();
            ReportDialogController controller = loader.getController();

            Stage stage = new Stage();
            stage.initOwner(owner);
            stage.initModality(Modality.WINDOW_MODAL);
            stage.initStyle(StageStyle.UNDECORATED);
            stage.setTitle("Report a problem");
            stage.setScene(new Scene(root));
            stage.sizeToScene();
            stage.setOnShown(e -> center(stage, owner));

            controller.stage = stage;
            controller.init(rounds, userId);
            stage.showAndWait();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static void center(Stage stage, Window owner) {
        if (owner == null) return;
        stage.setX(owner.getX() + (owner.getWidth() - stage.getWidth()) / 2);
        stage.setY(owner.getY() + (owner.getHeight() - stage.getHeight()) / 2);
    }

    private void init(List<GameRoundResult> rounds, int userId) {
        this.rounds = List.copyOf(rounds);
        this.userId = userId;

        typeBox.getItems().setAll(TYPE_LABELS);
        typeBox.setValue(TYPE_LABELS[0]);

        for (GameRoundResult result : this.rounds) {
            roundBox.getItems().add("Round " + result.roundNumber() + " — " + result.movieTitle());
        }
        if (!roundBox.getItems().isEmpty()) {
            roundBox.setValue(roundBox.getItems().get(0));
        }
        roundBox.valueProperty().addListener((o, a, b) -> updateSceneLabel());
        updateSceneLabel();
    }

    private void updateSceneLabel() {
        int index = roundBox.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= rounds.size()) {
            sceneLabel.setText("");
            return;
        }
        GameRoundResult result = rounds.get(index);
        sceneLabel.setText("Scene " + result.sceneNumber() + " of " + result.scenesViewed()
                + "   ·   Movie: " + result.movieTitle());
    }

    @FXML
    private void onSubmit() {
        int index = roundBox.getSelectionModel().getSelectedIndex();
        if (index < 0 || index >= rounds.size()) {
            errorLabel.setText("Pick the round the problem belongs to.");
            return;
        }
        String message = messageArea.getText() == null ? "" : messageArea.getText().trim();
        if (message.length() < 5) {
            errorLabel.setText("Please describe the problem (at least 5 characters).");
            return;
        }

        int typeIndex = Math.max(0, typeBox.getSelectionModel().getSelectedIndex());
        String type = TYPE_KEYS[Math.min(typeIndex, TYPE_KEYS.length - 1)];
        GameRoundResult result = rounds.get(index);

        try {
            GameDao.insertReport(userId, result.contentId(), result.sceneId(), type, message);
            stage.close();
        } catch (SQLException e) {
            errorLabel.setText("Could not save the report: " + e.getMessage());
        }
    }

    @FXML
    private void onCancel() {
        stage.close();
    }
}
