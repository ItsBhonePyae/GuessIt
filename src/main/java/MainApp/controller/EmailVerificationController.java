package MainApp.controller;

import MainApp.dao.AuthDao;
import MainApp.model.User;
import MainApp.util.EmailOtpService;
import MainApp.util.ModalPositioning;
import MainApp.util.Navigator;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.effect.Effect;
import javafx.scene.effect.GaussianBlur;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.util.Duration;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Registration verification modal styled as a cinema filmstrip. */
public class EmailVerificationController {
    private static final int RESEND_SECONDS = 60;
    private static final double MODAL_WIDTH = 520;
    private static final double MODAL_HEIGHT = 410;

    @FXML private Label titleLabel;
    @FXML private Label instructionLabel;
    @FXML private Label emailLabel;
    @FXML private Label timerLabel;
    @FXML private Label statusLabel;
    @FXML private HBox topPerforations;
    @FXML private HBox bottomPerforations;
    @FXML private TextField digit1;
    @FXML private TextField digit2;
    @FXML private TextField digit3;
    @FXML private TextField digit4;
    @FXML private TextField digit5;
    @FXML private TextField digit6;
    @FXML private Button verifyButton;
    @FXML private Button resendButton;
    @FXML private Button closeButton;

    private final List<TextField> digits = new ArrayList<>();
    private User account;
    private String purpose = "email_verify";
    private Dialog<Boolean> dialog;
    private Timeline resendTimer;
    private int secondsRemaining;
    private boolean codeSent;
    private boolean distributingDigits;
    private boolean busy;
    private String recipientEmail;
    private boolean activateEmailOnVerify;

    public static boolean show(User user) {
        return show(user, "email_verify");
    }

    public static boolean show(User user, String purpose) {
        return show(user, purpose, user.email(), "email_verify".equals(purpose));
    }

    public static boolean show(User user, String purpose, String recipientEmail,
                               boolean activateEmailOnVerify) {
        if (!"email_verify".equals(purpose) && !"two_factor".equals(purpose)
                && !"password_reset".equals(purpose)) {
            throw new IllegalArgumentException("Unsupported verification page purpose.");
        }
        try {
            FXMLLoader loader = new FXMLLoader(EmailVerificationController.class
                    .getResource("/fxml/MainApp/EmailVerification.fxml"));
            Parent content = loader.load();
            EmailVerificationController controller = loader.getController();

            Stage owner = activeOwnerStage();
            Dialog<Boolean> dialog = new Dialog<>();
            dialog.initOwner(owner);
            dialog.initModality(Modality.APPLICATION_MODAL);
            dialog.initStyle(StageStyle.TRANSPARENT);
            dialog.setTitle(switch (purpose) {
                case "two_factor" -> "Verify your sign-in";
                case "password_reset" -> "Verify password reset";
                default -> "Verify your email";
            });
            DialogPane pane = dialog.getDialogPane();
            pane.getButtonTypes().clear();
            pane.setContent(content);
            pane.setStyle("-fx-background-color: transparent; -fx-padding: 0;");
            pane.setMinSize(MODAL_WIDTH, MODAL_HEIGHT);
            pane.setPrefSize(MODAL_WIDTH, MODAL_HEIGHT);
            pane.setMaxSize(MODAL_WIDTH, MODAL_HEIGHT);
            controller.dialog = dialog;
            controller.begin(user, purpose, recipientEmail, activateEmailOnVerify);
            Parent ownerRoot = owner == null || owner.getScene() == null
                    ? null : owner.getScene().getRoot();
            Effect previousEffect = ownerRoot == null ? null : ownerRoot.getEffect();
            GaussianBlur blur = new GaussianBlur(8);
            if (ownerRoot != null) {
                ownerRoot.setEffect(blur);
            }
            dialog.setOnHidden(event -> {
                controller.stopTimer();
                if (ownerRoot != null && ownerRoot.getEffect() == blur) {
                    ownerRoot.setEffect(previousEffect);
                }
            });
            dialog.setOnShown(event -> {
                Window window = pane.getScene().getWindow();
                if (window instanceof Stage stage) {
                    stage.setWidth(MODAL_WIDTH);
                    stage.setHeight(MODAL_HEIGHT);
                    stage.getScene().setFill(Color.TRANSPARENT);
                    ModalPositioning.centerOnOwner(stage, owner);
                }
            });
            return dialog.showAndWait().orElse(false);
        } catch (IOException e) {
            throw new IllegalStateException("Could not open the email verification dialog.", e);
        }
    }

