package MainApp.admin.controller;

import MainApp.admin.dao.ReportDao;
import MainApp.admin.model.ReportRow;
import MainApp.admin.model.ReportStats;
import MainApp.admin.util.AdminModalHost;
import MainApp.admin.util.AdminSession;
import MainApp.admin.util.SmoothScroll;
import MainApp.util.Icons;
import MainApp.util.Toast;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.TranslateTransition;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;

import java.net.URL;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

/**
 * Report Management: player reports as cards, two per row and six per page,
 * with the same pager as User Management.
 */
public class ReportManagementController implements Initializable, AdminPage {

    private static final int COLUMNS = 2;
    private static final int ROWS_VISIBLE = 3;
    private static final int PAGE_SIZE = COLUMNS * ROWS_VISIBLE;

    @FXML private TextField searchField;
    @FXML private ScrollPane cardScroll;
    @FXML private GridPane cardGrid;
    @FXML private Button prevPageButton;
    @FXML private Button nextPageButton;
    @FXML private Label pageLabel;
    @FXML private Label statusLabel;
    @FXML private Label pendingCountLabel;
    @FXML private Label resolvedCountLabel;
    @FXML private Label totalCountLabel;
    @FXML private Label pendingStatIcon;
    @FXML private Label resolvedStatIcon;
    @FXML private Label totalStatIcon;
    @FXML private Button reloadButton;
    @FXML private Button pendingFilterButton;
    @FXML private Button resolvedFilterButton;

    private String selectedStatus = "Pending";
    private final List<ReportRow> visibleReports = new ArrayList<>();
    private final List<javafx.animation.Animation> cardAnimations = new ArrayList<>();
    private Runnable smoothScrollCleanup;
    private boolean pageVisible = true;
    private boolean disposed;
    private int page = 1;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        Icons.on(pendingStatIcon, Feather.CLOCK, 18);
        Icons.on(resolvedStatIcon, Feather.CHECK_CIRCLE, 18);
        Icons.on(totalStatIcon, Feather.LIST, 18);
        Icons.on(reloadButton, Feather.REFRESH_CW, 15);
        Icons.on(prevPageButton, Feather.CHEVRON_LEFT, 16);
        Icons.on(nextPageButton, Feather.CHEVRON_RIGHT, 16);

        smoothScrollCleanup = SmoothScroll.install(cardScroll);
        cardScroll.setFitToWidth(true);

