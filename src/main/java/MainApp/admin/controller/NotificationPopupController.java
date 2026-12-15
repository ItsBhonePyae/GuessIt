package MainApp.admin.controller;

import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.VBox;
import MainApp.admin.dao.AdminDao;
import MainApp.admin.model.NotificationItem;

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
                Label title = new Label(item.title());
                title.getStyleClass().add("notification-item-title");
                Label message = new Label(item.message());
                message.getStyleClass().add("notification-item-message");
                message.setWrapText(true);
                Label createdAt = new Label(item.createdAt());
                createdAt.getStyleClass().add("notification-item-time");
                VBox card = new VBox(5, title, message, createdAt);
                card.getStyleClass().add("notification-item");
                card.setMaxWidth(Double.MAX_VALUE);
                setText(null);
                setGraphic(card);
            }
        });
    }

    @FXML void close() {
        if (notificationList.getScene() != null
                && notificationList.getScene().getWindow() != null) {
            notificationList.getScene().getWindow().hide();
        }
    }
}
