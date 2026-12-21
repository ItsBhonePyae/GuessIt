package MainApp.admin.controller;

import MainApp.admin.dao.UserDao;
import MainApp.admin.model.AssetFilterCriteria;
import MainApp.admin.model.UserFilterCriteria;
import MainApp.admin.util.AdminModalHost;
import MainApp.util.Navigator;
import MainApp.util.Toast;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;

import java.time.LocalDate;
import java.util.function.Consumer;

/** Shared user and asset filter modal controller. */
public class UserFiltersController {
    @FXML private TextField searchUserField;
    @FXML private ComboBox<String> userStatusComboBox;
    @FXML private ComboBox<String> userRoleComboBox;
    @FXML private DatePicker registeredFromPicker;
    @FXML private DatePicker registeredToPicker;
    @FXML private Label statusLabel;
    @FXML private Label titleLabel;
    @FXML private Label subtitleLabel;
    @FXML private Label searchLabel;
    @FXML private Label statusFieldLabel;
    @FXML private Label roleFieldLabel;
    @FXML private Label fromFieldLabel;
    @FXML private Label toFieldLabel;

    private Consumer<UserFilterCriteria> applyHandler;
    private Consumer<AssetFilterCriteria> assetApplyHandler;
    private boolean assetMode;

    @FXML
    private void initialize() {
        userStatusComboBox.setItems(FXCollections.observableArrayList(UserDao.statuses()));
        userRoleComboBox.setItems(FXCollections.observableArrayList(UserDao.rolesSafe()));
    }

    void init(UserFilterCriteria initial, Consumer<UserFilterCriteria> onApply) {
        assetMode = false;
        applyHandler = onApply;
        titleLabel.setText("Filter users");
        subtitleLabel.setText("Narrow the user list with search and account details.");
        searchUserField.setText(initial.search());
        userStatusComboBox.setValue(initial.status());
        userRoleComboBox.setValue(initial.role());
        registeredFromPicker.setValue(initial.registeredFrom());
        registeredToPicker.setValue(initial.registeredTo());
    }

    void initAssets(AssetFilterCriteria initial,
                    Consumer<AssetFilterCriteria> onApply) {
        assetMode = true;
        assetApplyHandler = onApply;
        titleLabel.setText("Filter assets");
        subtitleLabel.setText("Narrow your library by type, status, or creation date.");
        searchLabel.setText("Search Asset");
        searchUserField.setPromptText("Enter title or category");
        statusFieldLabel.setText("Asset Status");
        roleFieldLabel.setText("Asset Type");
        fromFieldLabel.setText("Created From");
        toFieldLabel.setText("Created To");
        userStatusComboBox.setItems(FXCollections.observableArrayList(
                "Any status", "Active", "Inactive", "Deleted"));
        userRoleComboBox.setItems(FXCollections.observableArrayList(
                "All types", "Movie", "Song", "Celebrity", "Easter Egg"));
        userStatusComboBox.setValue(initial.status());
        userRoleComboBox.setValue(initial.type());
        searchUserField.setText(initial.search());
        registeredFromPicker.setValue(initial.createdFrom());
        registeredToPicker.setValue(initial.createdTo());
    }

    @FXML
    private void resetFilters() {
        searchUserField.clear();
        userStatusComboBox.setValue(assetMode ? "Any status" : "All statuses");
        userRoleComboBox.setValue(assetMode ? "All types" : "All roles");
        registeredFromPicker.setValue(null);
        registeredToPicker.setValue(null);
        statusLabel.setText("");
    }

    @FXML
    private void applyFilters() {
        LocalDate from = registeredFromPicker.getValue();
        LocalDate to = registeredToPicker.getValue();
        if (from != null && to != null && from.isAfter(to)) {
            statusLabel.setText("Start date must be on or before end date.");
            return;
        }

        String search = searchUserField.getText() == null
                ? "" : searchUserField.getText().trim();
        if (assetMode) {
            assetApplyHandler.accept(new AssetFilterCriteria(
                    search,
                    selected(userRoleComboBox, "All types"),
                    selected(userStatusComboBox, "Any status"),
                    from, to));
        } else {
            applyHandler.accept(new UserFilterCriteria(
                    search,
                    selected(userRoleComboBox, "All roles"),
                    selected(userStatusComboBox, "All statuses"),
                    from, to));
        }
        AdminModalHost.hide();
        Toast.success(Navigator.stage(), "Filters applied");
    }

    @FXML
    private void closeModal() {
        AdminModalHost.hide();
    }

    private static String selected(ComboBox<String> comboBox, String fallback) {
        return comboBox.getValue() == null ? fallback : comboBox.getValue();
    }
}
