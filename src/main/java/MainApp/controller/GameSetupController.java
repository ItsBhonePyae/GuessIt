package MainApp.controller;

import MainApp.dao.GameDao;
import MainApp.util.Branding;
import MainApp.util.Icons;
import MainApp.util.ModalPositioning;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.RotateTransition;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;

import java.util.LinkedHashMap;
import java.util.Map;

/** Game-settings modal — category, rounds, timer and answer mode. */
public class GameSetupController {

    private static final int MIN_ROUNDS = 1;
    private static final int MAX_ROUNDS = 10;
    private static final int DEFAULT_ROUNDS = 3;
    /** Every round lasts a fixed 60 seconds; players cannot change it. */
    private static final int SECONDS_PER_ROUND = 60;

    @FXML private Button roundsPrevButton;
    @FXML private Button roundsNextButton;
    @FXML private TextField roundsField;
    @FXML private ToggleButton choiceToggle;
    @FXML private ToggleButton searchToggle;
    @FXML private ToggleGroup modeGroup;
    @FXML private ToggleButton allToggle;
    @FXML private ToggleButton internationalToggle;
    @FXML private ToggleButton domesticToggle;
    @FXML private ToggleGroup categoryGroup;
    @FXML private Label subtitleLabel;
    @FXML private Label errorLabel;
    @FXML private Button startButton;
    @FXML private StackPane loadingOverlay;
    @FXML private ImageView loadingLogo;

    private final Map<String, Integer> counts = new LinkedHashMap<>();
    private GameHost host;
    private Stage stage;
    private String contentType = "movie";
    private String category = "all";
    private boolean ready;
    private int rounds = DEFAULT_ROUNDS;
    private Timeline roundsAnim;
    private RotateTransition loadingSpin;
    private boolean starting;
    private boolean updatingRoundsField;

    @FXML
    private void initialize() {
        Icons.on(roundsPrevButton, Feather.CHEVRON_LEFT, 16);
        Icons.on(roundsNextButton, Feather.CHEVRON_RIGHT, 16);
        Branding.install(loadingLogo);

        roundsField.setTextFormatter(new TextFormatter<>(change -> {
            String next = change.getControlNewText();
            return next.matches("\\d{0,2}") ? change : null;
        }));
        updatingRoundsField = true;
        roundsField.setText(Integer.toString(rounds));
        updatingRoundsField = false;

        roundsField.textProperty().addListener((observable, oldValue, newValue) -> {
            if (updatingRoundsField) {
                return;
            }
            stopRoundsAnimation();
            int parsed = rawRounds();
            if (parsed >= MIN_ROUNDS && parsed <= MAX_ROUNDS) {
                rounds = parsed;
            }
            updateRoundButtons();
        });
        // Enter commits the typed value; losing focus clamps it into range.
        roundsField.setOnAction(event -> commitTypedRounds());
        roundsField.focusedProperty().addListener((observable, wasFocused, focused) -> {
            if (!focused && !updatingRoundsField) {
                commitTypedRounds();
            }
        });
        updateRoundButtons();
    }

