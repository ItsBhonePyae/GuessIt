package Controller;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.File;

/**
 * Entry point for the local test movie-play screen.
 *
 * <p>Loads {@code test_movie.fxml} from the file system so the files can stay
 * under {@code src/main/java/local_test_files} (Maven only copies
 * {@code src/main/resources} to the classpath).</p>
 */
public class Run_Test extends Application {

    @Override
    public void start(Stage stage) throws Exception {
        File fxml = new File("src/main/java/local_test_files/test_movie.fxml");
        if (!fxml.exists()) {
            // Fall back to absolute path when run from a different working directory
            fxml = new File("D:/Java_IntelliJ_IDEA/JavaGroupProject/src/main/java/local_test_files/test_movie.fxml");
        }
        FXMLLoader loader = new FXMLLoader(fxml.toURI().toURL());
        Parent root = loader.load();

        // Get the controller and start a round with the Lord of the Rings clips
        local_test_files.test_movie_controller controller = loader.getController();
        java.util.List<java.nio.file.Path> clips = java.util.List.of(
                java.nio.file.Path.of("src/main/resources/assets/VideoFiles/LordOfTheRings/scene1.mp4"),
                java.nio.file.Path.of("src/main/resources/assets/VideoFiles/LordOfTheRings/scene2.mp4"),
                java.nio.file.Path.of("src/main/resources/assets/VideoFiles/LordOfTheRings/scene3.mp4")
        );
        controller.startRound(1, 5, clips);

        Scene scene = new Scene(root, 1280, 800);
        stage.setTitle("GuessIt - Movie Play (local test)");
        stage.setScene(scene);
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
