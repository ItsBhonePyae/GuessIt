package MainApp.admin.controller;

import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.feather.Feather;
import org.kordamp.ikonli.javafx.FontIcon;
import MainApp.admin.model.NotificationItem;
import MainApp.admin.util.AdminNotifications;

import java.net.URL;
import java.util.ResourceBundle;

/** Notification popup generated from live database counters. */
public class NotificationPopupController implements Initializable {

    @FXML private ListView<NotificationItem> notificationList;
    @FXML private Label statusLabel;
    @FXML private Button markAllReadButton;
    @FXML private Button clearAllButton;

    private Runnable openReports;
    private Runnable onChanged;

    /** Called by the shell so notifications can jump to the reports page. */
    public void init(Runnable openReports, Runnable onChanged) {
        this.openReports = openReports;
        this.onChanged = onChanged;
        if (notificationList != null) {
            refresh();
            notificationList.refresh();
        }
    }

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        notificationList.setPlaceholder(new Label("No notifications"));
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
                card.prefWidthProperty().bind(notificationList.widthProperty().subtract(44));
                title.maxWidthProperty().bind(card.widthProperty().subtract(20));
                message.maxWidthProperty().bind(card.widthProperty().subtract(20));
                createdAt.maxWidthProperty().bind(card.widthProperty().subtract(20));
                if (openReports != null && "Open reports".equals(item.title())) {
                    Label action = new Label("Open report management");
                    FontIcon arrow = new FontIcon(Feather.ARROW_RIGHT);
                    arrow.setIconSize(12);
                    action.setGraphic(arrow);
                    action.setContentDisplay(ContentDisplay.RIGHT);
                    action.getStyleClass().add("notification-item-time");
                    card.getChildren().add(action);
                    card.setStyle("-fx-cursor: hand;");
                    card.setOnMouseClicked(event -> openReports.run());
                }
                setText(null);
                setGraphic(card);
            }
        });
        refresh();
    }

    private void refresh() {
        try {
            notificationList.setItems(FXCollections.observableArrayList(AdminNotifications.visible()));
            int count = notificationList.getItems().size();
            statusLabel.setText(count == 0 ? "No notifications"
                    : count + " notification" + (count == 1 ? "" : "s"));
            boolean empty = count == 0;
            if (markAllReadButton != null) {
                markAllReadButton.setDisable(empty);
            }
            if (clearAllButton != null) {
                clearAllButton.setDisable(empty);
            }
        } catch (Exception e) {
            statusLabel.setText("Could not load notifications: " + e.getMessage());
        }
    }

    @FXML
    void markAllRead() {
        try {
            AdminNotifications.markAllRead();
            refresh();
            notificationList.refresh();
            if (onChanged != null) {
                onChanged.run();
            }
        } catch (Exception e) {
            statusLabel.setText("Could not update notifications: " + e.getMessage());
        }
    }

    @FXML
    void clearAll() {
        try {
            AdminNotifications.clearAll();
            refresh();
            if (onChanged != null) {
                onChanged.run();
            }
        } catch (Exception e) {
            statusLabel.setText("Could not clear notifications: " + e.getMessage());
        }
    }

    @FXML void close() {
        if (notificationList.getScene() != null
                && notificationList.getScene().getWindow() != null) {
            notificationList.getScene().getWindow().hide();
        }
    }
}
