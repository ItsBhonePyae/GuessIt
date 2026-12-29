package MainApp.app;

import MainApp.dao.AuthDao;
import MainApp.model.User;
import MainApp.util.AppFonts;
import MainApp.util.AuthDialogs;
import MainApp.util.Branding;
import MainApp.util.CelebrityPlayMusic;
import MainApp.util.MediaMetadataUtil;
import MainApp.util.Navigator;
import MainApp.util.Session;
import MainApp.util.TrailerBackground;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.stage.Stage;

/** Entry point: remembers the signed-in user, then opens login or the main menu. */
public class GuessItApp extends Application {

    @Override
    public void start(Stage stage) {
        AppFonts.load();
        MainApp.service.EnrichmentScheduler.ensureSchema();
        MainApp.service.EnrichmentScheduler.start();
        Navigator.bind(stage);
        stage.setTitle("GuessIt");
        Branding.applyStageIcon(stage);
        stage.setResizable(true);
        stage.setMinWidth(960);
        stage.setMinHeight(720);
        stage.setOnCloseRequest(event -> {
            // Stop VLC / background threads ourselves, then make sure the
            // JVM really ends instead of lingering after the window closes.
            shutdownResources();
            Platform.exit();
            System.exit(0);
        });

        User remembered = null;
        String rememberError = null;
        try {
            remembered = AuthDao.loginFromToken();
        } catch (IllegalStateException e) {
            rememberError = "Could not restore the remembered session. Sign in again.";
        }
        if (remembered != null) {
            Session.signIn(remembered);
            Navigator.go(Session.isAdmin() ? "admin" : "menu");
        } else {
            Navigator.go("login");
        }
        Scene scene = stage.getScene();
        if (scene != null) {
            scene.getAccelerators().put(
                    new KeyCodeCombination(KeyCode.F11),
                    () -> stage.setFullScreen(!stage.isFullScreen()));
            scene.getAccelerators().put(
                    new KeyCodeCombination(KeyCode.ENTER, KeyCombination.ALT_DOWN),
                    () -> stage.setFullScreen(!stage.isFullScreen()));
        }
        stage.show();
        // Start in full screen; F11 / Alt+Enter (or Esc) toggles it back.
        stage.setFullScreen(true);
        if (remembered != null && !Session.isAdmin()) {
            final User resumeUser = remembered;
            javafx.application.Platform.runLater(
                    () -> MainApp.controller.GameHost.offerResume(resumeUser.id()));
        }
        if (rememberError != null) {
            AuthDialogs.showError("Remember me", rememberError);
        }
    }

    @Override
    public void stop() {
        shutdownResources();
    }

    private static void shutdownResources() {
        MainApp.service.EnrichmentScheduler.shutdown();
        CelebrityPlayMusic.shutdown();
        TrailerBackground.shutdown();
        MediaMetadataUtil.shutdown();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
