package MainApp.admin.controller;

import Controller.AddAssetDialogController;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HBox;
import javafx.css.PseudoClass;
import MainApp.admin.dao.AssetAdminDao;
import MainApp.admin.model.AssetFilterCriteria;
import MainApp.admin.model.AssetRow;
import MainApp.admin.model.AssetStats;
import MainApp.admin.util.AdminModalHost;
import MainApp.admin.util.AdminSession;

import java.io.IOException;
import java.net.URL;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.ResourceBundle;
import javafx.util.Duration;

/** Asset Management page: filter content and enable/disable assets. */
public class AssetManagementController implements javafx.fxml.Initializable, AdminPage {
    private static final int PAGE_SIZE = 15;

    @FXML private TextField searchField;
    @FXML private TableView<AssetRow> assetTable;
    @FXML private TableColumn<AssetRow, String> colTitle;
    @FXML private TableColumn<AssetRow, String> colType;
    @FXML private TableColumn<AssetRow, String> colCategory;
    @FXML private TableColumn<AssetRow, String> colHint;
    @FXML private TableColumn<AssetRow, String> colDifficulty;
    @FXML private TableColumn<AssetRow, String> colDuration;
    @FXML private TableColumn<AssetRow, String> colStatus;
    @FXML private TableColumn<AssetRow, Void> colAction;
    @FXML private Label statusLabel;
    @FXML private Label totalMoviesLabel;
    @FXML private Label totalSongsLabel;
    @FXML private Label totalCelebritiesLabel;
    @FXML private Label totalAssetsLabel;
    @FXML private Button prevButton;
    @FXML private Button nextButton;

