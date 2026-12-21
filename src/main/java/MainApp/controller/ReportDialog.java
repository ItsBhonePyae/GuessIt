package MainApp.controller;

import MainApp.util.ModalPositioning;
import MainApp.util.Navigator;
import MainApp.util.Theme;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.util.List;

/** Opens the themed report form over the result page. */
final class ReportDialog {

    private ReportDialog() {
    }

    static void show(List<GameRoundResult> results, int userId, Window owner) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    ReportDialog.class.getResource("/fxml/MainApp/Report.fxml"));
            Parent root = loader.load();
            ReportController controller = loader.getController();
            controller.init(results, userId);

            Stage dialog = new Stage(StageStyle.TRANSPARENT);
            Window parent = owner != null ? owner : Navigator.stage();
            if (parent != null) {
                dialog.initOwner(parent);
            }
            dialog.initModality(Modality.APPLICATION_MODAL);
            dialog.setTitle("Report a problem");

            Scene scene = new Scene(root, 540, 560, Color.TRANSPARENT);
            Theme.apply(scene);
            ModalPositioning.configureModal(dialog, scene, parent);
            controller.setStage(dialog);
            dialog.showAndWait();
        } catch (Exception e) {
            throw new IllegalStateException("Could not open the report form.", e);
        }
    }
}