    public void init(GameHost host, Map<String, Integer> counts, String contentType) {
        this.host = host;
        this.counts.clear();
        this.counts.putAll(counts);
        this.contentType = "song".equalsIgnoreCase(contentType) ? "song"
                : "celebrity".equalsIgnoreCase(contentType) ? "celebrity" : "movie";
        if (subtitleLabel != null) {
            subtitleLabel.setText("One " + contentType
                    + " per round, 60 seconds each. Choose your rounds, category and answer mode.");
        }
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

    /** Updates the round limit and start button for the category. */
    private void applyCategory() {
        category = selectedCategory();
        int available = counts.getOrDefault(category, 0);
        rounds = clampRounds(rounds);
        setRoundsField(rounds);
        updateRoundButtons();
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

    /* ============================================================ rounds */

    @FXML
    void onRoundsPrev() {
        stepRounds(-1);
    }

    @FXML
    void onRoundsNext() {
        stepRounds(1);
    }

    private void stepRounds(int delta) {
        stopRoundsAnimation();
        int target = clampRounds(displayRounds() + delta);
        rounds = target;
        animateRounds(target, delta);
        updateRoundButtons();
    }

    /** Slides the displayed number out, swaps it, and slides the new one in. */
    private void animateRounds(int target, int direction) {
        if (roundsField == null) {
            return;
        }
        String next = Integer.toString(target);
        if (next.equals(roundsField.getText())) {
            roundsField.setTranslateY(0);
            roundsField.setOpacity(1);
            return;
        }
        double outY = direction >= 0 ? -10 : 10;
        double inY = -outY;

        Timeline out = new Timeline(new KeyFrame(Duration.millis(80),
                new KeyValue(roundsField.translateYProperty(), outY, Interpolator.EASE_IN),
                new KeyValue(roundsField.opacityProperty(), 0, Interpolator.EASE_IN)));
        out.setOnFinished(event -> {
            if (roundsAnim != out) {
                return;
            }
            setRoundsField(target);
            updateRoundButtons();
            roundsField.setTranslateY(inY);
            roundsField.setOpacity(0);
            Timeline in = new Timeline(new KeyFrame(Duration.millis(170),
                    new KeyValue(roundsField.translateYProperty(), 0,
                            Interpolator.SPLINE(0.22, 0.61, 0.36, 1)),
                    new KeyValue(roundsField.opacityProperty(), 1, Interpolator.EASE_OUT)));
            in.setOnFinished(done -> {
                if (roundsAnim == in) {
                    roundsAnim = null;
                }
                roundsField.setTranslateY(0);
                roundsField.setOpacity(1);
            });
            roundsAnim = in;
            in.play();
        });
        roundsAnim = out;
        out.play();
    }

    private void stopRoundsAnimation() {
        if (roundsAnim != null) {
            roundsAnim.stop();
            roundsAnim = null;
        }
        if (roundsField != null) {
            roundsField.setTranslateY(0);
            roundsField.setOpacity(1);
        }
    }

    /** Clamps a typed value into range and writes it back to the field. */
    private void commitTypedRounds() {
        if (roundsField == null) {
            return;
        }
        stopRoundsAnimation();
        int raw = rawRounds();
        rounds = raw < 0 ? rounds : clampRounds(raw);
        setRoundsField(rounds);
        updateRoundButtons();
    }

    private void setRoundsField(int value) {
        if (roundsField == null) {
            return;
        }
        updatingRoundsField = true;
        roundsField.setText(Integer.toString(value));
        roundsField.positionCaret(roundsField.getText().length());
        updatingRoundsField = false;
    }

    /** Parsed typed number, or -1 when the field is empty or not a number. */
    private int rawRounds() {
        String text = roundsField == null ? null : roundsField.getText();
        if (text == null || text.isBlank()) {
            return -1;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Number currently shown (typed out-of-range values are clamped). */
    private int displayRounds() {
        int raw = rawRounds();
        return raw < 0 ? rounds : clampRounds(raw);
    }

    private static int clampRounds(int value) {
        return Math.max(MIN_ROUNDS, Math.min(MAX_ROUNDS, value));
    }

    private void updateRoundButtons() {
        int shown = displayRounds();
        if (roundsPrevButton != null) {
            roundsPrevButton.setDisable(shown <= MIN_ROUNDS);
        }
        if (roundsNextButton != null) {
            roundsNextButton.setDisable(shown >= MAX_ROUNDS);
        }
    }

    @FXML
    void onStart() {
        if (host == null || starting || counts.getOrDefault(category, 0) == 0) {
            return;
        }
        stopRoundsAnimation();
        commitTypedRounds();
        String mode = searchToggle.isSelected() ? GameDao.MODE_SEARCH : GameDao.MODE_CHOICE;
        int roundsToPlay = clampRounds(rounds);
        errorLabel.setText("");
        starting = true;
        setLoading(true);
        host.startMatchAsync(roundsToPlay, SECONDS_PER_ROUND, mode, category,
                () -> {
                    starting = false;
                    if (stage != null) {
                        stage.close();
                    }
                    setLoading(false);
                },
                error -> {
                    starting = false;
                    setLoading(false);
                    errorLabel.setText(error.getMessage() == null
                            ? "Could not start the match. Please try again."
                            : error.getMessage());
                });
    }

    /** Shows the spinning flower over the setup card while the first live question builds. */
    private void setLoading(boolean show) {
        if (loadingOverlay == null) {
            return;
        }
        if (show) {
            loadingOverlay.setManaged(true);
            loadingOverlay.setVisible(true);
            loadingOverlay.toFront();
            if (loadingLogo != null && loadingLogo.getImage() != null) {
                if (loadingSpin == null) {
                    loadingSpin = new RotateTransition(Duration.millis(1100), loadingLogo);
                    loadingSpin.setByAngle(360);
                    loadingSpin.setCycleCount(RotateTransition.INDEFINITE);
                    loadingSpin.setInterpolator(Interpolator.LINEAR);
                }
                loadingLogo.setRotate(0);
                loadingSpin.playFromStart();
            }
        } else {
            if (loadingSpin != null) {
                loadingSpin.stop();
            }
            loadingOverlay.setVisible(false);
            loadingOverlay.setManaged(false);
        }
    }

    @FXML
    void onExit() {
        if (starting) {
            return;
        }
        if (stage != null) {
            stage.close();
        }
        if (host != null) {
            host.exitSetup();
        }
    }
}
