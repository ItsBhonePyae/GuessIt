package MainApp.admin.controller;

import MainApp.admin.util.AdminModalHost;
import MainApp.util.Icons;
import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.geometry.Orientation;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;
import MainApp.admin.dao.LogDao;
import MainApp.admin.model.ActivityLogRow;
import MainApp.admin.model.AdminLogRow;
import MainApp.util.Toast;

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.stream.Collectors;

/** Two-column log centre: login activity and admin actions, with filters and CSV export. */
public class LogsController implements Initializable, AdminPage {

    @FXML private TextField searchField;
    @FXML private ComboBox<String> filterCombo;
    @FXML private StackPane tablePane;
    @FXML private TableView<ActivityLogRow> activityTable;
    @FXML private TableView<AdminLogRow> adminTable;
    @FXML private Button activityTabButton;
    @FXML private Button adminTabButton;
    @FXML private Button exportButton;
    @FXML private Label statusLabel;
    @FXML private Button prevButton;
    @FXML private Button nextButton;
    @FXML private Label pageLabel;

    @FXML private TableColumn<ActivityLogRow, String> colLogUser;
    @FXML private TableColumn<ActivityLogRow, String> colLogEvent;
    @FXML private TableColumn<ActivityLogRow, String> colLogResult;
    @FXML private TableColumn<ActivityLogRow, String> colLogReason;
    @FXML private TableColumn<ActivityLogRow, String> colLogDevice;
    @FXML private TableColumn<ActivityLogRow, String> colLogTime;

    @FXML private TableColumn<AdminLogRow, String> colAdminName;
    @FXML private TableColumn<AdminLogRow, String> colAdminAction;
    @FXML private TableColumn<AdminLogRow, String> colAdminEntity;
    @FXML private TableColumn<AdminLogRow, String> colAdminDetails;
    @FXML private TableColumn<AdminLogRow, String> colAdminImpact;
    @FXML private TableColumn<AdminLogRow, String> colAdminTime;

