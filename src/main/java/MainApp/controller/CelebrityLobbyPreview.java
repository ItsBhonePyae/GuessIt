package MainApp.controller;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * TEMPORARY preview launcher: opens CelebrityLobby.fxml on its own, without
 * going through login/menu. Safe to delete when no longer needed.
 */
public class CelebrityLobbyPreview extends Application {

    @Override
    public void start(Stage stage) throws Exception {
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/MainApp/CelebrityLobby.fxml"));
        Parent root = loader.load();
        stage.setTitle("Celebrity Lobby (preview)");
        stage.setScene(new Scene(root, 1320, 860));
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
