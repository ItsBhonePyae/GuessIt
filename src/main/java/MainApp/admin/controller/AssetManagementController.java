package MainApp.admin.controller;

import MainApp.controller.AddAssetDialogController;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.PauseTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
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
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;
import MainApp.admin.dao.AssetAdminDao;
import MainApp.admin.model.AssetFilterCriteria;
import MainApp.admin.model.AssetRow;
import MainApp.admin.model.AssetStats;
import MainApp.admin.util.AdminModalHost;
import MainApp.admin.util.AdminSession;
import MainApp.admin.util.SmoothScroll;
import MainApp.util.Icons;
import MainApp.tmdb.PosterStore;
import MainApp.tmdb.TmdbConfig;
import MainApp.tmdb.TmdbEnrichment;
import org.kordamp.ikonli.feather.Feather;

import java.io.IOException;
import java.net.URL;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

/**
 * Asset Management page: every asset is a poster card (four per row, twelve
 * per page) taken from the TMDB poster stored when the asset was added.
 */
public class AssetManagementController implements javafx.fxml.Initializable, AdminPage {

    private static final int COLUMNS = 4;
    private static final int ROWS_VISIBLE = 3;
    private static final int PAGE_SIZE = COLUMNS * ROWS_VISIBLE;
    /** Poster width bounds; the real width follows the column width. */
    private static final double MIN_POSTER_WIDTH = 150;
    private static final double MAX_POSTER_WIDTH = 250;
    private static final double GRID_GAP = 16;

    @FXML private TextField searchField;
    @FXML private ScrollPane cardScroll;
    @FXML private GridPane cardGrid;
    @FXML private Label emptyLabel;
    @FXML private Label statusLabel;
    @FXML private Label pageLabel;
    @FXML private Label totalMoviesLabel;
    @FXML private Label totalSongsLabel;
    @FXML private Label totalCelebritiesLabel;
    @FXML private Label totalAssetsLabel;
    @FXML private Button prevButton;
    @FXML private Button nextButton;
    @FXML private Button fetchPostersButton;

    private final List<AssetRow> filteredAssets = new ArrayList<>();
    private final PauseTransition searchDebounce = new PauseTransition(Duration.millis(120));
    private boolean quietSearch;
    private int currentPage;
    private String selectedType = "All types";
    private String selectedStatus = "Any status";
    private LocalDate createdFrom;
    private LocalDate createdTo;
    private boolean posterFetchRunning;
    private boolean autoFetchTried;
    private final PauseTransition resizeDebounce = new PauseTransition(Duration.millis(140));
    private double posterWidth = MIN_POSTER_WIDTH;
    private double lastViewportWidth = -1;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        Icons.on(prevButton, Feather.CHEVRON_LEFT, 16);
        Icons.on(nextButton, Feather.CHEVRON_RIGHT, 16);

        SmoothScroll.install(cardScroll);
        cardScroll.setFitToWidth(true);

