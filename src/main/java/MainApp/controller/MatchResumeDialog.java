package MainApp.controller;

import MainApp.dao.GameDao;
import MainApp.util.ModalPositioning;
import MainApp.util.Navigator;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/**
 * Themed prompt shown after login when a match is still in progress.
 *
 * <p>Uses the shared app theme ({@code guessit-dialog-pane}) so it matches the
 * rest of GuessIt instead of the default light alert.</p>
 */
final class MatchResumeDialog {

    enum Choice { RESUME, DISCARD, LATER }

    private MatchResumeDialog() {
    }

    static Choice show(GameDao.ResumableMatch match) {
        boolean song = "song".equalsIgnoreCase(match.contentType());
        String[] parts = match.resumeState() == null
                ? new String[0] : match.resumeState().split("\\|", -1);
        int round = parts.length > 1 ? parseInt(parts[1]) + 1 : 1;
        int total = parts.length > 10 && !parts[10].isBlank()
                ? parts[10].split(",").length : round;
        String mode = parts.length > 2 && GameDao.MODE_SEARCH.equals(parts[2])
                ? "Search" : "Multiple choice";

        Label title = new Label("Unfinished match");
        title.getStyleClass().add("resume-title");

        HBox chips = new HBox(8,
                chip(song ? "Song" : "Movie"),
                chip(mode),
                chip("Round " + round + " of " + total));

        Label copy = new Label(
                "You left a match in progress. Pick it up where you stopped, "
                        + "or discard it and start fresh.");
        copy.getStyleClass().add("resume-copy");
        copy.setWrapText(true);
        copy.setMaxWidth(430);

        VBox content = new VBox(12, title, chips, copy);
        content.setPadding(new Insets(24, 26, 8, 26));
        content.setPrefWidth(470);

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Unfinished match");
        ButtonType resume = new ButtonType("Resume match", ButtonBar.ButtonData.YES);
        ButtonType discard = new ButtonType("Discard", ButtonBar.ButtonData.NO);
        ButtonType later = new ButtonType("Later", ButtonBar.ButtonData.CANCEL_CLOSE);
        DialogPane pane = dialog.getDialogPane();
        pane.getStyleClass().add("resume-dialog-pane");
        pane.getButtonTypes().setAll(later, discard, resume);
        pane.setContent(content);
        ModalPositioning.configureDialog(dialog, Navigator.stage());

        ButtonType result = dialog.showAndWait().orElse(later);
        if (result == resume) {
            return Choice.RESUME;
        }
        if (result == discard) {
            return Choice.DISCARD;
        }
        return Choice.LATER;
    }

    private static Label chip(String text) {
        Label chip = new Label(text);
        chip.getStyleClass().add("resume-chip");
        return chip;
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