    private Timeline scrollAnimation;
    private double scrollTarget;
    private boolean scrollTargetInitialized;
    private List<AssetRow> filteredAssets = List.of();
    private int currentPage;
    private String selectedType = "All types";
    private String selectedStatus = "Any status";
    private LocalDate createdFrom;
    private LocalDate createdTo;
    private static final PseudoClass DELETED_ROW = PseudoClass.getPseudoClass("deleted");

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        assetTable.addEventFilter(ScrollEvent.SCROLL, this::smoothVerticalScroll);
        colTitle.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().title()));
        colType.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().type()));
        colCategory.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().category()));
        colHint.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().hint()));
        colDifficulty.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().difficulty()));
        colDuration.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().duration()));
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status()));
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
                boolean active = "active".equalsIgnoreCase(status);
                badge.setText(status);
                badge.getStyleClass().setAll("status-pill",
                        active ? "status-active" : "status-inactive");
                setGraphic(badge);
            }
        });
        assetTable.setRowFactory(table -> new TableRow<>() {
            @Override
            protected void updateItem(AssetRow asset, boolean empty) {
                super.updateItem(asset, empty);
                pseudoClassStateChanged(DELETED_ROW,
                        !empty && asset != null && "Deleted".equals(asset.status()));
            }
        });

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
                if ("Deleted".equals(asset.status())) {
                    Button restore = new Button("Restore");
                    styleActionButton(restore, "asset-action-primary");
                    restore.setOnAction(e -> restoreAsset(asset));
                    box.getChildren().setAll(restore);
                    box.setPadding(new Insets(2));
                    setGraphic(box);
                    return;
                }
                boolean active = "Active".equals(asset.status());

                Button toggle = new Button(active ? "Disable" : "Enable");
                styleActionButton(toggle, active
                        ? "asset-action-danger" : "asset-action-primary");
                toggle.setOnAction(e -> change(asset, () -> AssetAdminDao.setActive(
                        asset.id(), !active, AdminSession.id(), asset.title())));

                box.getChildren().setAll(toggle);
                box.setPadding(new Insets(2));
                setGraphic(box);
            }
        });

        refresh();
    }

    private void smoothVerticalScroll(ScrollEvent event) {
        if (event.getDeltaY() == 0 || event.isShiftDown()) {
            return;
        }
        ScrollBar verticalBar = assetTable.lookupAll(".scroll-bar").stream()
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
        double viewportHeight = Math.max(1, assetTable.getHeight());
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
        button.getStyleClass().add("asset-action-button");
        button.getStyleClass().addAll(variants);
    }

    @FXML
    void openAddDialog() {
        try {
            AddAssetDialogController.open(assetTable.getScene().getWindow(), () -> {
                currentPage = 0;
                load();
            });
        } catch (IOException e) {
            AdminModalHost.showMessage("Could not open add asset form", e.getMessage());
        }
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

    private void restoreAsset(AssetRow asset) {
        try {
            AddAssetDialogController.openRestore(
                    assetTable.getScene().getWindow(), asset.id(), () -> {
                        load();
                        statusLabel.setText("Restored '" + asset.title()
                                + "' with replacement media as inactive.");
                    });
        } catch (IOException | SQLException e) {
            statusLabel.setText("Could not restore asset: " + e.getMessage());
        }
    }

    @FunctionalInterface
    private interface DbAction {
        boolean run() throws SQLException;
    }

    @FXML
    void applyFilters() {
        currentPage = 0;
        load();
    }

    @FXML
    void openFilterDialog() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass()
                    .getResource("/fxml/MainApp/UserFiltersModel.fxml"));
            Parent root = loader.load();
            AssetFilterCriteria current = new AssetFilterCriteria(searchField.getText(),
                    selectedType, selectedStatus, createdFrom, createdTo);
            loader.<UserFiltersController>getController().initAssets(
                    current, this::applyCriteria);
            AdminModalHost.show(root);
        } catch (IOException e) {
            AdminModalHost.showMessage("Could not open asset filters", e.getMessage());
        }
    }

    private void applyCriteria(AssetFilterCriteria criteria) {
        searchField.setText(criteria.search());
        selectedType = criteria.type();
        selectedStatus = criteria.status();
        createdFrom = criteria.createdFrom();
        createdTo = criteria.createdTo();
        currentPage = 0;
        load();
    }

    @FXML
    void clearFilters() {
        searchField.clear();
        selectedType = "All types";
        selectedStatus = "Any status";
        createdFrom = null;
        createdTo = null;
        currentPage = 0;
        load();
    }

    private void load() {
        try {
            AssetStats stats = AssetAdminDao.stats();
            totalMoviesLabel.setText(String.valueOf(stats.movies()));
            totalSongsLabel.setText(String.valueOf(stats.songs()));
            totalCelebritiesLabel.setText(String.valueOf(stats.celebrities()));
            totalAssetsLabel.setText(String.valueOf(stats.total()));

            filteredAssets = AssetAdminDao.list(searchField.getText(),
                    selectedType, selectedStatus, createdFrom, createdTo);
            int lastPage = Math.max(0, (filteredAssets.size() - 1) / PAGE_SIZE);
            currentPage = Math.min(currentPage, lastPage);
            showCurrentPage();
        } catch (SQLException e) {
            statusLabel.setText("Database error: " + e.getMessage());
        }
    }

    @FXML
    void handlePrevious() {
        if (currentPage > 0) {
            currentPage--;
            showCurrentPage();
        }
    }

    @FXML
    void handleNext() {
        int lastPage = Math.max(0, (filteredAssets.size() - 1) / PAGE_SIZE);
        if (currentPage < lastPage) {
            currentPage++;
            showCurrentPage();
        }
    }

    private void showCurrentPage() {
        int start = currentPage * PAGE_SIZE;
        int end = Math.min(start + PAGE_SIZE, filteredAssets.size());
        assetTable.setItems(FXCollections.observableArrayList(
                filteredAssets.subList(start, end)));
        prevButton.setDisable(currentPage == 0);
        nextButton.setDisable(end >= filteredAssets.size());
        statusLabel.setText(filteredAssets.isEmpty()
                ? "0 assets found"
                : "Showing " + (start + 1) + "–" + end + " of "
                        + filteredAssets.size() + " assets");
    }

}