        cardGrid.getColumnConstraints().clear();
        for (int i = 0; i < COLUMNS; i++) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(100.0 / COLUMNS);
            cardGrid.getColumnConstraints().add(column);
        }

        searchDebounce.setOnFinished(event -> {
            currentPage = 0;
            load();
        });
        searchField.textProperty().addListener((observable, before, after) -> {
            if (!quietSearch) {
                searchDebounce.playFromStart();
            }
        });

        // Keep the posters as large as the column allows.
        resizeDebounce.setOnFinished(event -> {
            double width = measurePosterWidth();
            if (Math.abs(width - posterWidth) >= 1) {
                posterWidth = width;
                renderPage(false);
            }
        });
        cardScroll.viewportBoundsProperty().addListener((observable, before, after) -> {
            if (after == null || after.getWidth() <= 0) {
                return;
            }
            if (Math.abs(after.getWidth() - lastViewportWidth) < 2) {
                return;
            }
            lastViewportWidth = after.getWidth();
            resizeDebounce.playFromStart();
        });
        posterWidth = measurePosterWidth();

        refresh();
        maybeAutoFetchPosters();
    }

    // ------------------------------------------------------------------
    // Page lifecycle
    // ------------------------------------------------------------------

    @Override
    public void refresh() {
        load();
    }

    @FXML
    void applyFilters() {
        searchDebounce.stop();
        currentPage = 0;
        load();
    }

    @FXML
    void openAddDialog() {
        try {
            AddAssetDialogController.open(cardGrid.getScene().getWindow(), () -> {
                currentPage = 0;
                load();
            });
        } catch (IOException e) {
            AdminModalHost.showMessage("Could not open add asset form", e.getMessage());
        }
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
        quietSearch = true;
        searchField.setText(criteria.search());
        quietSearch = false;
        searchDebounce.stop();
        selectedType = criteria.type();
        selectedStatus = criteria.status();
        createdFrom = criteria.createdFrom();
        createdTo = criteria.createdTo();
        currentPage = 0;
        load();
    }

    @FXML
    void clearFilters() {
        quietSearch = true;
        searchField.clear();
        quietSearch = false;
        searchDebounce.stop();
        selectedType = "All types";
        selectedStatus = "Any status";
        createdFrom = null;
        createdTo = null;
        currentPage = 0;
        load();
    }

    // ------------------------------------------------------------------
    // Data
    // ------------------------------------------------------------------

    private void load() {
        try {
            AssetStats stats = AssetAdminDao.stats();
            totalMoviesLabel.setText(String.valueOf(stats.movies()));
            totalSongsLabel.setText(String.valueOf(stats.songs()));
            totalCelebritiesLabel.setText(String.valueOf(stats.celebrities()));
            totalAssetsLabel.setText(String.valueOf(stats.total()));

            filteredAssets.clear();
            filteredAssets.addAll(AssetAdminDao.list(searchField.getText(),
                    selectedType, selectedStatus, createdFrom, createdTo));
            renderPage();
        } catch (SQLException e) {
            statusLabel.setText("Database error: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Poster backfill for assets that predate the TMDB integration
    // ------------------------------------------------------------------

    /** Runs the backfill once per visit, quietly, when a key is available. */
    private void maybeAutoFetchPosters() {
        if (autoFetchTried) {
            return;
        }
        autoFetchTried = true;
        startPosterFetch(true);
    }

    @FXML
    void fetchPosters() {
        startPosterFetch(false);
    }

    private void startPosterFetch(boolean automatic) {
        if (posterFetchRunning) {
            return;
        }
        if (!TmdbConfig.configured()) {
            if (!automatic) {
                statusLabel.setText("Add your TMDB API key to fetch posters: "
                        + "set TMDB_API_KEY in .env");
            }
            return;
        }

        List<AssetAdminDao.PosterTarget> targets;
        try {
            targets = AssetAdminDao.missingPosters();
        } catch (SQLException e) {
            statusLabel.setText("Database error: " + e.getMessage());
            return;
        }
        if (targets.isEmpty()) {
            if (!automatic) {
                statusLabel.setText("Every asset already has a poster.");
            }
            return;
        }

        posterFetchRunning = true;
        fetchPostersButton.setDisable(true);
        fetchPostersButton.setText("Fetching…");
        statusLabel.setText("Fetching posters from TMDB for " + targets.size()
                + (targets.size() == 1 ? " asset…" : " assets…"));

        int total = targets.size();
        Thread thread = new Thread(() -> {
            int done = 0;
            List<String> missing = new ArrayList<>();
            for (AssetAdminDao.PosterTarget target : targets) {
                TmdbEnrichment.Outcome outcome = TmdbEnrichment.fetchPoster(target);
                done++;
                if (!outcome.ok()) {
                    missing.add(outcome.title());
                }
                final int progress = done;
                Platform.runLater(() -> {
                    fetchPostersButton.setText("Fetching " + progress + "/" + total);
                    statusLabel.setText("Poster " + progress + " of " + total + ": "
                            + outcome.title() + (outcome.ok() ? " ✓" : " — " + outcome.message()));
                });
            }
            final int fetched = total - missing.size();
            Platform.runLater(() -> finishedPosterFetch(fetched, total, missing));
        }, "tmdb-posters");
        thread.setDaemon(true);
        thread.start();
    }

    private void finishedPosterFetch(int fetched, int total, List<String> missing) {
        posterFetchRunning = false;
        fetchPostersButton.setDisable(false);
        fetchPostersButton.setText("Fetch posters");
        load();
        if (fetched == total) {
            statusLabel.setText(total == 1 ? "Poster downloaded from TMDB."
                    : total + " posters downloaded from TMDB.");
        } else {
            statusLabel.setText(fetched + " of " + total + " posters downloaded"
                    + (missing.isEmpty() ? "." : " · no TMDB match for: "
                            + String.join(", ", missing)));
        }
    }

    @FXML
    void handlePrevious() {
        if (currentPage > 0) {
            currentPage--;
            renderPage();
        }
    }

    @FXML
    void handleNext() {
        if (currentPage < pageCount() - 1) {
            currentPage++;
            renderPage();
        }
    }

    private int pageCount() {
        return Math.max(1, (filteredAssets.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    }

    private void renderPage() {
        renderPage(true);
    }

    /**
     * The widest poster that still fits four per row: the column width minus
     * the card padding, clamped so cards stay readable on small and huge
     * windows.
     */
    private double measurePosterWidth() {
        double available = cardScroll.getViewportBounds() != null
                && cardScroll.getViewportBounds().getWidth() > 0
                ? cardScroll.getViewportBounds().getWidth()
                : cardScroll.getWidth();
        if (available <= 0) {
            available = 1000;
        }
        double column = (available - GRID_GAP * (COLUMNS - 1) - 10) / COLUMNS;
        return Math.max(MIN_POSTER_WIDTH,
                Math.min(MAX_POSTER_WIDTH, Math.floor(column) - 24));
    }

    private void renderPage(boolean animate) {
        currentPage = Math.max(0, Math.min(currentPage, pageCount() - 1));

        posterWidth = measurePosterWidth();
        cardGrid.getChildren().clear();
        int from = currentPage * PAGE_SIZE;
        int to = Math.min(filteredAssets.size(), from + PAGE_SIZE);
        List<AssetRow> pageAssets = filteredAssets.subList(from, to);

        for (int i = 0; i < pageAssets.size(); i++) {
            cardGrid.add(assetCard(pageAssets.get(i)), i % COLUMNS, i / COLUMNS);
        }
        emptyLabel.setVisible(pageAssets.isEmpty());
        if (animate) {
            animateCards(pageAssets.size());
        }

        pageLabel.setText((currentPage + 1) + " / " + pageCount());
        prevButton.setDisable(currentPage == 0);
        nextButton.setDisable(currentPage >= pageCount() - 1);
        statusLabel.setText(filteredAssets.isEmpty()
                ? "0 assets found"
                : "Showing " + (from + 1) + "–" + to + " of " + filteredAssets.size()
                        + " assets");
        if (animate) {
            cardScroll.setVvalue(0);
        }
    }

    private void animateCards(int count) {
        for (int i = 0; i < count && i < cardGrid.getChildren().size(); i++) {
            Node card = cardGrid.getChildren().get(i);
            Duration delay = Duration.millis(Math.min(i, 11) * 38.0);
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
            rise.play();
            fade.play();
        }
    }

    // ------------------------------------------------------------------
    // Card
    // ------------------------------------------------------------------

    private VBox assetCard(AssetRow asset) {
        VBox card = new VBox(8);
        card.getStyleClass().add("asset-card");
        if (asset.deleted()) {
            card.getStyleClass().add("asset-card-deleted");
        }
        card.setAlignment(Pos.TOP_CENTER);

        card.getChildren().add(posterBox(asset, card));

        Label title = new Label(asset.title());
        title.getStyleClass().add("asset-card-title");
        title.setWrapText(true);
        title.setMaxWidth(posterWidth);
        title.setAlignment(Pos.CENTER);
        title.setMaxHeight(38);

        Label meta = new Label(asset.metaLine());
        meta.getStyleClass().add("asset-card-meta");
        meta.setMaxWidth(posterWidth);
        meta.setAlignment(Pos.CENTER);

        Label status = new Label(asset.status());
        status.getStyleClass().addAll("asset-pill", switch (asset.status()) {
            case "Active" -> "asset-pill-active";
            case "Inactive" -> "asset-pill-inactive";
            default -> "asset-pill-deleted";
        });

        HBox badgeRow = new HBox(6, status);
        badgeRow.setAlignment(Pos.CENTER);

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        card.getChildren().addAll(title, meta, badgeRow, spacer, actions(asset));
        return card;
    }

    private StackPane posterBox(AssetRow asset, VBox card) {
        StackPane box = new StackPane();
        box.getStyleClass().add("asset-poster-box");
        box.setMinSize(posterWidth, posterWidth * 1.5);
        box.setPrefSize(posterWidth, posterWidth * 1.5);
        box.setMaxSize(posterWidth, posterWidth * 1.5);

        Image image = PosterStore.load(asset.posterFile(), posterWidth * 2);
        if (image != null) {
            ImageView view = new ImageView(image);
            view.setFitWidth(posterWidth);
            view.setPreserveRatio(true);
            view.setSmooth(true);
            Rectangle clip = new Rectangle(posterWidth, posterWidth * 1.5);
            clip.setArcWidth(18);
            clip.setArcHeight(18);
            view.setClip(clip);
            box.getChildren().add(view);
            box.getStyleClass().add("asset-poster");
        } else {
            Label initials = new Label(initials(asset.title()));
            initials.getStyleClass().add("asset-poster-letter");
            box.getChildren().add(initials);
            box.getStyleClass().add("asset-poster-fallback");
        }

        if (asset.duration() != null && !"—".equals(asset.duration())) {
            Label length = new Label(asset.duration());
            length.getStyleClass().add("asset-poster-length");
            StackPane.setAlignment(length, Pos.BOTTOM_RIGHT);
            StackPane.setMargin(length, new javafx.geometry.Insets(0, 8, 8, 0));
            box.getChildren().add(length);
        }

        Tooltip tooltip = new Tooltip(asset.title()
                + (asset.genre() == null ? "" : "\n" + asset.genre())
                + (asset.hint() == null || "—".equals(asset.hint())
                        ? "" : "\nHint: " + asset.hint())
                + (asset.overview() == null || asset.overview().isBlank()
                        ? "" : "\n\n" + shorten(asset.overview(), 280)));
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(320);
        Tooltip.install(box, tooltip);
        Tooltip.install(card, tooltip);
        return box;
    }

    private HBox actions(AssetRow asset) {
        HBox row = new HBox(6);
        row.setAlignment(Pos.CENTER);
        row.setMaxWidth(Double.MAX_VALUE);

        if (asset.deleted()) {
            Button restore = new Button("Restore");
            restore.getStyleClass().addAll("asset-card-action", "asset-card-action-primary");
            restore.setOnAction(event -> restoreAsset(asset));
            row.getChildren().add(restore);
            return row;
        }

        boolean active = asset.active();
        Button edit = new Button("Edit");
        edit.getStyleClass().addAll("asset-card-action", "asset-card-action-neutral");
        edit.setOnAction(event -> editAsset(asset));

        Button toggle = new Button(active ? "Disable" : "Enable");
        toggle.getStyleClass().addAll("asset-card-action",
                active ? "asset-card-action-danger" : "asset-card-action-primary");
        toggle.setOnAction(event -> change(asset, () ->
                AssetAdminDao.setActive(asset.id(), !active, AdminSession.id(), asset.title())));
        row.getChildren().addAll(edit, toggle);
        return row;
    }

    private void editAsset(AssetRow asset) {
        try {
            AddAssetDialogController.openEdit(
                    cardGrid.getScene().getWindow(), asset.id(), () -> {
                        load();
                        statusLabel.setText("Saved changes to '" + asset.title() + "'.");
                    });
        } catch (IOException | SQLException e) {
            statusLabel.setText("Could not edit asset: " + e.getMessage());
        }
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
                    cardGrid.getScene().getWindow(), asset.id(), () -> {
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

    private static String initials(String title) {
        if (title == null || title.isBlank()) {
            return "?";
        }
        StringBuilder out = new StringBuilder();
        for (String word : title.trim().split("\\s+")) {
            if (out.length() == 2) {
                break;
            }
            if (!word.isBlank()) {
                out.append(word.substring(0, 1).toUpperCase(Locale.ROOT));
            }
        }
        return out.isEmpty() ? "?" : out.toString();
    }

    private static String shorten(String text, int max) {
        if (text.length() <= max) {
            return text;
        }
        return text.substring(0, max).trim() + "…";
    }
}
