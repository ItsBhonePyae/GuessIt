package Controller;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.stage.Window;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Controller for {@code View/Asset_Management.fxml}. Loads the real rows from
 * the database, keeps the stats in sync, and opens the add-asset dialog.
 */
public class Asset_Management_Controller implements Initializable {

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("MMM d, yyyy");
    private static final Path MEDIA_LIBRARY =
            Path.of("src/main/resources/assets/VideoFiles");
    private static final Path MEDIA_LIBRARY_BUILD =
            Path.of("target/classes/assets/VideoFiles");

    @FXML private TextField searchField;
    @FXML private Button addNewButton;
    @FXML private Label totalMoviesLabel;
    @FXML private Label totalSongsLabel;
    @FXML private Label totalActiveLabel;
    @FXML private Label totalAssetsLabel;
    @FXML private Label resultCountLabel;
    @FXML private ComboBox<String> typeFilter;
    @FXML private ComboBox<String> statusFilter;
    @FXML private TableView<AssetRow> assetTable;
    @FXML private TableColumn<AssetRow, String> titleColumn;
    @FXML private TableColumn<AssetRow, String> categoryColumn;
    @FXML private TableColumn<AssetRow, String> hintColumn;
    @FXML private TableColumn<AssetRow, String> levelColumn;
    @FXML private TableColumn<AssetRow, String> durationColumn;
    @FXML private TableColumn<AssetRow, String> statusColumn;
    @FXML private TableColumn<AssetRow, String> createdAtColumn;
    @FXML private TableColumn<AssetRow, String> actionColumn;

    private final ObservableList<AssetRow> assets = FXCollections.observableArrayList();
    private FilteredList<AssetRow> filteredAssets;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        configureColumns();

        typeFilter.setItems(FXCollections.observableArrayList("All types", "Movie", "Song"));
        typeFilter.setValue("All types");
        statusFilter.setItems(FXCollections.observableArrayList("Any status", "Active", "Inactive"));
        statusFilter.setValue("Any status");

        filteredAssets = new FilteredList<>(assets, row -> true);
        assetTable.setItems(filteredAssets);

        searchField.textProperty().addListener((observable, oldValue, newValue) -> applyFilter());
        typeFilter.valueProperty().addListener((observable, oldValue, newValue) -> applyFilter());
        statusFilter.valueProperty().addListener((observable, oldValue, newValue) -> applyFilter());

