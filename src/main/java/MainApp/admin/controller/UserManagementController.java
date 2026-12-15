package MainApp.admin.controller;

import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.geometry.Orientation;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.scene.input.ScrollEvent;
import MainApp.admin.dao.UserDao;
import MainApp.admin.model.UserFilterCriteria;
import MainApp.admin.model.UserRow;
import MainApp.admin.util.AdminModalHost;
import MainApp.admin.util.AdminSession;

import java.io.IOException;
import java.net.URL;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Map;
import java.util.ResourceBundle;
import javafx.util.Duration;

/** User Management page: search, filter and real status/role/password changes. */
public class UserManagementController implements javafx.fxml.Initializable, AdminPage {

    @FXML private TextField searchField;
    @FXML private TableView<UserRow> userTable;
    @FXML private TableColumn<UserRow, String> colUsername;
    @FXML private TableColumn<UserRow, String> colEmail;
    @FXML private TableColumn<UserRow, String> colRole;
    @FXML private TableColumn<UserRow, String> colStatus;
    @FXML private TableColumn<UserRow, String> colLastLogin;
    @FXML private TableColumn<UserRow, Void> colAction;
    @FXML private Label statusLabel;
    @FXML private Label totalPlayersLabel;
    @FXML private Label adminsCountLabel;
    @FXML private Button activeFilterButton;
    @FXML private Button suspendFilterButton;
    @FXML private Button banFilterButton;

