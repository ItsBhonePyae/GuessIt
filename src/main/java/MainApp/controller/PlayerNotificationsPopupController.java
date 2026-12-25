package MainApp.controller;

import MainApp.model.PlayerNotification;
import MainApp.util.Icons;
import MainApp.util.PlayerNotifications;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.feather.Feather;

import java.net.URL;
import java.util.List;
import java.util.ResourceBundle;

/** Player notification popover: resolved reports with read/clear actions. */
public class PlayerNotificationsPopupController implements Initializable {

    @FXML private ScrollPane notificationScroll;
    @FXML private VBox notificationItems;
    @FXML private Label statusLabel;
    @FXML private Button markAllReadButton;
    @FXML private Button clearAllButton;

    private Runnable onChanged;

    /** Called by the landing page so the bell's red dot can refresh. */
    public void init(Runnable onChanged) {
        this.onChanged = onChanged;
        refresh();
    }

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        refresh();
    }

    private void refresh() {
        if (notificationItems == null) {
            return;
        }
        try {
            List<PlayerNotification> items = PlayerNotifications.visible();
            notificationItems.getChildren().clear();
            if (items.isEmpty()) {
                Label empty = new Label("No notifications");
                empty.getStyleClass().add("notification-empty");
                notificationItems.getChildren().add(empty);
            } else {
                for (PlayerNotification item : items) {
                    notificationItems.getChildren().add(buildCard(item));
                }
            }
            int count = items.size();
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
            notificationItems.getChildren().clear();
            Label error = new Label("Could not load notifications: " + e.getMessage());
            error.getStyleClass().add("notification-empty");
            error.setWrapText(true);
            notificationItems.getChildren().add(error);
            statusLabel.setText("Could not load notifications");
            if (markAllReadButton != null) {
                markAllReadButton.setDisable(true);
            }
            if (clearAllButton != null) {
                clearAllButton.setDisable(true);
            }
        }
    }

    private VBox buildCard(PlayerNotification item) {
        Label title = new Label(item.title());
        title.getStyleClass().add("notification-item-title");
        title.setWrapText(true);
        title.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(title, Priority.ALWAYS);

        Button delete = new Button();
        delete.getStyleClass().add("notification-item-delete");
        delete.setGraphic(Icons.of(Feather.X, 13));
        delete.setFocusTraversable(false);
        delete.setAccessibleText("Delete notification");
        delete.setOnAction(event -> deleteOne(item));

        HBox header = new HBox(6, title, delete);
        header.setAlignment(Pos.TOP_LEFT);

        Label message = new Label(item.message());
        message.getStyleClass().add("notification-item-message");
        message.setWrapText(true);
        Label createdAt = new Label(item.createdAt());
        createdAt.getStyleClass().add("notification-item-time");
        VBox card = new VBox(5, header, message, createdAt);
        card.getStyleClass().add("notification-item");
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    private void deleteOne(PlayerNotification item) {
        try {
            PlayerNotifications.dismiss(item);
            refresh();
            if (onChanged != null) {
                onChanged.run();
            }
        } catch (Exception e) {
            statusLabel.setText("Could not update notifications: " + e.getMessage());
        }
    }

    @FXML
    void markAllRead() {
        try {
            PlayerNotifications.markAllRead();
            refresh();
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
            PlayerNotifications.clearAll();
            refresh();
            if (onChanged != null) {
                onChanged.run();
            }
        } catch (Exception e) {
            statusLabel.setText("Could not update notifications: " + e.getMessage());
        }
    }

    @FXML
    void close() {
        if (notificationScroll.getScene() != null
                && notificationScroll.getScene().getWindow() != null) {
            notificationScroll.getScene().getWindow().hide();
        }
    }
}