    private static Stage activeOwnerStage() {
        for (Window window : Window.getWindows()) {
            if (window instanceof Stage stage && window.isShowing() && window.isFocused()) {
                return stage;
            }
        }
        return Navigator.stage();
    }

    @FXML
    private void initialize() {
        digits.addAll(List.of(digit1, digit2, digit3, digit4, digit5, digit6));
        addPerforations(topPerforations);
        addPerforations(bottomPerforations);

        for (int i = 0; i < digits.size(); i++) {
            final int index = i;
            TextField field = digits.get(i);
            field.setTextFormatter(new TextFormatter<>(change ->
                    change.getControlNewText().matches("\\d{0,6}") ? change : null));
            field.textProperty().addListener((observable, oldValue, newValue) ->
                    handleDigitChange(index, newValue));
        }
        verifyButton.setDisable(true);
        resendButton.setDisable(true);
        updateTimerLabel();
    }

    private void begin(User user, String verificationPurpose, String targetEmail,
                       boolean activateVerifiedEmail) {
        account = user;
        purpose = verificationPurpose;
        recipientEmail = targetEmail;
        activateEmailOnVerify = activateVerifiedEmail;
        emailLabel.setText(targetEmail);
        titleLabel.setText(switch (purpose) {
            case "two_factor" -> "TWO-STEP VERIFICATION";
            case "password_reset" -> "PASSWORD RESET";
            default -> "ENTER YOUR TICKET CODE";
        });
        instructionLabel.setText(switch (purpose) {
            case "two_factor" -> "A sign-in verification code was sent to";
            case "password_reset" -> "A password reset code was sent to";
            default -> "We sent a 6-digit screening code to";
        });
        verifyButton.setText(switch (purpose) {
            case "two_factor" -> "▶  VERIFY & SIGN IN";
            case "password_reset" -> "▶  VERIFY & CONTINUE";
            default -> "▶  VERIFY & PLAY";
        });
        statusLabel.setText("Type or paste your 6-digit code.");
        sendCode();
    }

    @FXML
    private void verifyCode() {
        if (busy || !codeSent) {
            return;
        }
        String code = getCode();
        if (!code.matches("\\d{6}")) {
            statusLabel.setText("Type or paste your 6-digit filmstrip code.");
            focusFirstEmptyDigit();
            return;
        }

        setBusy(true);
        statusLabel.setText(switch (purpose) {
            case "two_factor" -> "Checking your sign-in code...";
            case "password_reset" -> "Checking your password reset code...";
            default -> "Checking your screening code...";
        });
        Task<EmailOtpService.Verification> task = new Task<>() {
            @Override
            protected EmailOtpService.Verification call() throws Exception {
                EmailOtpService.Verification result =
                        EmailOtpService.verify(account.id(), purpose, code);
                if (result == EmailOtpService.Verification.VERIFIED
                        && activateEmailOnVerify && "email_verify".equals(purpose)) {
                    AuthDao.verifyEmail(account.id());
                }
                return result;
            }
        };
        task.setOnSucceeded(event -> {
            setBusy(false);
            switch (task.getValue()) {
                case VERIFIED -> {
                    stopTimer();
                    statusLabel.setText(switch (purpose) {
                        case "two_factor" -> "Sign-in verified.";
                        case "password_reset" -> "Reset code verified.";
                        default -> "Email verified.";
                    });
                    dialog.setResult(true);
                    dialog.close();
                }
                case EXPIRED -> {
                    clearCode();
                    statusLabel.setText("That code expired. Resend a code to continue.");
                }
                case ATTEMPTS_EXHAUSTED, NOT_FOUND -> {
                    clearCode();
                    statusLabel.setText("That code cannot be used. Resend a new one.");
                }
                case INVALID -> {
                    clearCode();
                    statusLabel.setText("That code is not correct. Try again.");
                }
            }
        });
        task.setOnFailed(event -> {
            setBusy(false);
            statusLabel.setText(messageFor(task.getException()));
        });
        start(task, "guessit-email-verification");
    }

    @FXML
    private void resendCode() {
        if (!busy && secondsRemaining == 0) {
            sendCode();
        }
    }

