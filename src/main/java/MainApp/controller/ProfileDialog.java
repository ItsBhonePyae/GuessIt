package MainApp.controller;

import MainApp.util.Navigator;
import javafx.stage.Window;

/** Opens the account profile editor over the current menu. */
final class ProfileDialog {

    private ProfileDialog() {
    }

    static void show() {
        show(Navigator.stage());
    }

    static void show(Window owner) {
        AccountModalDialog.show("Profile.fxml", "Edit profile", 620, height(), owner,
                (loader, dialog) -> {
                    ProfileController controller = loader.getController();
                    controller.setStage(dialog);
                });
    }

    /** Tall enough for the avatar and banner pickers, but never taller than the screen. */
    private static double height() {
        double screen = javafx.stage.Screen.getPrimary().getVisualBounds().getHeight();
        return Math.max(520, Math.min(770, screen - 70));
    }
}
