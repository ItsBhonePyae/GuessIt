package local_test_files.Admin_Test.controller;

import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import local_test_files.Admin_Test.dao.LogDao;
import local_test_files.Admin_Test.model.ActivityLogRow;
import local_test_files.Admin_Test.model.AdminLogRow;

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.ResourceBundle;
import java.util.stream.Collectors;

/** Two-column log centre: login activity and admin actions, with filters and CSV export. */
public class LogsController implements Initializable, AdminPage {

    @FXML private TextField searchField;
    @FXML private ComboBox<String> filterCombo;
    @FXML private StackPane tablePane;
    @FXML private TableView<ActivityLogRow> activityTable;
    @FXML private TableView<AdminLogRow> adminTable;
    @FXML private Label statusLabel;

    @FXML private TableColumn<ActivityLogRow, Number> colLogId;
    @FXML private TableColumn<ActivityLogRow, String> colLogUser;
    @FXML private TableColumn<ActivityLogRow, String> colLogEvent;
    @FXML private TableColumn<ActivityLogRow, String> colLogReason;
    @FXML private TableColumn<ActivityLogRow, String> colLogDevice;
    @FXML private TableColumn<ActivityLogRow, String> colLogTime;

    @FXML private TableColumn<AdminLogRow, Number> colAdminId;
    @FXML private TableColumn<AdminLogRow, String> colAdminName;
    @FXML private TableColumn<AdminLogRow, String> colAdminAction;
    @FXML private TableColumn<AdminLogRow, String> colAdminEntity;
    @FXML private TableColumn<AdminLogRow, String> colAdminDetails;
    @FXML private TableColumn<AdminLogRow, String> colAdminTime;

    private boolean adminTab;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        colLogId.setCellValueFactory(c -> new javafx.beans.property.SimpleLongProperty(c.getValue().id()));
        colLogUser.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().email() == null ? "#" + c.getValue().userId() : c.getValue().email()));
        colLogEvent.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().event()));
        colLogReason.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().failureReason() == null ? "—" : c.getValue().failureReason()));
        colLogDevice.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().device() == null ? "—" : c.getValue().device()));
        colLogTime.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().createdAt()));

        colAdminId.setCellValueFactory(c -> new javafx.beans.property.SimpleIntegerProperty(c.getValue().id()));
        colAdminName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().adminName()));
        colAdminAction.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().action()));
        colAdminEntity.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().entityType() == null ? "—" : c.getValue().entityType()));
        colAdminDetails.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().details() == null ? "—" : c.getValue().details()));
        colAdminTime.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().createdAt()));

        showActivity();
    }

    @FXML void showActivity() {
        adminTab = false;
        filterCombo.setItems(FXCollections.observableArrayList(LogDao.activityEvents()));
        filterCombo.setValue("All events");
        activityTable.setVisible(true);
        adminTable.setVisible(false);
        load();
    }

    @FXML void showAdmin() {
        adminTab = true;
        filterCombo.setItems(FXCollections.observableArrayList(LogDao.adminEntities()));
        filterCombo.setValue("All entities");
        activityTable.setVisible(false);
        adminTable.setVisible(true);
        load();
    }

    @Override
    public void refresh() { load(); }

    @FXML void applyFilters() { load(); }

    @FXML void clearFilters() {
        searchField.clear();
        filterCombo.setValue(adminTab ? "All entities" : "All events");
        load();
    }

    private void load() {
        String search = searchField.getText();
        String filter = filterCombo.getValue();
        try {
            if (adminTab) {
                List<AdminLogRow> rows = LogDao.adminActions(search, filter, 300);
                adminTable.setItems(FXCollections.observableArrayList(rows));
                statusLabel.setText(rows.size() + " admin action(s)");
            } else {
                List<ActivityLogRow> rows = LogDao.activity(search, filter, 300);
                activityTable.setItems(FXCollections.observableArrayList(rows));
                statusLabel.setText(rows.size() + " login activity row(s)");
            }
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
            String csv = adminTab
                    ? adminTable.getItems().stream().map(r -> join(
                            r.id(), r.adminName(), r.action(), r.entityType(), r.details(), r.createdAt()))
                            .collect(Collectors.joining("\n"))
                    : activityTable.getItems().stream().map(r -> join(
                            r.id(), r.email(), r.event(), r.failureReason(), r.device(), r.createdAt()))
                            .collect(Collectors.joining("\n"));
            String header = adminTab
                    ? "id,admin,action,entity,details,created_at"
                    : "id,email,event,failure_reason,device,created_at";
            Files.writeString(file, header + "\n" + csv + "\n", StandardCharsets.UTF_8);
            statusLabel.setText("Exported to " + file.toAbsolutePath());
        } catch (IOException e) {
            new Alert(Alert.AlertType.ERROR, "Export failed: " + e.getMessage(), ButtonType.OK).showAndWait();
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
}