    @FXML
    private void handleDigitKeyPressed(KeyEvent event) {
        TextField field = (TextField) event.getSource();
        int index = digits.indexOf(field);
        if (event.getCode() == KeyCode.BACK_SPACE && field.getText().isEmpty() && index > 0) {
            TextField previous = digits.get(index - 1);
            previous.clear();
            previous.requestFocus();
        } else if (event.getCode() == KeyCode.LEFT && index > 0) {
            digits.get(index - 1).requestFocus();
        } else if (event.getCode() == KeyCode.RIGHT && index < digits.size() - 1) {
            digits.get(index + 1).requestFocus();
        }
    }

    private void sendCode() {
        setBusy(true);
        statusLabel.setText(switch (purpose) {
            case "two_factor" -> "Sending your sign-in verification code...";
            case "password_reset" -> "Sending your password reset code...";
            default -> "Sending your screening code...";
        });
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                EmailOtpService.send(account.id(), recipientEmail, purpose);
                return null;
            }
        };
        task.setOnSucceeded(event -> {
            codeSent = true;
            setBusy(false);
            clearCode();
            statusLabel.setText("Code sent. It expires in 5 minutes.");
            startTimer();
            Platform.runLater(digit1::requestFocus);
        });
        task.setOnFailed(event -> {
            codeSent = false;
            setBusy(false);
            startTimer();
            statusLabel.setText(messageFor(task.getException()));
        });
        start(task, "guessit-email-otp-send");
    }

    @FXML
    private void cancelVerification() {
        stopTimer();
        dialog.setResult(false);
        dialog.close();
    }

    private void setBusy(boolean value) {
        busy = value;
        verifyButton.setDisable(value || !codeSent);
        resendButton.setDisable(value || secondsRemaining > 0);
    }

    private void handleDigitChange(int index, String value) {
        if (distributingDigits || value == null) {
            return;
        }
        if (value.length() > 1) {
            distributingDigits = true;
            int position = index;
            for (int i = 0; i < value.length() && position < digits.size(); i++) {
                digits.get(position++).setText(value.substring(i, i + 1));
            }
            for (int i = position; i < digits.size(); i++) {
                digits.get(i).clear();
            }
            distributingDigits = false;
            digits.get(Math.min(position, digits.size() - 1)).requestFocus();
        } else if (value.length() == 1 && index < digits.size() - 1) {
            digits.get(index + 1).requestFocus();
        }
        verifyButton.setDisable(busy || !codeSent);
    }

    private String getCode() {
        StringBuilder code = new StringBuilder(6);
        for (TextField field : digits) {
            code.append(field.getText());
        }
        return code.toString();
    }

    private void clearCode() {
        for (TextField field : digits) {
            field.clear();
        }
        verifyButton.setDisable(busy || !codeSent);
    }

    private void focusFirstEmptyDigit() {
        for (TextField field : digits) {
            if (field.getText().isEmpty()) {
                field.requestFocus();
                return;
            }
        }
        digit6.requestFocus();
    }

    private void startTimer() {
        stopTimer();
        secondsRemaining = RESEND_SECONDS;
        updateTimerLabel();
        resendButton.setDisable(true);
        resendTimer = new Timeline(new KeyFrame(Duration.seconds(1), event -> {
            if (secondsRemaining > 0) {
                secondsRemaining--;
                updateTimerLabel();
            }
            if (secondsRemaining == 0) {
                resendButton.setDisable(busy);
                stopTimer();
            }
        }));
        resendTimer.setCycleCount(RESEND_SECONDS);
        resendTimer.play();
    }

    private void stopTimer() {
        if (resendTimer != null) {
            resendTimer.stop();
            resendTimer = null;
        }
    }

    private void updateTimerLabel() {
        timerLabel.setText(String.format("%02d:%02d",
                secondsRemaining / 60, secondsRemaining % 60));
    }

    private void addPerforations(HBox row) {
        for (int i = 0; i < 18; i++) {
            javafx.scene.layout.Region hole = new javafx.scene.layout.Region();
            hole.getStyleClass().add("otp-sprocket");
            row.getChildren().add(hole);
        }
    }



    private static void start(Task<?> task, String name) {
        Thread worker = new Thread(task, name);
        worker.setDaemon(true);
        worker.start();
    }

    private static String messageFor(Throwable error) {
        String message = error == null ? null : error.getMessage();
        return message == null || message.isBlank()
                ? "The request could not be completed. Please try again." : message;
    }
}