        cardGrid.getColumnConstraints().clear();
        for (int i = 0; i < COLUMNS; i++) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(100.0 / COLUMNS);
            cardGrid.getColumnConstraints().add(column);
        }

        updateFilterButtons();
        refresh();
    }

    @Override
    public void onPageShown() {
        if (disposed) {
            return;
        }
        pageVisible = true;
        if (smoothScrollCleanup == null && cardScroll != null) {
            smoothScrollCleanup = SmoothScroll.install(cardScroll);
        }
    }

    @Override
    public void onPageHidden() {
        if (disposed) {
            return;
        }
        pageVisible = false;
        stopCardAnimations();
        if (smoothScrollCleanup != null) {
            smoothScrollCleanup.run();
            smoothScrollCleanup = null;
        }
        if (cardGrid != null) {
            cardGrid.getChildren().clear();
        }
        visibleReports.clear();
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        onPageHidden();
        disposed = true;
        stopCardAnimations();
        if (cardGrid != null) {
            cardGrid.getChildren().clear();
        }
        visibleReports.clear();
    }

    private void stopCardAnimations() {
        for (javafx.animation.Animation animation : cardAnimations) {
            animation.stop();
        }
        cardAnimations.clear();
    }

    @Override
    public void refresh() {
        if (disposed || !pageVisible) {
            return;
        }
        String pending = AdminSession.consumePendingSearch();
        if (!pending.isBlank()) {
            searchField.setText(pending);
        }
        load();
    }

    @FXML
    void reload() {
        load();
    }

    @FXML
    void applyFilters() {
        page = 1;
        load();
    }

    @FXML
    void filterPending() {
        setStatusFilter("Pending");
    }

    @FXML
    void filterResolved() {
        setStatusFilter("Resolved");
    }

    @FXML
    void clearFilters() {
        searchField.clear();
        setStatusFilter("Pending");
    }

    @FXML
    void previousPage() {
        if (page > 1) {
            page--;
            renderPage();
        }
    }

    @FXML
    void nextPage() {
        if (page < pageCount()) {
            page++;
            renderPage();
        }
    }

    private void setStatusFilter(String status) {
        selectedStatus = status;
        page = 1;
        updateFilterButtons();
        load();
    }

    private void updateFilterButtons() {
        setFilterButtonActive(pendingFilterButton, "Pending".equals(selectedStatus));
        setFilterButtonActive(resolvedFilterButton, "Resolved".equals(selectedStatus));
    }

    private static void setFilterButtonActive(Button button, boolean active) {
        if (button == null) {
            return;
        }
        button.getStyleClass().remove("filter-button-active");
        if (active) {
            button.getStyleClass().add("filter-button-active");
        } else if (!button.getStyleClass().contains("filter-button")) {
            button.getStyleClass().add("filter-button");
        }
    }

    private void load() {
        if (disposed || !pageVisible) {
            return;
        }
        try {
            visibleReports.clear();
            visibleReports.addAll(ReportDao.list(searchField.getText(), selectedStatus, 300));
            ReportStats stats = ReportDao.stats();
            pendingCountLabel.setText(String.valueOf(stats.pending()));
            resolvedCountLabel.setText(String.valueOf(stats.resolved()));
            totalCountLabel.setText(String.valueOf(stats.total()));
            renderPage();
        } catch (SQLException e) {
            statusLabel.setText("Database error: " + e.getMessage());
        }
    }

    private int pageCount() {
        return Math.max(1, (visibleReports.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    }

    private void renderPage() {
        page = Math.max(1, Math.min(page, pageCount()));

        stopCardAnimations();
        cardGrid.getChildren().clear();
        int from = (page - 1) * PAGE_SIZE;
        int to = Math.min(visibleReports.size(), from + PAGE_SIZE);
        List<ReportRow> pageReports = visibleReports.subList(from, to);

        for (int i = 0; i < pageReports.size(); i++) {
            cardGrid.add(reportCard(pageReports.get(i)), i % COLUMNS, i / COLUMNS);
        }
        if (pageReports.isEmpty()) {
            Label empty = new Label("No reports found");
            empty.getStyleClass().add("status");
            cardGrid.add(empty, 0, 0);
        }

        animateCards(pageReports.size());

        pageLabel.setText(page + " / " + pageCount());
        prevPageButton.setDisable(page <= 1);
        nextPageButton.setDisable(page >= pageCount());
        statusLabel.setText(visibleReports.size() + " "
                + selectedStatus.toLowerCase(Locale.ROOT) + " report(s)"
                + " · " + COLUMNS + " per row");
        cardScroll.setVvalue(0);
    }

    private void animateCards(int count) {
        for (int i = 0; i < count && i < cardGrid.getChildren().size(); i++) {
            Node card = cardGrid.getChildren().get(i);
            Duration delay = Duration.millis(Math.min(i, 5) * 40.0);
            card.setTranslateY(58);
            card.setOpacity(0);

            TranslateTransition rise = new TranslateTransition(Duration.millis(190), card);
            rise.setFromY(58);
            rise.setToY(0);
            rise.setDelay(delay);
            rise.setInterpolator(Interpolator.EASE_OUT);

            FadeTransition fade = new FadeTransition(Duration.millis(150), card);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.setDelay(delay);

            cardAnimations.add(rise);
            cardAnimations.add(fade);
            rise.play();
            fade.play();
        }
    }

    private VBox reportCard(ReportRow report) {
        VBox card = new VBox(10);
        card.getStyleClass().add("report-card");
        card.setMaxWidth(Double.MAX_VALUE);

        // ---- Header: avatar, account name + e-mail, status top-right ----
        StackPane avatar = avatar(report);
        Label name = new Label(nullToDash(report.reporter()));
        name.getStyleClass().add("report-card-name");
        Label email = new Label(nullToDash(report.reporterEmail()));
        email.getStyleClass().add("report-card-email");
        email.setTooltip(new Tooltip(nullToDash(report.reporterEmail())));
        VBox account = new VBox(3, name, email);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label status = statusPill(report.status());
        HBox header = new HBox(12, avatar, account, spacer, status);
        header.setAlignment(Pos.CENTER_LEFT);

        // ---- Middle: the reported message ----
        Label message = new Label(report.message() == null || report.message().isBlank()
                ? "No message provided." : report.message());
        message.getStyleClass().add("report-card-message");
        message.setWrapText(true);
        message.setMaxWidth(Double.MAX_VALUE);
        message.setMaxHeight(Double.MAX_VALUE);
        message.setAlignment(Pos.TOP_LEFT);
        message.setTooltip(new Tooltip(message.getText()));
        VBox.setVgrow(message, Priority.ALWAYS);

        // ---- Details + resolve action ----
        Label meta = new Label(contentLine(report));
        meta.getStyleClass().add("report-card-meta");
        meta.setWrapText(true);

        Button action = new Button(isResolved(report) ? "Reopen" : "Resolve");
        action.getStyleClass().add("report-card-action");
        if (isResolved(report)) {
            action.getStyleClass().add("report-card-action-neutral");
        } else {
            action.getStyleClass().add("report-card-action-primary");
        }
        action.setOnAction(event -> {
            if (isResolved(report)) {
                confirm("Reopen report", "Send report #" + report.id() + " back to the pending queue?",
                        () -> ReportDao.reopen(report.id(), AdminSession.id()),
                        "Reopened report #" + report.id());
            } else {
                confirm("Resolve report", "Mark report #" + report.id() + " as resolved?",
                        () -> ReportDao.resolve(report.id(), AdminSession.id()),
                        "Resolved report #" + report.id());
            }
        });

        Label resolved = new Label();
        resolved.getStyleClass().add("report-card-resolved");
        if (isResolved(report)) {
            resolved.setText("Resolved"
                    + (isBlank(report.resolvedBy()) ? "" : " by " + report.resolvedBy())
                    + (isBlank(report.resolvedAt()) ? "" : " · " + datePart(report.resolvedAt())));
            resolved.setVisible(true);
            resolved.setManaged(true);
        } else {
            resolved.setVisible(false);
            resolved.setManaged(false);
        }

        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);
        HBox footer = new HBox(8, resolved, footerSpacer, action);
        footer.setAlignment(Pos.CENTER_LEFT);

        card.getChildren().addAll(header, message, meta, footer);
        return card;
    }

    private static StackPane avatar(ReportRow report) {
        StackPane avatar = new StackPane();
        avatar.getStyleClass().add("report-card-avatar");
        Image photo = MainApp.util.AvatarImages.load(report.avatarFile(), 96);
        if (photo != null) {
            ImageView view = new ImageView(photo);
            view.setFitWidth(42);
            view.setFitHeight(42);
            view.setPreserveRatio(true);
            view.setSmooth(true);
            view.setClip(new Circle(21, 21, 21));
            avatar.getChildren().add(view);
            avatar.getStyleClass().add("report-card-avatar-photo");
        } else {
            Label initial = new Label(isBlank(report.reporter()) ? "?"
                    : report.reporter().substring(0, 1).toUpperCase(Locale.ROOT));
            initial.getStyleClass().add("report-card-avatar-letter");
            avatar.getChildren().add(initial);
            avatar.getStyleClass().add(statusStyle(report.status()));
        }
        return avatar;
    }

    private static Label statusPill(String status) {
        String label = statusLabel(status);
        Label pill = new Label(label);
        pill.getStyleClass().addAll("status-pill", switch (label.toLowerCase(Locale.ROOT)) {
            case "resolved" -> "status-active";
            case "pending", "reviewing" -> "status-suspended";
            case "dismissed" -> "status-neutral";
            default -> "status-neutral";
        });
        return pill;
    }

    private static String statusStyle(String status) {
        return switch (statusLabel(status).toLowerCase(Locale.ROOT)) {
            case "resolved" -> "report-card-avatar-active";
            case "pending", "reviewing" -> "report-card-avatar-suspended";
            case "dismissed" -> "report-card-avatar-neutral";
            default -> "report-card-avatar-neutral";
        };
    }

    private static String contentLine(ReportRow report) {
        StringBuilder line = new StringBuilder();
        line.append(ReportDao.typeLabel(report.reportType()));
        if (!isBlank(report.contentTitle())) {
            line.append(" · ").append(report.contentTitle());
        }
        if (!isBlank(report.createdAt())) {
            line.append(" · reported ").append(datePart(report.createdAt()));
        }
        return line.toString();
    }

    private static boolean isResolved(ReportRow report) {
        return "resolved".equalsIgnoreCase(report.status())
                || "dismissed".equalsIgnoreCase(report.status());
    }

    private static String datePart(String timestamp) {
        return timestamp == null || timestamp.isBlank() ? ""
                : (timestamp.length() > 10 ? timestamp.substring(0, 10) : timestamp);
    }

    private void confirm(String title, String message, DbAction action, String success) {
        AdminModalHost.showConfirmation(title, message, confirmed -> {
            if (!confirmed) {
                return;
            }
            try {
                if (action.run()) {
                    load();
                    statusLabel.setText(success + " · logged to admin_log");
                    Toast.success(statusLabel, success);
                }
            } catch (SQLException e) {
                Toast.error(statusLabel, "Report action failed: " + e.getMessage());
            }
        });
    }

    private static String statusLabel(String status) {
        if (status == null || status.isBlank()) {
            return "Unknown";
        }
        return switch (status.toLowerCase(Locale.ROOT)) {
            case "pending" -> "Pending";
            case "reviewing" -> "Reviewing";
            case "resolved" -> "Resolved";
            case "dismissed" -> "Dismissed";
            default -> status.substring(0, 1).toUpperCase(Locale.ROOT) + status.substring(1);
        };
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String nullToDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    @FunctionalInterface
    private interface DbAction {
        boolean run() throws SQLException;
    }
}
