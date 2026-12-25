package MainApp.controller;

import MainApp.dao.GameDao;
import MainApp.util.ModalPositioning;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import java.util.List;

/** Result page with streaks, per-round breakdown and a light confetti burst. */
public class ResultController {

    @FXML private StackPane rootPane;
    @FXML private Label lblSubtitle;
    @FXML private Label lblScore;
    @FXML private Label lblCorrect;
    @FXML private Label lblStreak;
    @FXML private Label lblHints;
    @FXML private VBox roundsBox;
    @FXML private Pane confettiLayer;
    @FXML private Label lblPerfect;

    private GameHost host;
    private List<GameRoundResult> results;
    private int userId;
    private Timeline confetti;

    public void init(GameHost host, List<GameRoundResult> results, int totalRounds,
                     int score, int correct, int streak, int hints, int seconds, int userId) {
        this.host = host;
        this.results = results;
        this.userId = userId;

        lblScore.setText(String.valueOf(score));
        lblCorrect.setText(correct + " / " + totalRounds);
        lblStreak.setText(String.valueOf(streak));
        lblHints.setText(String.valueOf(hints));
        lblSubtitle.setText("Finished in " + seconds + "s · " + (score / 10) + " EXP earned");
        boolean perfect = correct == totalRounds && results.stream().allMatch(GameRoundResult::perfect);
        lblPerfect.setVisible(perfect);
        if (perfect) {
            celebrate();
        }

        roundsBox.getChildren().clear();
        int index = 1;
        for (GameRoundResult result : results) {
            Label name = new Label(index++ + ".  " + result.movieTitle());
            name.setMinWidth(220);
            Label points = new Label("+" + result.points() + " pts");
            points.setStyle("-fx-text-fill: #ffcc17;");
            Label state = new Label(result.correct() ? "CORRECT" : (result.skipped() ? "SKIPPED" : "WRONG"));
            state.setStyle(result.correct() ? "-fx-text-fill: #ffd75e;"
                    : "-fx-text-fill: #e0685c;");
            roundsBox.getChildren().add(new HBox(12, name, points, state));
            HBox.setMargin(name, new Insets(0, 0, 0, 4));
        }
    }

    private void celebrate() {
        confettiLayer.getChildren().clear();
        confetti = new Timeline();
        for (int i = 0; i < 28; i++) {
            Region piece = new Region();
            double size = 4 + (i % 4) * 2;
            piece.setPrefSize(size, size * 1.6);
            piece.setStyle("-fx-background-color: "
                    + (i % 2 == 0 ? "#ffcc17;" : "#c0362c;"));
            piece.setLayoutX((i * 41) % 760);
            piece.setLayoutY(-20);
            confettiLayer.getChildren().add(piece);
            confetti.getKeyFrames().add(new KeyFrame(Duration.millis(1600),
                    new KeyValue(piece.layoutYProperty(), 540)));
        }
        confetti.setOnFinished(e -> confettiLayer.getChildren().clear());
        confetti.playFromStart();
    }

    @FXML
    void onDone() {
        if (confetti != null) {
            confetti.stop();
        }
        host.done();
    }

    @FXML
    void onPlayAgain() {
        if (confetti != null) {
            confetti.stop();
        }
        host.playAgain();
    }

    @FXML
    void onReport() {
        if (results == null || results.isEmpty()) {
            return;
        }
        GameRoundResult first = results.get(0);
        ChoiceBox<String> type = new ChoiceBox<>();
        type.getItems().setAll("Broken file", "Wrong answer", "Bad hint",
                "Inappropriate content", "Other");
        type.setValue("Broken file");
        TextArea message = new TextArea();
        message.setPromptText("What went wrong? (5+ characters)");
        message.setPrefRowCount(4);
        VBox box = new VBox(10, new Label("Report type"), type, new Label("Message"), message);
        box.setPadding(new Insets(16));
        Alert dialog = new Alert(Alert.AlertType.CONFIRMATION);
        dialog.setHeaderText("Report a problem");
        dialog.getDialogPane().setContent(box);
        ModalPositioning.configureDialog(dialog, ModalPositioning.focusedOwner());
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }
        String text = message.getText();
        if (text == null || text.trim().length() < 5) {
            Alert alert = new Alert(Alert.AlertType.INFORMATION,
                    "Please write at least 5 characters.");
            ModalPositioning.configureDialog(alert, ModalPositioning.focusedOwner());
            alert.showAndWait();
            return;
        }
        String key = switch (type.getValue()) {
            case "Wrong answer" -> "wrong_answer";
            case "Bad hint" -> "bad_hint";
            case "Inappropriate content" -> "inappropriate";
            case "Other" -> "other";
            default -> "broken_file";
        };
        try {
            // A celebrity round has no scene; scene_id 0 would break its foreign key.
            Integer sceneId = first.sceneId() > 0 ? first.sceneId() : null;
            GameDao.insertReport(userId > 0 ? userId : GameDao.currentUserId(),
                    first.contentId(), sceneId, key, text.trim());
            Alert alert = new Alert(Alert.AlertType.INFORMATION, "Report sent. Thank you!");
            ModalPositioning.configureDialog(alert, ModalPositioning.focusedOwner());
            alert.showAndWait();
        } catch (Exception e) {
            Alert alert = new Alert(Alert.AlertType.ERROR,
                    "Could not send report: " + e.getMessage());
            ModalPositioning.configureDialog(alert, ModalPositioning.focusedOwner());
            alert.showAndWait();
        }
    }
}
