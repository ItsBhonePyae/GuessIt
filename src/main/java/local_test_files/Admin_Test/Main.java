package local_test_files.Admin_Test;

import javafx.application.Application;
import local_test_files.Admin_Test.app.AdminApp;

/**
 * Main entry point for the Admin_Test console.
 *
 * <p>Run with: .\mvnw.cmd javafx:run@admin-test</p>
 */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        Application.launch(AdminApp.class, args);
    }
}
