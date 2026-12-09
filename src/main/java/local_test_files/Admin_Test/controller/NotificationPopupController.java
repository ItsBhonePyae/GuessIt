package local_test_files.Admin_Test.controller;

import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.stage.Stage;
import local_test_files.Admin_Test.dao.AdminDao;
import local_test_files.Admin_Test.model.NotificationItem;

import java.net.URL;
import java.util.ResourceBundle;

/** Notification popup generated from live database counters. */
public class NotificationPopupController implements Initializable {

    @FXML private ListView<NotificationItem> notificationList;
    @FXML private Label statusLabel;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        try {
            notificationList.setItems(FXCollections.observableArrayList(AdminDao.notifications()));
            statusLabel.setText(notificationList.getItems().size() + " notification(s)");
        } catch (Exception e) {
            statusLabel.setText("Could not load notifications: " + e.getMessage());
        }
        notificationList.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(NotificationItem item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    return;
                }
                Label label = new Label(item.title() + "\n" + item.message()
                        + "\n" + item.createdAt());
                label.setWrapText(true);
                label.setStyle("-fx-font-size: 12px; -fx-padding: 6 0 6 0;");
                setGraphic(label);
            }
        });
    }

    @FXML void close() {
        Stage stage = (Stage) notificationList.getScene().getWindow();
        stage.close();
    }
}
