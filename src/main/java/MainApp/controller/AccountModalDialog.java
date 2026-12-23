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

import java.util.function.BiConsumer;

/** Shared transparent, blurred-owner window for account-related modal pages. */
final class AccountModalDialog {

    private AccountModalDialog() {
    }

    static FXMLLoader show(String fxml, String title, double width, double height,
                           BiConsumer<FXMLLoader, Stage> configureController) {
        return show(fxml, title, width, height, Navigator.stage(), configureController);
    }

    static FXMLLoader show(String fxml, String title, double width, double height,
                           Window owner,
                           BiConsumer<FXMLLoader, Stage> configureController) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    AccountModalDialog.class.getResource("/fxml/MainApp/" + fxml));
            Parent root = loader.load();

            Stage dialog = new Stage(StageStyle.TRANSPARENT);
            dialog.initOwner(owner);
            dialog.initModality(Modality.APPLICATION_MODAL);
            dialog.setTitle(title);

            Scene scene = new Scene(root, width, height, Color.TRANSPARENT);
            Theme.apply(scene);
            ModalPositioning.configureModal(dialog, scene, owner);

            configureController.accept(loader, dialog);
            dialog.showAndWait();
            return loader;
        } catch (Exception e) {
            throw new IllegalStateException("Could not open " + title.toLowerCase() + ".", e);
        }
    }
}
