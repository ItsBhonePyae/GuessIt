package controller;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

public class Adminmainwindow extends Application {

    @Override
    public void start(Stage stage) throws Exception {

        // Load FXML
        FXMLLoader loader = new FXMLLoader(
                getClass().getResource("/fxml/admin_dashboard.fxml")
        );

        Parent root = loader.load();

        // Create Scene
        Scene scene = new Scene(root, 1400, 900);

        // Load CSS
        scene.getStylesheets().add(
                getClass().getResource("/css/admin-style.css").toExternalForm()
        );

        // Window Settings
        stage.setTitle("GuessIT - Admin Panel");
        stage.setMinWidth(1000);
        stage.setMinHeight(650);
        stage.setScene(scene);
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}