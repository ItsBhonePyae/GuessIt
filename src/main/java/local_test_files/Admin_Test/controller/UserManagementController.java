package local_test_files.Admin_Test.controller;

import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import local_test_files.Admin_Test.dao.UserDao;
import local_test_files.Admin_Test.model.UserRow;
import local_test_files.Admin_Test.util.AdminSession;

import java.net.URL;
import java.sql.SQLException;
import java.util.ResourceBundle;

/** User Management page: search, filter and real status/role/password changes. */
public class UserManagementController implements javafx.fxml.Initializable, AdminPage {

    @FXML private TextField searchField;
    @FXML private ComboBox<String> roleFilter;
    @FXML private ComboBox<String> statusFilter;
    @FXML private TableView<UserRow> userTable;
    @FXML private TableColumn<UserRow, Number> colId;
    @FXML private TableColumn<UserRow, String> colUsername;
    @FXML private TableColumn<UserRow, String> colEmail;
    @FXML private TableColumn<UserRow, String> colRole;
    @FXML private TableColumn<UserRow, String> colStatus;
    @FXML private TableColumn<UserRow, String> colLastLogin;
    @FXML private TableColumn<UserRow, String> colCreated;
    @FXML private TableColumn<UserRow, Void> colAction;
    @FXML private Label statusLabel;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        roleFilter.setItems(FXCollections.observableArrayList(UserDao.rolesSafe()));
        roleFilter.setValue("All roles");
        statusFilter.setItems(FXCollections.observableArrayList(UserDao.statuses()));
        statusFilter.setValue("All statuses");

        colId.setCellValueFactory(c -> new javafx.beans.property.SimpleIntegerProperty(c.getValue().id()));
        colUsername.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().username()));
        colEmail.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().email()));
        colRole.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().role()));
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status()));
        colLastLogin.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().lastLogin()));
        colCreated.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().createdAt()));

        colAction.setCellFactory(column -> new TableCell<>() {
            private final HBox box = new HBox(4);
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
        statusBtn.setOnAction(e -> change(user, () -> UserDao.setStatus(user.id(),
                active ? "suspended" : "active", AdminSession.id(), user.username())));

        Button roleBtn = new Button("Role: " + user.role());
        roleBtn.setOnAction(e -> change(user, () -> UserDao.setRole(user.id(),
                "admin".equals(user.role()) ? "player" : "admin",
                AdminSession.id(), user.username())));

        Button unlockBtn = new Button("Unlock");
        unlockBtn.setOnAction(e -> change(user, () -> UserDao.unlock(user.id(),
                AdminSession.id(), user.username())));

        Button pwdBtn = new Button("Reset pwd");
        pwdBtn.setOnAction(e -> {
            javafx.scene.control.TextInputDialog dialog =
                    new javafx.scene.control.TextInputDialog();
            dialog.setTitle("Reset password");
            dialog.setHeaderText("New password for " + user.username());
            dialog.setContentText("New password:");
            dialog.showAndWait().ifPresent(value -> {
                if (value.length() < 8) {
                    info("Password must be at least 8 characters.");
                    return;
                }
                change(user, () -> UserDao.resetPassword(user.id(), value,
                        AdminSession.id(), user.username()));
            });
        });

        Button deleteBtn = new Button("Delete");
        deleteBtn.setOnAction(e -> {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setHeaderText("Delete user");
            confirm.setContentText("Soft-delete " + user.username() + "? Their game history is kept.");
            if (confirm.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
                change(user, () -> UserDao.setStatus(user.id(), "deleted",
                        AdminSession.id(), user.username()));
            }
        });

        box.getChildren().addAll(statusBtn, roleBtn, unlockBtn, pwdBtn, deleteBtn);
        return box;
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

    @FXML void applyFilters() { load(); }

    @FXML void clearFilters() {
        searchField.clear();
        roleFilter.setValue("All roles");
        statusFilter.setValue("All statuses");
        load();
    }

    @FXML void addUser() {
        javafx.scene.control.TextInputDialog nameDialog =
                new javafx.scene.control.TextInputDialog();
        nameDialog.setTitle("New user");
        nameDialog.setHeaderText("Username");
        nameDialog.showAndWait().ifPresent(username -> {
            javafx.scene.control.TextInputDialog mailDialog =
                    new javafx.scene.control.TextInputDialog();
            mailDialog.setTitle("New user");
            mailDialog.setHeaderText("E-mail");
            mailDialog.showAndWait().ifPresent(email -> {
                javafx.scene.control.TextInputDialog pwdDialog =
                        new javafx.scene.control.TextInputDialog();
                pwdDialog.setTitle("New user");
                pwdDialog.setHeaderText("Temporary password (8+ chars)");
                pwdDialog.showAndWait().ifPresent(password -> {
                    if (password.length() < 8) {
                        info("Password must be at least 8 characters.");
                        return;
                    }
                    String role = "player";
                    try {
                        if (UserDao.create(username, email, password, role, AdminSession.id())) {
                            load();
                            statusLabel.setText("Created " + username);
                        }
                    } catch (SQLException e) {
                        info("Database error: " + e.getMessage());
                    }
                });
            });
        });
    }

    private void load() {
        try {
            var rows = UserDao.list(searchField.getText(), value(roleFilter), value(statusFilter));
            userTable.setItems(FXCollections.observableArrayList(rows));
            statusLabel.setText(rows.size() + " user(s) found");
        } catch (SQLException e) {
            statusLabel.setText("Database error: " + e.getMessage());
        }
    }

    private static String value(ComboBox<String> box) {
        return box.getValue() == null ? "" : box.getValue();
    }

    private static void info(String message) {
        new Alert(Alert.AlertType.INFORMATION, message, ButtonType.OK).showAndWait();
    }
}
