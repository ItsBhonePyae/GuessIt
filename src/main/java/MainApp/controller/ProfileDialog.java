package MainApp.controller;

/** Opens the account profile editor over the current menu. */
final class ProfileDialog {

    private ProfileDialog() {
    }

    static void show() {
        AccountModalDialog.show("Profile.fxml", "Edit profile", 620, height(), (loader, dialog) -> {
            ProfileController controller = loader.getController();
            controller.setStage(dialog);
        });
    }

    /** Tall enough for the avatar grid, but never taller than the screen. */
    private static double height() {
        double screen = javafx.stage.Screen.getPrimary().getVisualBounds().getHeight();
        return Math.max(520, Math.min(770, screen - 70));
    }
}