    private String selectedRole = "All roles";
    private String selectedStatus = "All statuses";
    private LocalDate registeredFrom;
    private LocalDate registeredTo;
    private Timeline scrollAnimation;
    private double scrollTarget;
    private boolean scrollTargetInitialized;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        userTable.addEventFilter(ScrollEvent.SCROLL, this::smoothVerticalScroll);
        colUsername.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().username()));
        colEmail.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().email()));
        colRole.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().role()));
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status()));
        colLastLogin.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().lastLogin()));
        colStatus.setCellFactory(column -> new TableCell<>() {
            private final Label badge = new Label();

            @Override
            protected void updateItem(String status, boolean empty) {
                super.updateItem(status, empty);
                setText(null);
                if (empty || status == null || status.isBlank()) {
                    setGraphic(null);
                    return;
                }

                String normalized = status.toLowerCase(java.util.Locale.ROOT);
                String statusStyle = switch (normalized) {
                    case "active" -> "status-active";
                    case "suspended" -> "status-suspended";
                    case "banned", "deleted" -> "status-banned";
                    default -> "status-neutral";
                };
                badge.setText(status.substring(0, 1).toUpperCase(java.util.Locale.ROOT)
                        + status.substring(1));
                badge.getStyleClass().setAll("status-pill", statusStyle);
                setGraphic(badge);
            }
        });

        colAction.setCellFactory(column -> new TableCell<>() {
            private final HBox box = new HBox(6);
            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getIndex() >= getTableView().getItems().size()) {
                    setGraphic(null);
                    return;
                }
                UserRow user = getTableView().getItems().get(getIndex());
                box.getChildren().setAll(buttons(user));
                box.setPadding(new Insets(2));
                setGraphic(box);
            }
        });

        updateStatusFilterButtons();
        refresh();
    }

    @Override
    public void refresh() {
        String pending = AdminSession.consumePendingSearch();
        if (!pending.isBlank()) {
            searchField.setText(pending);
        }
        load();
    }

    private HBox buttons(UserRow user) {
        HBox box = new HBox(4);
        if (user.id() == AdminSession.id()) {
            box.getChildren().add(new Label("You"));
            return box;
        }

        boolean active = "active".equals(user.status());
        Button statusBtn = new Button(active ? "Suspend" : "Activate");
        styleActionButton(statusBtn, "user-action-primary");
        statusBtn.setOnAction(e -> change(user, () -> UserDao.setStatus(user.id(),
                active ? "suspended" : "active", AdminSession.id(), user.username())));

        Button unlockBtn = new Button("Unlock");
        styleActionButton(unlockBtn);
        unlockBtn.setOnAction(e -> change(user, () -> UserDao.unlock(user.id(),
                AdminSession.id(), user.username())));

        Button banBtn = new Button("Ban");
        styleActionButton(banBtn, "user-action-danger");
        banBtn.setDisable("banned".equals(user.status()));
        banBtn.setOnAction(e -> {
            AdminModalHost.showConfirmation("Ban user", "Ban " + user.username()
                    + "? They will no longer be able to use their account.", confirmed -> {
                if (confirmed) {
                    change(user, () -> UserDao.setStatus(user.id(), "banned",
                            AdminSession.id(), user.username()));
                }
            });
        });

        box.getChildren().addAll(statusBtn, unlockBtn, banBtn);
        return box;
    }

    private void smoothVerticalScroll(ScrollEvent event) {
        if (event.getDeltaY() == 0 || event.isShiftDown()) {
            return;
        }
        ScrollBar verticalBar = userTable.lookupAll(".scroll-bar").stream()
                .filter(ScrollBar.class::isInstance)
                .map(ScrollBar.class::cast)
                .filter(bar -> bar.getOrientation() == Orientation.VERTICAL)
                .findFirst()
                .orElse(null);
        if (verticalBar == null || verticalBar.isDisabled()) {
            return;
        }

        event.consume();
        if (!scrollTargetInitialized) {
            scrollTarget = verticalBar.getValue();
            scrollTargetInitialized = true;
        } else if (scrollAnimation == null
                || scrollAnimation.getStatus() != javafx.animation.Animation.Status.RUNNING) {
            scrollTarget = verticalBar.getValue();
        }
        double visible = verticalBar.getVisibleAmount();
        double viewportHeight = Math.max(1, userTable.getHeight());
        double valuePerPixel = visible >= 1
                ? 0
                : visible / (viewportHeight * Math.max(0.01, 1 - visible));
        scrollTarget = Math.max(verticalBar.getMin(), Math.min(verticalBar.getMax(),
                scrollTarget - event.getDeltaY() * valuePerPixel));

        if (scrollAnimation != null) {
            scrollAnimation.stop();
        }
        scrollAnimation = new Timeline(new KeyFrame(Duration.millis(180),
                new KeyValue(verticalBar.valueProperty(), scrollTarget, Interpolator.EASE_OUT)));
        scrollAnimation.play();
    }

    private static void styleActionButton(Button button, String... variants) {
        button.getStyleClass().add("user-action-button");
        button.getStyleClass().addAll(variants);
    }

    @FunctionalInterface
    private interface DbAction {
        boolean run() throws SQLException;
    }

    private void change(UserRow user, DbAction action) {
        try {
            if (action.run()) {
                load();
                statusLabel.setText("Updated " + user.username() + " · logged to admin_log");
            }
        } catch (SQLException e) {
            info("Database error: " + e.getMessage());
        }
    }

    @FXML
    void applyFilters() {
        load();
    }

    @FXML
    void filterActive() {
        setStatusFilter("active");
    }

    @FXML
    void filterSuspended() {
        setStatusFilter("suspended");
    }

    @FXML
    void filterBanned() {
        setStatusFilter("banned");
    }

    private void setStatusFilter(String status) {
        selectedStatus = status;
        updateStatusFilterButtons();
        load();
    }

    private void updateStatusFilterButtons() {
        setFilterButtonActive(activeFilterButton, "active".equals(selectedStatus));
        setFilterButtonActive(suspendFilterButton, "suspended".equals(selectedStatus));
        setFilterButtonActive(banFilterButton, "banned".equals(selectedStatus));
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

    @FXML
    void openFilterDialog() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass()
                    .getResource("/fxml/MainApp/UserFiltersModel.fxml"));
            Parent root = loader.load();
            UserFilterCriteria current = new UserFilterCriteria(searchField.getText(),
                    selectedRole, selectedStatus, registeredFrom, registeredTo);
            loader.<UserFiltersController>getController().init(current, this::applyCriteria);
            AdminModalHost.show(root);
        } catch (IOException e) {
            AdminModalHost.showMessage("Could not open user filters", e.getMessage());
        }
    }

    private void applyCriteria(UserFilterCriteria criteria) {
        searchField.setText(criteria.search());
        selectedRole = criteria.role();
        selectedStatus = criteria.status();
        registeredFrom = criteria.registeredFrom();
        registeredTo = criteria.registeredTo();
        updateStatusFilterButtons();
        load();
    }

    @FXML void clearFilters() {
        searchField.clear();
        selectedRole = "All roles";
        selectedStatus = "All statuses";
        registeredFrom = null;
        registeredTo = null;
        updateStatusFilterButtons();
        load();
    }

    @FXML
    void addAdmin() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass()
                    .getResource("/fxml/MainApp/AddAdminDialog.fxml"));
            Parent root = loader.load();
            loader.<AddAdminController>getController().init(username -> {
                load();
                statusLabel.setText("Created admin " + username);
            });
            AdminModalHost.show(root);
        } catch (IOException e) {
            AdminModalHost.showMessage("Could not open add admin form", e.getMessage());
        }
    }

    private void load() {
        try {
            Map<String, Integer> roleCounts = UserDao.roleCounts();
            totalPlayersLabel.setText(String.valueOf(roleCounts.getOrDefault("player", 0)));
            adminsCountLabel.setText(String.valueOf(roleCounts.getOrDefault("admin", 0)));
            var rows = UserDao.list(searchField.getText(), selectedRole, selectedStatus,
                    registeredFrom, registeredTo);
            userTable.setItems(FXCollections.observableArrayList(rows));
            statusLabel.setText(rows.size() + " user(s) found");
        } catch (SQLException e) {
            statusLabel.setText("Database error: " + e.getMessage());
        }
    }

    private static void info(String message) {
        AdminModalHost.showMessage("User management", message);
    }
}
