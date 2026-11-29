package Controller;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Stand-alone launcher for the menu screen.
 *
 * <p>All scrolling, drag momentum, rubber-band and pagination-dot behaviour lives in
 * {@link MenuController}. This class only loads the FXML and shows the window; it must
 * not touch the ScrollPane or the dots, otherwise two physics systems fight each other.</p>
 */
public class MenuApp extends Application {

    @Override
    public void start(Stage stage) throws Exception {
        FXMLLoader loader = new FXMLLoader(resolveView("Menu.fxml").toUri().toURL());
        Parent root = loader.load();

        stage.setScene(new Scene(root, 1280, 800));
        stage.setTitle("GuessIt — Menu");
        stage.setMaximized(true);   // correct on any DPI scaling, unlike manual size maths
        stage.show();
    }

    static Path resolveView(String name) {
        Path p = Path.of("src/main/java/View", name);
        if (Files.exists(p)) return p;
        p = Path.of(System.getProperty("user.dir"), "src/main/java/View", name);
        if (Files.exists(p)) return p;
        throw new IllegalStateException("View/" + name + " not found");
    }

    public static void main(String[] args) {
        launch(args);
    }
}
