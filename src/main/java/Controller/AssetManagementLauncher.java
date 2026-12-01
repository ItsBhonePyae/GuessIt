package Controller;

import javafx.application.Application;

/**
 * Plain launcher so the dashboard can be started with
 * {@code java -cp target/classes;... Controller.AssetManagementLauncher}
 * without the "JavaFX runtime components are missing" error.
 */
public final class AssetManagementLauncher {

    private AssetManagementLauncher() {
    }

    public static void main(String[] args) {
        Application.launch(AssetManagementApp.class, args);
    }
}
