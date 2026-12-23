package MainApp.controller;

/** Opens the themed change-password modal over the profile window. */
final class ChangePasswordDialog {

    private ChangePasswordDialog() {
    }

    static void show(javafx.stage.Window owner) {
        AccountModalDialog.show("ChangePassword.fxml", "Change password", 470, 430, owner,
                (loader, dialog) -> {
                    ChangePasswordController controller = loader.getController();
                    controller.setStage(dialog);
                });
    }
}