        reload();
    }

    // ------------------------------------------------------------------
    // Table setup
    // ------------------------------------------------------------------

    private void configureColumns() {
        titleColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().title()));
        categoryColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().category()));
        hintColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().hint()));
        levelColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().difficulty()));
        durationColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().duration()));
        createdAtColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                cell.getValue().createdAt() == null
                        ? "—"
                        : DATE_FORMAT.format(cell.getValue().createdAt())));

        statusColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().status()));
        statusColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String status, boolean empty) {
                super.updateItem(status, empty);
                if (empty || status == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                Label pill = new Label(status);
                pill.getStyleClass().addAll("pill",
                        "Active".equals(status) ? "pill-active" : "pill-inactive");
                setText(null);
                setGraphic(pill);
            }
        });

        actionColumn.setCellFactory(column -> new TableCell<>() {
            private final Button deleteButton = new Button("Delete");

            {
                deleteButton.getStyleClass().addAll("row-action", "row-action-danger");
                deleteButton.setOnAction(event -> {
                    if (getTableRow() != null && getTableRow().getItem() != null) {
                        confirmDelete(getTableRow().getItem());
                    }
                });
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(null);
                setGraphic(empty ? null : deleteButton);
            }
        });
    }

    // ------------------------------------------------------------------
    // Loading / filtering
    // ------------------------------------------------------------------

    private void reload() {
        try {
            List<AssetRow> rows = AssetDao.listAssets();
            assets.setAll(rows);
            updateStats();
            applyFilter();
        } catch (SQLException ex) {
            assets.clear();
            updateStats();
            applyFilter();
            showError("Could not load assets",
                    "The database could not be read. Check that MySQL is running.\n\n"
                            + rootMessage(ex));
        }
    }

    private void updateStats() {
        long movies = assets.stream().filter(row -> "Movie".equals(row.type())).count();
        long songs = assets.stream().filter(row -> "Song".equals(row.type())).count();
        long active = assets.stream().filter(AssetRow::active).count();

        totalMoviesLabel.setText(Long.toString(movies));
        totalSongsLabel.setText(Long.toString(songs));
        totalActiveLabel.setText(Long.toString(active));
        totalAssetsLabel.setText(Long.toString(assets.size()));
    }

    private void applyFilter() {
        if (filteredAssets == null) {
            return;
        }
        String query = searchField.getText() == null
                ? ""
                : searchField.getText().trim().toLowerCase();
        String type = typeFilter.getValue();
        String status = statusFilter.getValue();

        filteredAssets.setPredicate(row -> {
            boolean matchesQuery = query.isEmpty()
                    || contains(row.title(), query)
                    || contains(row.category(), query)
                    || contains(row.type(), query)
                    || contains(row.hint(), query);
            boolean matchesType = type == null || type.startsWith("All")
                    || type.equalsIgnoreCase(row.type());
            boolean matchesStatus = status == null || status.startsWith("Any")
                    || status.equalsIgnoreCase(row.status());
            return matchesQuery && matchesType && matchesStatus;
        });

        int count = filteredAssets.size();
        resultCountLabel.setText(count + (count == 1 ? " item" : " items"));
    }

    private static boolean contains(String value, String query) {
        return value != null && value.toLowerCase().contains(query);
    }

    // ------------------------------------------------------------------
    // Actions
    // ------------------------------------------------------------------

    @FXML
    private void onAddNew(ActionEvent event) {
        try {
            AddAssetDialogController.open(window(), this::reload);
        } catch (IOException ex) {
            showError("Could not open the add asset form", rootMessage(ex));
        }
    }

    private void confirmDelete(AssetRow row) {
        ButtonType deleteType = new ButtonType("Delete", ButtonBar.ButtonData.OK_DONE);
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Delete \"" + row.title() + "\" and its media files?\n\n"
                        + "This removes the content, its scenes and hints from the database.",
                ButtonType.CANCEL, deleteType);
        confirm.setTitle("Delete asset");
        confirm.setHeaderText(null);
        if (window() != null) {
            confirm.initOwner(window());
        }

        if (confirm.showAndWait()
                .filter(button -> button.getButtonData() == ButtonBar.ButtonData.OK_DONE)
                .isEmpty()) {
            return;
        }

        try {
            List<String> paths = AssetDao.deleteAsset(row.contentId());
            deleteMediaFolders(paths);
            reload();
        } catch (SQLException ex) {
            showError("Could not delete the asset", rootMessage(ex));
        }
    }

    /**
     * The stored paths look like {@code /assets/VideoFiles/<folder>/<file>}.
     * Delete the matching folder from the source resources and the build
     * output so the next scan does not find orphan files.
     */
    private static void deleteMediaFolders(List<String> filePaths) {
        Set<String> folders = new HashSet<>();
        String marker = "/assets/VideoFiles/";
        for (String filePath : filePaths) {
            if (filePath == null) {
                continue;
            }
            int markerIndex = filePath.indexOf(marker);
            if (markerIndex < 0) {
                continue;
            }
            String relative = filePath.substring(markerIndex + marker.length());
            int slash = relative.indexOf('/');
            if (slash > 0) {
                folders.add(relative.substring(0, slash));
            }
        }
        for (String folder : folders) {
            deleteRecursively(MEDIA_LIBRARY.resolve(folder));
            deleteRecursively(MEDIA_LIBRARY_BUILD.resolve(folder));
        }
    }

    private static void deleteRecursively(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(root)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Keep going: a locked file should not stop the cleanup.
                }
            });
        } catch (IOException ignored) {
            // Nothing else to do.
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private Window window() {
        return addNewButton.getScene() == null ? null : addNewButton.getScene().getWindow();
    }

    private void showError(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        if (window() != null) {
            alert.initOwner(window());
        }
        alert.showAndWait();
    }

    private static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return message == null || message.isBlank()
                ? current.getClass().getSimpleName()
                : message;
    }
}
