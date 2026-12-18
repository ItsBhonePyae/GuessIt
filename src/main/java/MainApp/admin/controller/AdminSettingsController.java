package MainApp.admin.controller;

import MainApp.admin.dao.LogDao;
import MainApp.admin.util.AdminModalHost;
import MainApp.admin.util.AdminSession;
import MainApp.admin.util.ThemeManager;
import MainApp.util.EmailService;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/** Actions and appearance controls in the admin settings modal. */
public class AdminSettingsController {

    private static final SecureRandom RANDOM = new SecureRandom();

    @FXML private VBox root;
    @FXML private HBox baseSwatches;
    @FXML private HBox accentSwatches;
    @FXML private Label baseSummary;
    @FXML private Label accentSummary;
    @FXML private TextField testEmailField;
    @FXML private Button sendOtpButton;
    @FXML private Label testOtpStatus;

    private Scene ownerScene;
    private Runnable refreshAction;
    private Runnable logoutAction;
    private final List<Button> baseButtons = new ArrayList<>();
    private final List<Button> accentButtons = new ArrayList<>();

    public void init(Scene ownerScene, Runnable refreshAction, Runnable logoutAction) {
        this.ownerScene = ownerScene;
        this.refreshAction = refreshAction;
        this.logoutAction = logoutAction;
        buildSwatches();
        refreshSelection();
    }

    private void buildSwatches() {
        baseSwatches.getChildren().clear();
        baseButtons.clear();
        List<ThemeManager.BaseColor> bases = ThemeManager.bases();
        for (int i = 0; i < bases.size(); i++) {
            ThemeManager.BaseColor base = bases.get(i);
            Button swatch = new Button();
            swatch.getStyleClass().add("theme-swatch");
            swatch.setFocusTraversable(false);
            // Show the surface as a frame around the page colour so dark
            // bases with subtle contrast still read as swatches.
            swatch.setStyle("-fx-background-color: " + base.surface() + ", " + base.bg()
                    + "; -fx-background-insets: 0, 7;");
            swatch.setTooltip(new Tooltip(base.label() + " \u2014 " + base.mood()));
            final int index = i;
            swatch.setOnAction(event -> chooseBase(index));
            baseButtons.add(swatch);
            baseSwatches.getChildren().add(swatch);
        }

        accentSwatches.getChildren().clear();
        accentButtons.clear();
        List<ThemeManager.AccentColor> accents = ThemeManager.accents();
        for (int i = 0; i < accents.size(); i++) {
            ThemeManager.AccentColor accent = accents.get(i);
            Button swatch = new Button();
            swatch.getStyleClass().addAll("theme-swatch", "theme-swatch-accent");
            swatch.setFocusTraversable(false);
            swatch.setStyle("-fx-background-color: " + accent.fill() + ";");
            swatch.setTooltip(new Tooltip(accent.label() + " \u2014 " + accent.mood()));
            final int index = i;
            swatch.setOnAction(event -> chooseAccent(index));
            accentButtons.add(swatch);
            accentSwatches.getChildren().add(swatch);
        }
    }

    private void chooseBase(int index) {
        ThemeManager.setBaseIndex(index);
        applyTheme();
        refreshSelection();
    }

    private void chooseAccent(int index) {
        ThemeManager.setAccentIndex(index);
        applyTheme();
        refreshSelection();
    }

    private void applyTheme() {
        if (ownerScene != null) {
            ThemeManager.apply(ownerScene);
        }
        Scene dialogScene = root.getScene();
        if (dialogScene != null && dialogScene != ownerScene) {
            ThemeManager.apply(dialogScene);
        }
    }

    private void refreshSelection() {
        int selectedBase = ThemeManager.baseIndex();
        for (int i = 0; i < baseButtons.size(); i++) {
            setSelected(baseButtons.get(i), i == selectedBase);
        }
        int selectedAccent = ThemeManager.accentIndex();
        for (int i = 0; i < accentButtons.size(); i++) {
            setSelected(accentButtons.get(i), i == selectedAccent);
        }
        ThemeManager.BaseColor base = ThemeManager.base();
        ThemeManager.AccentColor accent = ThemeManager.accent();
        baseSummary.setText("Base colour: " + base.label() + " (" + base.mood() + ")");
        accentSummary.setText("Accent colour: " + accent.label() + " (" + accent.mood() + ")");
    }

    private static void setSelected(Button button, boolean selected) {
        button.getStyleClass().remove("selected");
        if (selected) {
            button.getStyleClass().add("selected");
        }
    }

    @FXML
    void refreshPage() {
        close();
        refreshAction.run();
    }

    /**
     * Emails a real 6-digit code with the SMTP account in {@code .env}
     * ({@code GUESSIT_MAIL_EMAIL} / {@code GUESSIT_MAIL_APP_PASSWORD}) so the
     * mail setup can be checked without creating an account.
     */
    @FXML
    void sendTestOtp() {
        String recipient = testEmailField.getText() == null
                ? "" : testEmailField.getText().trim();
        if (!recipient.matches("[\\w.+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")) {
            testOtpStatus.setText("Enter a valid email address to send the test code to.");
            testEmailField.requestFocus();
            return;
        }
        sendOtpButton.setDisable(true);
        testOtpStatus.setText("Sending a test code to " + recipient + "…");
        String code = String.format(java.util.Locale.ROOT, "%06d",
                RANDOM.nextInt(1_000_000));
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                EmailService.sendOtp(recipient, "email_verify", code);
                try {
                    LogDao.insert(AdminSession.id(), "otp_test", "email",
                            "Test OTP sent to " + recipient);
                } catch (Exception ignored) {
                    // Logging must not turn a delivered email into a failure.
                }
                return null;
            }
        };
        task.setOnSucceeded(event -> {
            sendOtpButton.setDisable(false);
            testOtpStatus.setText("Test code sent to " + recipient
                    + " — check the inbox (and spam folder). It expires in 5 minutes.");
        });
        task.setOnFailed(event -> {
            sendOtpButton.setDisable(false);
            testOtpStatus.setText("Could not send: " + rootMessage(task.getException()));
        });
        Thread worker = new Thread(task, "guessit-test-otp");
        worker.setDaemon(true);
        worker.start();
    }

    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current != null && current.getCause() != null) {
            current = current.getCause();
        }
        String message = current == null ? null : current.getMessage();
        return message == null || message.isBlank() ? "unknown mail error" : message;
    }

    @FXML
    void logout() {
        close();
        logoutAction.run();
    }

    @FXML
    void close() {
        AdminModalHost.hide();
    }
}
