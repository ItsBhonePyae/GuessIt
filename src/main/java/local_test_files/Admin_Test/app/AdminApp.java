package local_test_files.Admin_Test.app;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import local_test_files.Admin_Test.dao.AdminDao;
import local_test_files.Admin_Test.model.AdminUser;
import local_test_files.Admin_Test.util.AdminSession;
import local_test_files.Admin_Test.util.ThemeManager;

/** Standalone admin console entry point. */
public class AdminApp extends Application {

    @Override
    public void start(Stage stage) throws Exception {
        AdminUser admin = AdminDao.resolve();
        AdminSession.set(admin);

        FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/admin/AdminShell.fxml"));
        Parent root = loader.load();

        Scene scene = new Scene(root, 1360, 820);
        ThemeManager.apply(scene);

        stage.setTitle("GuessIt — Admin Console");
        stage.setScene(scene);
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
