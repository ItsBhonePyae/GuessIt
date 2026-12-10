package MainApp.controller;

/** Opens account settings over the menu with a blurred background. */
final class SettingsDialog {

    private SettingsDialog() {
    }

    static void show() {
        AccountModalDialog.show("Settings.fxml", "Account settings", 620, 480,
                (loader, dialog) -> loader.<SettingsController>getController().setStage(dialog));
    }
}
