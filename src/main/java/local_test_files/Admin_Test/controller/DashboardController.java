package local_test_files.Admin_Test.controller;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.cell.PropertyValueFactory;
import local_test_files.Admin_Test.dao.DashboardDao;
import local_test_files.Admin_Test.model.ActivityLogRow;
import local_test_files.Admin_Test.model.DashboardStats;
import local_test_files.Admin_Test.util.AdminSession;

import java.net.URL;
import java.sql.SQLException;
import java.util.ResourceBundle;

/** Dashboard page: live counters plus the latest account activity. */
public class DashboardController implements Initializable, AdminPage {

    @FXML private Label statUsers;
    @FXML private Label statActive;
    @FXML private Label statAdmins;
    @FXML private Label statAssets;
    @FXML private Label statMatches;
    @FXML private Label statReports;
    @FXML private Label statFailed;
    @FXML private Label statusLabel;
    @FXML private TableView<ActivityLogRow> activityTable;
    @FXML private TableColumn<ActivityLogRow, String> colTime;
    @FXML private TableColumn<ActivityLogRow, String> colEvent;
    @FXML private TableColumn<ActivityLogRow, String> colUser;
    @FXML private TableColumn<ActivityLogRow, String> colDevice;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        colTime.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().createdAt()));
        colEvent.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().event()));
        colUser.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue().email() == null ? "#" + c.getValue().userId() : c.getValue().email()));
        colDevice.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue().device() == null ? "—" : c.getValue().device()));
        refresh();
    }

    @Override
    public void refresh() {
        try {
            DashboardStats s = DashboardDao.stats();
            statUsers.setText(String.valueOf(s.totalUsers()));
            statActive.setText(String.valueOf(s.activeUsers()));
            statAdmins.setText(String.valueOf(s.admins()));
            statAssets.setText(s.activeAssets() + " / " + s.assets());
            statMatches.setText(String.valueOf(s.matches()));
            statReports.setText(String.valueOf(s.pendingReports()));
            statFailed.setText(String.valueOf(s.failedLogins()));

            ObservableList<ActivityLogRow> rows =
                    FXCollections.observableArrayList(DashboardDao.recentActivity(12));
            activityTable.setItems(rows);
            statusLabel.setText("Live data · " + rows.size() + " recent events"
                    + " · signed in as " + AdminSession.name());
        } catch (SQLException e) {
            statusLabel.setText("Database error: " + e.getMessage());
        }
    }

    @FXML void goUsers() { AdminSession.navigate("users"); }
    @FXML void goAssets() { AdminSession.navigate("assets"); }
    @FXML void goLogs() { AdminSession.navigate("logs"); }
    @FXML void reloadPage() { refresh(); }
}
