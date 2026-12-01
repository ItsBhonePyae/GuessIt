package Controller;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Rectangle2D;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Standalone entry point for the asset management dashboard.
 *
 * <p>The FXML lives in {@code src/main/java/View} (the project convention), so
 * it is loaded from the source tree instead of the classpath. The CSS file next
 * to it is resolved relative to the FXML URL.</p>
 */
public class AssetManagementApp extends Application {

    @Override
    public void start(Stage stage) throws Exception {
        Path fxml = resolveView("Asset_Management.fxml");
        FXMLLoader loader = new FXMLLoader(fxml.toUri().toURL());
        Parent root = loader.load();

        // Fit the window to the screen and centre it, so the header actions
        // (search and "Add new") are always reachable. JavaFX reports screen
        // bounds in physical pixels on high-DPI displays, while scene sizes
        // are logical, so divide by the output scale.
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        double scale = Math.max(1.0, Screen.getPrimary().getOutputScaleX());
        double availableWidth = screen.getWidth() / scale;
        double availableHeight = screen.getHeight() / scale;
        double width = Math.min(1240, Math.max(960, availableWidth - 24));
        double height = Math.min(820, Math.max(600, availableHeight - 50));

        Scene scene = new Scene(root, width, height);
        stage.setScene(scene);
        stage.setTitle("GuessIt — Asset Management");
        stage.setMinWidth(Math.min(960, width));
        stage.setMinHeight(Math.min(600, height));
        stage.setX(screen.getMinX() / scale);
        stage.setY(screen.getMinY() / scale);
        stage.show();
    }

    /**
     * Finds an FXML view in the project source tree, regardless of whether the
     * process was started from the project root or from an IDE run config.
     */
    static Path resolveView(String fileName) {
        Path path = Path.of("src/main/java/View", fileName);
        if (Files.exists(path)) {
            return path;
        }
        path = Path.of(System.getProperty("user.dir"), "src/main/java/View", fileName);
        if (Files.exists(path)) {
            return path;
        }
        throw new IllegalStateException(
                "Could not find View/" + fileName + " from " + System.getProperty("user.dir"));
    }

    public static void main(String[] args) {
        launch(args);
    }
}