    private boolean adminTab;
    private static final int PAGE_SIZE = 50;
    private int currentPage;
    private int totalPages = 1;
    private boolean pageVisible = true;
    private boolean disposed;
    private SmoothScroller activityScroller;
    private SmoothScroller adminScroller;
    private javafx.event.EventHandler<ScrollEvent> activityScrollFilter;
    private javafx.event.EventHandler<ScrollEvent> adminScrollFilter;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        Icons.on(exportButton, Feather.DOWNLOAD, 15);
        Icons.on(prevButton, Feather.CHEVRON_LEFT, 15);
        Icons.on(nextButton, Feather.CHEVRON_RIGHT, 15);
        colLogUser.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().email() == null ? "#" + c.getValue().userId() : c.getValue().email()));
        colLogEvent.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().event()));
        colLogResult.setCellValueFactory(c -> new SimpleStringProperty(activityResult(c.getValue())));
        colLogResult.setCellFactory(column -> new TableCell<>() {
            private final Label badge = new Label();

            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                setText(null);
                if (empty || value == null || value.isBlank()) {
                    setGraphic(null);
                    return;
                }
                badge.setText(value);
                badge.getStyleClass().setAll("status-pill", activityStyle(value));
                setGraphic(badge);
            }
        });
        colLogReason.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().failureReason() == null ? "—" : c.getValue().failureReason()));
        colLogDevice.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().device() == null ? "—" : c.getValue().device()));
        colLogTime.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().createdAt()));

        colAdminName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().adminName()));
        colAdminAction.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().action()));
        colAdminEntity.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().entityType() == null ? "—" : c.getValue().entityType()));
        colAdminDetails.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().details() == null ? "—" : c.getValue().details()));
        colAdminImpact.setCellValueFactory(c -> new SimpleStringProperty(adminImpact(c.getValue())));
        colAdminImpact.setCellFactory(column -> new TableCell<>() {
            private final Label badge = new Label();

            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                setText(null);
                if (empty || value == null || value.isBlank()) {
                    setGraphic(null);
                    return;
                }
                badge.setText(value);
                badge.getStyleClass().setAll("status-pill", adminStyle(value));
                setGraphic(badge);
            }
        });
        colAdminTime.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().createdAt()));

        attachSmoothScroll();
        showActivity();
    }

    @Override
    public void onPageShown() {
        if (disposed) {
            return;
        }
        pageVisible = true;
        attachSmoothScroll();
    }

    @Override
    public void onPageHidden() {
        if (disposed) {
            return;
        }
        pageVisible = false;
        detachSmoothScroll();
        if (activityTable != null) {
            activityTable.getItems().clear();
        }
        if (adminTable != null) {
            adminTable.getItems().clear();
        }
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        onPageHidden();
        disposed = true;
        detachSmoothScroll();
        if (activityTable != null) {
            activityTable.getItems().clear();
        }
        if (adminTable != null) {
            adminTable.getItems().clear();
        }
    }

    @FXML void showActivity() {
        adminTab = false;
        currentPage = 0;
        filterCombo.setItems(FXCollections.observableArrayList(LogDao.activityEvents()));
        filterCombo.setValue("All events");
        activityTable.setVisible(true);
        adminTable.setVisible(false);
        updateTabs();
        load();
    }

    @FXML void showAdmin() {
        adminTab = true;
        currentPage = 0;
        filterCombo.setItems(FXCollections.observableArrayList(LogDao.adminEntities()));
        filterCombo.setValue("All entities");
        activityTable.setVisible(false);
        adminTable.setVisible(true);
        updateTabs();
        load();
    }

    @Override
    public void refresh() {
        if (disposed || !pageVisible) {
            return;
        }
        load();
    }

    @FXML void applyFilters() { currentPage = 0; load(); }

    @FXML void clearFilters() {
        searchField.clear();
        filterCombo.setValue(adminTab ? "All entities" : "All events");
        currentPage = 0;
        load();
    }

    @FXML void previousPage() {
        if (currentPage > 0) {
            currentPage--;
            load();
        }
    }

    @FXML void nextPage() {
        if (currentPage < totalPages - 1) {
            currentPage++;
            load();
        }
    }

    private void updateTabs() {
        setTabStyle(activityTabButton, !adminTab);
        setTabStyle(adminTabButton, adminTab);
    }

    private static void setTabStyle(Button button, boolean active) {
        if (button == null) {
            return;
        }
        button.getStyleClass().removeAll("logs-tab", "logs-tab-active");
        button.getStyleClass().add(active ? "logs-tab-active" : "logs-tab");
    }

    /** Login rows: green success, red failure, neutral for anything informational. */
    private static String activityResult(ActivityLogRow row) {
        String event = row.event() == null ? "" : row.event().toLowerCase(Locale.ROOT);
        String reason = row.failureReason();
        boolean failed = (reason != null && !reason.isBlank())
                || event.contains("fail")
                || event.contains("locked")
                || event.contains("revoked");
        if (failed) {
            return "Failed";
        }
        if (event.contains("login") || event.contains("success")
                || event.contains("verified") || event.contains("register")
                || event.contains("logout")) {
            return "Success";
        }
        return "Info";
    }

    private static String activityStyle(String result) {
        return switch (result) {
            case "Success" -> "pill-login";
            case "Failed" -> "pill-failed";
            default -> "pill-neutral";
        };
    }

    /** Admin rows: amber for routine work, red when the action destroys something. */
    private static String adminImpact(AdminLogRow row) {
        String action = row.action() == null ? "" : row.action().toLowerCase(Locale.ROOT);
        if (action.contains("delete") || action.contains("ban") || action.contains("remove")
                || action.contains("revoke") || action.contains("reject")
                || action.contains("suspend") || action.contains("reset")) {
            return "Destructive";
        }
        return "Admin";
    }

    private static String adminStyle(String impact) {
        return "Destructive".equals(impact) ? "pill-failed" : "pill-admin";
    }

    private void attachSmoothScroll() {
        if (disposed) {
            return;
        }
        if (activityTable != null && activityScrollFilter == null) {
            SmoothScroller scroller = new SmoothScroller();
            activityScroller = scroller;
            activityScrollFilter = event -> scroller.handle(event, activityTable);
            activityTable.addEventFilter(ScrollEvent.SCROLL, activityScrollFilter);
        }
        if (adminTable != null && adminScrollFilter == null) {
            SmoothScroller scroller = new SmoothScroller();
            adminScroller = scroller;
            adminScrollFilter = event -> scroller.handle(event, adminTable);
            adminTable.addEventFilter(ScrollEvent.SCROLL, adminScrollFilter);
        }
    }

    private void detachSmoothScroll() {
        if (activityTable != null && activityScrollFilter != null) {
            activityTable.removeEventFilter(ScrollEvent.SCROLL, activityScrollFilter);
        }
        if (adminTable != null && adminScrollFilter != null) {
            adminTable.removeEventFilter(ScrollEvent.SCROLL, adminScrollFilter);
        }
        activityScrollFilter = null;
        adminScrollFilter = null;
        if (activityScroller != null) {
            activityScroller.stop();
            activityScroller = null;
        }
        if (adminScroller != null) {
            adminScroller.stop();
            adminScroller = null;
        }
    }

    private void load() {
        if (disposed || !pageVisible) {
            return;
        }
        String search = searchField.getText();
        String filter = filterCombo.getValue();
        try {
            int total = adminTab
                    ? LogDao.adminActionsCount(search, filter)
                    : LogDao.activityCount(search, filter);
            totalPages = Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
            currentPage = Math.max(0, Math.min(currentPage, totalPages - 1));
            int offset = currentPage * PAGE_SIZE;
            if (adminTab) {
                List<AdminLogRow> rows = LogDao.adminActions(search, filter, PAGE_SIZE, offset);
                adminTable.setItems(FXCollections.observableArrayList(rows));
                statusLabel.setText(total + " admin action(s)");
            } else {
                List<ActivityLogRow> rows = LogDao.activity(search, filter, PAGE_SIZE, offset);
                activityTable.setItems(FXCollections.observableArrayList(rows));
                statusLabel.setText(total + " login activity row(s)");
            }
            pageLabel.setText((currentPage + 1) + " / " + totalPages);
            prevButton.setDisable(currentPage <= 0);
            nextButton.setDisable(currentPage >= totalPages - 1);
        } catch (SQLException e) {
            statusLabel.setText("Database error: " + e.getMessage());
        }
    }

    @FXML
    void exportCsv() {
        try {
            Files.createDirectories(Path.of("exports"));
            String name = adminTab ? "admin_log.csv" : "activity_log.csv";
            Path file = Path.of("exports", name);
            String search = searchField.getText();
            String filter = filterCombo.getValue();
            // Export every row that matches the filters, not just the open page.
            String csv = adminTab
                    ? LogDao.adminActions(search, filter, Integer.MAX_VALUE, 0).stream().map(r -> join(
                            r.id(), r.adminName(), r.action(), r.entityType(), r.details(), r.createdAt()))
                            .collect(Collectors.joining("\n"))
                    : LogDao.activity(search, filter, Integer.MAX_VALUE, 0).stream().map(r -> join(
                            r.id(), r.email(), r.event(), r.failureReason(), r.device(), r.createdAt()))
                            .collect(Collectors.joining("\n"));
            String header = adminTab
                    ? "id,admin,action,entity,details,created_at"
                    : "id,email,event,failure_reason,device,created_at";
            Files.writeString(file, header + "\n" + csv + "\n", StandardCharsets.UTF_8);
            statusLabel.setText("Exported to " + file.toAbsolutePath());
            Toast.success(statusLabel, "Logs exported to exports/" + name);
        } catch (IOException | SQLException e) {
            Toast.error(statusLabel, "Export failed: " + e.getMessage());
        }
    }

    private static String join(Object... values) {
        StringBuilder line = new StringBuilder();
        for (Object value : values) {
            if (line.length() > 0) {
                line.append(',');
            }
            String text = value == null ? "" : String.valueOf(value);
            line.append('"').append(text.replace("\"", "\"\"")).append('"');
        }
        return line.toString();
    }

    /**
     * Wheel scrolling that glides instead of jumping. Kept short (120 ms) and
     * slightly amplified so the long log tables feel light rather than heavy.
     */
    private static final class SmoothScroller {
        private static final double STEP = 1.15;
        private static final Duration GLIDE = Duration.millis(120);
        private Timeline animation;
        private double target;
        private boolean initialized;

        void stop() {
            if (animation != null) {
                animation.stop();
                animation = null;
            }
            initialized = false;
        }

        void handle(ScrollEvent event, TableView<?> table) {
            if (event.getDeltaY() == 0 || event.isShiftDown()) {
                return;
            }
            ScrollBar bar = table.lookupAll(".scroll-bar").stream()
                    .filter(ScrollBar.class::isInstance)
                    .map(ScrollBar.class::cast)
                    .filter(b -> b.getOrientation() == Orientation.VERTICAL)
                    .findFirst()
                    .orElse(null);
            if (bar == null || bar.isDisabled()) {
                return;
            }

            event.consume();
            if (!initialized) {
                target = bar.getValue();
                initialized = true;
            } else if (animation == null || animation.getStatus() != Animation.Status.RUNNING) {
                target = bar.getValue();
            }
            double visible = bar.getVisibleAmount();
            double viewport = Math.max(1, table.getHeight());
            double perPixel = visible >= 1
                    ? 0
                    : visible / (viewport * Math.max(0.01, 1 - visible));
            target = Math.max(bar.getMin(), Math.min(bar.getMax(),
                    target - event.getDeltaY() * perPixel * STEP));

            if (animation != null) {
                animation.stop();
            }
            animation = new Timeline(new KeyFrame(GLIDE,
                    new KeyValue(bar.valueProperty(), target, Interpolator.EASE_OUT)));
            animation.play();
        }
    }
}
