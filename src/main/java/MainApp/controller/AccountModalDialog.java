package MainApp.controller;

import MainApp.util.ModalPositioning;
import MainApp.util.Navigator;
import MainApp.util.Theme;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.effect.Effect;
import javafx.scene.effect.GaussianBlur;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.util.function.BiConsumer;

/** Shared transparent, blurred-owner window for account-related modal pages. */
final class AccountModalDialog {

    private AccountModalDialog() {
    }

    static FXMLLoader show(String fxml, String title, double width, double height,
                           BiConsumer<FXMLLoader, Stage> configureController) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    AccountModalDialog.class.getResource("/fxml/MainApp/" + fxml));
            Parent root = loader.load();

            Stage owner = Navigator.stage();
            Stage dialog = new Stage(StageStyle.TRANSPARENT);
            dialog.initOwner(owner);
            dialog.initModality(Modality.APPLICATION_MODAL);
            dialog.setTitle(title);

            Scene scene = new Scene(root, width, height, Color.TRANSPARENT);
            Theme.apply(scene);
            scene.setFill(Color.TRANSPARENT);
            root.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
            dialog.setScene(scene);
            dialog.setResizable(false);
            dialog.setOnShown(event -> ModalPositioning.centerOnOwner(dialog, owner));

            Parent ownerRoot = owner == null || owner.getScene() == null
                    ? null : owner.getScene().getRoot();
            Effect previousEffect = ownerRoot == null ? null : ownerRoot.getEffect();
            GaussianBlur blur = new GaussianBlur(9);
            if (ownerRoot != null) ownerRoot.setEffect(blur);
            dialog.setOnHidden(event -> {
                if (ownerRoot != null && ownerRoot.getEffect() == blur) {
                    ownerRoot.setEffect(previousEffect);
                }
            });

            configureController.accept(loader, dialog);
            dialog.showAndWait();
            return loader;
        } catch (Exception e) {
            throw new IllegalStateException("Could not open " + title.toLowerCase() + ".", e);
        }
    }
}
