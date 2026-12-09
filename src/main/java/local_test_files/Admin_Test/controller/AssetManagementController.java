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
import local_test_files.Admin_Test.dao.AssetAdminDao;
import local_test_files.Admin_Test.model.AssetRow;
import local_test_files.Admin_Test.util.AdminSession;

import java.net.URL;
import java.sql.SQLException;
import java.util.ResourceBundle;

/** Asset Management page: filter content and enable/disable/delete real rows. */
public class AssetManagementController implements javafx.fxml.Initializable, AdminPage {

    @FXML private TextField searchField;
    @FXML private ComboBox<String> typeFilter;
    @FXML private ComboBox<String> statusFilter;
    @FXML private TableView<AssetRow> assetTable;
    @FXML private TableColumn<AssetRow, Number> colId;
    @FXML private TableColumn<AssetRow, String> colTitle;
    @FXML private TableColumn<AssetRow, String> colType;
    @FXML private TableColumn<AssetRow, String> colCategory;
    @FXML private TableColumn<AssetRow, String> colHint;
    @FXML private TableColumn<AssetRow, String> colDifficulty;
    @FXML private TableColumn<AssetRow, String> colDuration;
    @FXML private TableColumn<AssetRow, String> colStatus;
    @FXML private TableColumn<AssetRow, String> colCreated;
    @FXML private TableColumn<AssetRow, Void> colAction;
    @FXML private Label statusLabel;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        typeFilter.setItems(FXCollections.observableArrayList("All types", "Movie", "Song"));
        typeFilter.setValue("All types");
        statusFilter.setItems(FXCollections.observableArrayList("Any status", "Active", "Inactive"));
        statusFilter.setValue("Any status");

        colId.setCellValueFactory(c -> new javafx.beans.property.SimpleIntegerProperty(c.getValue().id()));
        colTitle.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().title()));
        colType.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().type()));
        colCategory.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().category()));
        colHint.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().hint()));
        colDifficulty.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().difficulty()));
        colDuration.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().duration()));
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status()));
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
                AssetRow asset = getTableView().getItems().get(getIndex());
                boolean active = "Active".equals(asset.status());

                Button toggle = new Button(active ? "Disable" : "Enable");
                toggle.setOnAction(e -> change(asset, () -> AssetAdminDao.setActive(
                        asset.id(), !active, AdminSession.id(), asset.title())));

                Button delete = new Button("Delete");
                delete.setOnAction(e -> {
                    Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
                    confirm.setHeaderText("Delete asset");
                    confirm.setContentText("Delete '" + asset.title() + "' and its scenes/hints?");
                    if (confirm.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
                        change(asset, () -> AssetAdminDao.delete(
                                asset.id(), AdminSession.id(), asset.title()));
                    }
                });

                box.getChildren().setAll(toggle, delete);
                box.setPadding(new Insets(2));
                setGraphic(box);
            }
        });

        refresh();
    }

    @Override
    public void refresh() {
        load();
    }

    private void change(AssetRow asset, DbAction action) {
        try {
            if (action.run()) {
                load();
                statusLabel.setText("Updated '" + asset.title() + "' · logged to admin_log");
            }
        } catch (SQLException e) {
            statusLabel.setText("Database error: " + e.getMessage());
        }
    }

    @FunctionalInterface
    private interface DbAction {
        boolean run() throws SQLException;
    }

    @FXML void applyFilters() { load(); }

    @FXML void clearFilters() {
        searchField.clear();
        typeFilter.setValue("All types");
        statusFilter.setValue("Any status");
        load();
    }

    private void load() {
        try {
            var rows = AssetAdminDao.list(searchField.getText(), value(typeFilter), value(statusFilter));
            assetTable.setItems(FXCollections.observableArrayList(rows));
            statusLabel.setText(rows.size() + " asset(s) found");
        } catch (SQLException e) {
            statusLabel.setText("Database error: " + e.getMessage());
        }
    }

    private static String value(ComboBox<String> box) {
        return box.getValue() == null ? "" : box.getValue();
    }
}
