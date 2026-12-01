package Controller;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.List;
import java.util.Locale;

/** Shows the score, the per-round log and the streak after a finished match. */
public class MatchResultController {

    @FXML private Label lblSubtitle, lblScore, lblCorrect, lblStreak, lblHints, lblPerfect;
    @FXML private VBox roundsBox;
    @FXML private Pane confettiLayer;

    private MovieMatchApp host;
    private List<GameRoundResult> results = List.of();
    private int userId;

    public void init(MovieMatchApp host, List<GameRoundResult> results, int totalRounds,
                     int totalScore, int correctRounds, int bestStreak, int hintsUsed,
                     int durationSeconds, int userId) {
        this.host = host;
        this.results = List.copyOf(results);
        this.userId = userId;

        lblScore.setText(String.format(Locale.US, "%,d", totalScore));
        lblCorrect.setText(correctRounds + " / " + totalRounds);
        lblStreak.setText(String.valueOf(bestStreak));
        lblHints.setText(String.valueOf(hintsUsed));

        String mode = results.isEmpty() ? "" : (GameDao.MODE_CHOICE.equals(results.get(0).mode())
                ? "Multiple choice" : "Search");
        int minutes = durationSeconds / 60;
        int seconds = durationSeconds % 60;
        lblSubtitle.setText(mode + "  ·  " + totalRounds
                + (totalRounds == 1 ? " round" : " rounds") + "  ·  "
                + minutes + ":" + String.format("%02d", seconds));

        buildRows();

        long perfect = results.stream().filter(GameRoundResult::perfect).count();
        if (perfect > 0) {
            lblPerfect.setText(perfect == totalRounds ? "PERFECT MATCH!" : "PERFECT ROUND!");
            lblPerfect.setVisible(true);
            Platform.runLater(() -> Confetti.play(confettiLayer, 120));
        }
    }

    private void buildRows() {
        roundsBox.getChildren().clear();

        HBox head = new HBox(10);
        head.getStyleClass().add("round-head");
        head.getChildren().addAll(
                cell("#", 52, false),
                cell("Movie", 0, false, Priority.ALWAYS),
                cell("Scene", 78, false),
                cell("Points", 100, false),
                cell("Streak", 78, false),
                cell("Result", 96, false));
        roundsBox.getChildren().add(head);

        int streak = 0;
        for (GameRoundResult result : results) {
            streak = result.correct() ? streak + 1 : 0;

            HBox row = new HBox(10);
            row.getStyleClass().add("round-row");
            if (result.perfect()) row.getStyleClass().add("perfect-row");

            String resultText;
            String resultClass;
            if (result.correct()) {
                resultText = "Correct";
                resultClass = "good";
            } else if (result.skipped()) {
                resultText = "Skipped";
                resultClass = "bad";
            } else if (result.guessText() != null && !result.guessText().isBlank()) {
                resultText = "Wrong guess";
                resultClass = "bad";
            } else {
                resultText = "Time up";
                resultClass = "bad";
            }

            Label badge = new Label(resultText);
            badge.getStyleClass().addAll("round-badge", resultClass);
            badge.setMinWidth(80);
            badge.setMaxWidth(80);

            Label points = cell(String.format(Locale.US, "%,d", result.points()), 100, result.perfect());
            if (result.perfect()) points.getStyleClass().add("gold");

            row.getChildren().addAll(
                    cell(String.valueOf(result.roundNumber()), 52, true),
                    cell(result.movieTitle(), 0, true, Priority.ALWAYS),
                    cell("Scene " + result.sceneNumber(), 78, false),
                    points,
                    cell(String.valueOf(streak), 78, false),
                    badge);
            roundsBox.getChildren().add(row);
        }
    }

    private static Label cell(String text, double width, boolean strong) {
        return cell(text, width, strong, Priority.NEVER);
    }

    private static Label cell(String text, double width, boolean strong, Priority grow) {
        Label label = new Label(text);
        label.getStyleClass().add("round-cell");
        if (strong) label.getStyleClass().add("strong");
        if (width > 0) {
            label.setMinWidth(width);
            label.setPrefWidth(width);
        }
        HBox.setHgrow(label, grow);
        return label;
    }

    @FXML
    private void onReport() {
        Window owner = lblSubtitle.getScene() == null ? null : lblSubtitle.getScene().getWindow();
        ReportDialogController.open(owner, results, userId);
    }

    @FXML
    private void onPlayAgain() {
        if (host != null) host.showSetup();
    }

    @FXML
    private void onDone() {
        if (host != null) host.exit();
    }
}
