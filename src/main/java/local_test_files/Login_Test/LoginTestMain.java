package local_test_files.Login_Test;

import Controller.SceneManager;
import atlantafx.base.theme.PrimerDark;
import javafx.application.Application;
import javafx.stage.Stage;

/**
 * Entry point for the Login_Test screens (Login -> Register / OTP / Forgot
 * Password). Run with: .\mvnw.cmd javafx:run@login-test
 */
public class LoginTestMain extends Application {

    @Override
    public void start(Stage stage) throws Exception {
        Application.setUserAgentStylesheet(new PrimerDark().getUserAgentStylesheet());
        SceneManager.setStage(stage);
        SceneManager.switchScene("/fxml/Login.fxml");
        stage.setTitle("GuessIt - Login Test");
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
