package MainApp.admin.controller;

import MainApp.admin.dao.DashboardDao;
import MainApp.admin.model.DashboardStats;
import MainApp.admin.util.AdminSession;
import MainApp.util.Icons;
import MainApp.util.Skeleton;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.feather.Feather;

import java.net.URL;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;

/** Main admin dashboard with live statistics and daily active-player history. */
public class DashboardController implements Initializable, AdminPage {
    private static final int CHART_DAYS = 7;
    private static final DateTimeFormatter CHART_DATE =
            DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

    @FXML private Label welcomeLabel;
    @FXML private Button refreshButton;
    @FXML private Label statTotalUsers;
    @FXML private Label statActiveUsers;
    @FXML private Label statTotalAssets;
    @FXML private Label statActiveAssets;
    @FXML private Label statPendingReports;
    @FXML private Label statusLabel;
    @FXML private LineChart<String, Number> userActivityChart;
    @FXML private NumberAxis activeUsersAxis;
    @FXML private VBox topCategories;
    private Skeleton.Shine categoriesShine;
    private Skeleton.Shine statusShine;
    private boolean disposed;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        Icons.on(refreshButton, Feather.REFRESH_CW, 15);
        welcomeLabel.setText("Welcome back, " + AdminSession.name() + "!");
        activeUsersAxis.setLowerBound(0);
        activeUsersAxis.setTickUnit(1);
        activeUsersAxis.setMinorTickVisible(false);
        refresh();
    }

    @Override
    public void onPageHidden() {
        if (userActivityChart != null) {
            userActivityChart.getData().clear();
        }
        if (topCategories != null) {
            topCategories.getChildren().clear();
        }
        clearLoadingSkeletons();
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        onPageHidden();
        disposed = true;
    }

    @Override
    public void refresh() {
        if (disposed) {
            return;
        }
        showLoadingSkeletons();
        try {
            DashboardStats stats = DashboardDao.stats();
            Map<LocalDate, Integer> dailyUsers =
                    DashboardDao.dailyActivePlayers(CHART_DAYS);

            statTotalUsers.setText(String.valueOf(stats.totalUsers()));
            statActiveUsers.setText(String.valueOf(stats.activeUsers()));
            statTotalAssets.setText(String.valueOf(stats.assets()));
            statActiveAssets.setText(String.valueOf(stats.activeAssets()));
            statPendingReports.setText(String.valueOf(stats.pendingReports()));
            clearLoadingSkeletons();
            updateActivityChart(dailyUsers);
            updateCategories(DashboardDao.topCategories(4));
            welcomeLabel.setText("Welcome back, " + AdminSession.name() + "!");
            statusLabel.setText("Live database data · Daily active players over the last "
                    + CHART_DAYS + " days");
        } catch (java.sql.SQLException e) {
            clearLoadingSkeletons();
            statusLabel.setText("Database error: " + e.getMessage());
        }
    }

    private void showLoadingSkeletons() {
        if (topCategories != null) {
            clearCategoriesShine();
            topCategories.getChildren().clear();
            for (int i = 0; i < 4; i++) {
                Region bar = Skeleton.block(150 + (i % 2) * 34, 14, 7);
                bar.setMaxWidth(Region.USE_PREF_SIZE);
                topCategories.getChildren().add(bar);
            }
            categoriesShine = Skeleton.shine(topCategories);
        }
        if (statusLabel != null) {
            if (statusShine != null) {
                statusShine.dispose();
            }
            StackPane holder = new StackPane(Skeleton.fill());
            holder.setMinSize(210, 11);
            holder.setPrefSize(210, 11);
            holder.setMaxSize(210, 11);
            statusLabel.setText("");
            statusLabel.setGraphic(holder);
            statusShine = Skeleton.shine(holder);
        }
    }

    private void clearLoadingSkeletons() {
        clearCategoriesShine();
        if (statusShine != null) {
            statusShine.dispose();
            statusShine = null;
        }
        if (statusLabel != null) {
            statusLabel.setGraphic(null);
        }
    }

    private void clearCategoriesShine() {
        if (categoriesShine != null) {
            categoriesShine.dispose();
            categoriesShine = null;
        }
    }
    private void updateActivityChart(Map<LocalDate, Integer> dailyUsers) {
        XYChart.Series<String, Number> series = new XYChart.Series<>();
        series.setName("Daily active players");
        dailyUsers.forEach((date, count) -> series.getData().add(
                new XYChart.Data<>(date.format(CHART_DATE), count)));
        userActivityChart.setData(FXCollections.observableArrayList(series));
    }

    private void updateCategories(List<String> categories) {
        topCategories.getChildren().clear();
        if (categories.isEmpty()) {
            topCategories.getChildren().add(new Label("No content categories yet."));
            topCategories.getChildren().get(0).getStyleClass().add("dashboard-empty");
            return;
        }
        for (String category : categories) {
            Label label = new Label(category);
            label.getStyleClass().add("dashboard-category-item");
            label.setWrapText(true);
            topCategories.getChildren().add(label);
        }
    }

    @FXML
    void goUsers() {
        AdminSession.navigate("users");
    }

    @FXML
    void goAssets() {
        AdminSession.navigate("assets");
    }

    @FXML
    void goReports() {
        AdminSession.navigate("reports");
    }

    @FXML
    void goLogs() {
        AdminSession.navigate("logs");
    }

    @FXML
    void reloadPage() {
        refresh();
    }
}
