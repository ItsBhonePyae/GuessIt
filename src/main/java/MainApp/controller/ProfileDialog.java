package MainApp.controller;

/** Opens the account profile editor over the current menu. */
final class ProfileDialog {

    private ProfileDialog() {
    }

    static void show() {
        AccountModalDialog.show("Profile.fxml", "Edit profile", 620, 560, (loader, dialog) -> {
            ProfileController controller = loader.getController();
            controller.setStage(dialog);
        });
    }
}
