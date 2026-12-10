package MainApp.admin.controller;

import Controller.AddAssetDialogController;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.css.PseudoClass;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import MainApp.admin.dao.AssetAdminDao;
import MainApp.admin.model.AssetFilterCriteria;
import MainApp.admin.model.AssetRow;
import MainApp.admin.model.AssetStats;
import MainApp.admin.util.AdminSession;
import MainApp.util.ModalPositioning;
import MainApp.util.Theme;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.URL;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.stream.Stream;

/** Asset Management page: filter content and enable/disable/delete real rows. */
public class AssetManagementController implements javafx.fxml.Initializable, AdminPage {
    private static final int PAGE_SIZE = 15;
    private static final String MEDIA_MARKER = "/assets/VideoFiles/";
    private static final Path MEDIA_LIBRARY = Path.of("src/main/resources/assets/VideoFiles");
    private static final Path MEDIA_LIBRARY_BUILD = Path.of("target/classes/assets/VideoFiles");

    @FXML private TextField searchField;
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
    @FXML private Label totalMoviesLabel;
    @FXML private Label totalSongsLabel;
    @FXML private Label totalCelebritiesLabel;
    @FXML private Label totalAssetsLabel;
    @FXML private Button prevButton;
    @FXML private Button nextButton;

    private List<AssetRow> filteredAssets = List.of();
    private int currentPage;
    private String selectedType = "All types";
    private String selectedStatus = "Any status";
    private LocalDate createdFrom;
    private LocalDate createdTo;
    private static final PseudoClass DELETED_ROW = PseudoClass.getPseudoClass("deleted");

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        colId.setCellValueFactory(c -> new javafx.beans.property.SimpleIntegerProperty(c.getValue().id()));
        colTitle.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().title()));
        colType.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().type()));
        colCategory.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().category()));
        colHint.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().hint()));
        colDifficulty.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().difficulty()));
        colDuration.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().duration()));
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status()));
        colCreated.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().createdAt()));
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
                    restore.setOnAction(e -> restoreAsset(asset));
                    box.getChildren().setAll(restore);
                    box.setPadding(new Insets(2));
                    setGraphic(box);
                    return;
                }
                boolean active = "Active".equals(asset.status());

                Button toggle = new Button(active ? "Disable" : "Enable");
                toggle.setOnAction(e -> change(asset, () -> AssetAdminDao.setActive(
                        asset.id(), !active, AdminSession.id(), asset.title())));

                Button delete = new Button("Delete");
                delete.setOnAction(e -> {
                    Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
                    confirm.setHeaderText("Delete asset");
                    confirm.setContentText("Remove '" + asset.title()
                            + "' and delete its video/audio files? The database row, scenes, "
                            + "game history, and reports will be retained. Restoring requires "
                            + "choosing replacement media files.");
                    if (confirm.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
                        deleteAsset(asset);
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

    private void deleteAsset(AssetRow asset) {
        try {
            List<AssetAdminDao.SceneMedia> media = AssetAdminDao.sceneMedia(asset.id());
            if (AssetAdminDao.delete(asset.id(), AdminSession.id(), asset.title())) {
                try {
                    deleteMediaFolders(media);
                } catch (IOException e) {
                    load();
                    statusLabel.setText("Asset archived, but media cleanup failed: " + e.getMessage());
                    return;
                }
                load();
                statusLabel.setText("Archived '" + asset.title()
                        + "' and deleted its media files. Game history and reports were retained.");
            } else {
                statusLabel.setText("Asset was already removed or no longer exists.");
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

    private static void deleteMediaFolders(List<AssetAdminDao.SceneMedia> scenes)
            throws IOException {
        Set<Path> folders = new HashSet<>();
        for (AssetAdminDao.SceneMedia scene : scenes) {
            folders.add(mediaFolder(scene.filePath()));
        }
        if (folders.isEmpty()) {
            throw new IOException("No stored media paths were found.");
        }
        for (Path folder : folders) {
            deleteRecursively(MEDIA_LIBRARY.toAbsolutePath().normalize().resolve(folder));
            deleteRecursively(MEDIA_LIBRARY_BUILD.toAbsolutePath().normalize().resolve(folder));
        }
    }

    private static Path mediaFolder(String resourcePath) throws IOException {
        if (resourcePath == null) {
            throw new IOException("A scene has no stored media path.");
        }
        String normalized = resourcePath.replace('\\', '/');
        int marker = normalized.indexOf(MEDIA_MARKER);
        if (marker < 0) {
            throw new IOException("Unexpected media path: " + resourcePath);
        }
        String relative = normalized.substring(marker + MEDIA_MARKER.length());
        Path relativePath = Path.of(relative).normalize();
        if (relativePath.isAbsolute() || relativePath.startsWith("..")
                || relativePath.getNameCount() != 2) {
            throw new IOException("Unsafe stored media path: " + resourcePath);
        }
        return relativePath.getName(0);
    }

    private static void deleteRecursively(Path root) throws IOException {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path library = MEDIA_LIBRARY.toAbsolutePath().normalize();
        Path build = MEDIA_LIBRARY_BUILD.toAbsolutePath().normalize();
        if (!normalizedRoot.startsWith(library) && !normalizedRoot.startsWith(build)) {
            throw new IOException("Refusing to delete files outside the media library.");
        }
        if (!Files.exists(normalizedRoot)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(normalizedRoot)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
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
            Stage dialog = new Stage(StageStyle.TRANSPARENT);
            javafx.stage.Window owner = searchField.getScene().getWindow();
            dialog.initOwner(owner);
            dialog.initModality(Modality.APPLICATION_MODAL);
            dialog.setTitle("Filter assets");
            Scene scene = new Scene(root, 760, 520, Color.TRANSPARENT);
            Theme.apply(scene);
            scene.setFill(Color.TRANSPARENT);
            root.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
            dialog.setScene(scene);
            dialog.setResizable(false);
            AssetFilterCriteria current = new AssetFilterCriteria(searchField.getText(),
                    selectedType, selectedStatus, createdFrom, createdTo);
            loader.<UserFiltersController>getController().initAssets(
                    dialog, current, this::applyCriteria);
            ModalPositioning.blurOwnerUntilHidden(dialog, owner);
            dialog.setOnShown(event -> ModalPositioning.centerOnOwner(
                    dialog, owner));
            dialog.showAndWait();
        } catch (IOException e) {
            new Alert(Alert.AlertType.ERROR,
                    "Could not open asset filters: " + e.getMessage()).showAndWait();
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
