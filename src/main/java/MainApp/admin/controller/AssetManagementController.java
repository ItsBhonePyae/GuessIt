package MainApp.admin.controller;

import MainApp.controller.AddAssetDialogController;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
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
import MainApp.util.AssetTypes;
import MainApp.util.Icons;
import MainApp.util.Toast;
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
 * Asset Management page: every asset is a poster card (five per row, fifteen
 * per page) taken from the TMDB poster stored when the asset was added.
 */
public class AssetManagementController implements javafx.fxml.Initializable, AdminPage {

    private static final int MAX_COLUMNS = 5;
    private static final int ROWS_VISIBLE = 3;
    /** Poster width bounds; the real width follows the column width. */
    private static final double MIN_POSTER_WIDTH = 112;
    private static final double MAX_POSTER_WIDTH = 190;
    private static final double GRID_GAP = 14;
    /** Left + right padding of the card grid inside the scroll pane. */
    private static final double GRID_PADDING_H = 8;

    /** Fixed card slots so loading never changes a card's width or height. */
    private static final double CARD_H_EXTRA = 18; // left/right padding 16 + borders 2
    private static final double CARD_V_EXTRA = 19; // top/bottom padding 17 + borders 2
    private static final double CARD_SPACING = 8;
    private static final double TITLE_HEIGHT = 34;
    private static final double META_HEIGHT = 14;
    private static final double BADGE_HEIGHT = 18;
    private static final double ACTION_HEIGHT = 25;
    private static final double CARD_HEIGHT_EXTRA = CARD_V_EXTRA + CARD_SPACING * 5
            + TITLE_HEIGHT + META_HEIGHT + BADGE_HEIGHT + ACTION_HEIGHT;
    private static final long MIN_LOADING_MS = 280;

    @FXML private TextField searchField;
    @FXML private ScrollPane cardScroll;
    @FXML private GridPane cardGrid;
    @FXML private Label emptyLabel;
    @FXML private Label statusLabel;
    @FXML private Label pageLabel;
    @FXML private Label totalMoviesLabel;
    @FXML private Label totalSongsLabel;
    @FXML private Label totalCelebritiesLabel;
    @FXML private Label totalEsterEggsLabel;
    @FXML private Label totalAssetsLabel;
    @FXML private Button prevButton;
    @FXML private Button nextButton;
    @FXML private Button fetchPostersButton;
    @FXML private ToggleButton allTypeToggle;
    @FXML private ToggleButton movieTypeToggle;
    @FXML private ToggleButton songTypeToggle;
    @FXML private ToggleButton celebrityTypeToggle;
    @FXML private ToggleButton esterEggTypeToggle;
    @FXML private ToggleButton removedTypeToggle;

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
    private final DoubleProperty shimmerPhase = new SimpleDoubleProperty(0);
    private final List<ShimmerPart> shimmerParts = new ArrayList<>();
    private Timeline shimmerTimeline;
    private PauseTransition loadReveal;
    private int loadToken;
    private boolean loading;
    private boolean layoutReady;
    private boolean introPlayed;
    private boolean showingSkeleton;
    private String loadStatusOverride;
    private double posterWidth = MIN_POSTER_WIDTH;
    private int columns = MAX_COLUMNS;
    private double lastViewportWidth = -1;
    private boolean pageVisible = true;
    private boolean disposed;
    private final List<Animation> cardAnimations = new ArrayList<>();
    private javafx.beans.value.ChangeListener<String> searchListener;
    private javafx.beans.value.ChangeListener<javafx.geometry.Bounds> viewportListener;
    private javafx.beans.value.ChangeListener<Number> shimmerListener;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        Icons.on(prevButton, Feather.CHEVRON_LEFT, 16);
        Icons.on(nextButton, Feather.CHEVRON_RIGHT, 16);

        cardScroll.setFitToWidth(true);

        searchDebounce.setOnFinished(event -> {
            if (disposed || !pageVisible) {
                return;
            }
            currentPage = 0;
            load();
        });
        searchListener = (observable, before, after) -> {
            if (!quietSearch && !disposed && pageVisible) {
                searchDebounce.playFromStart();
            }
        };
        searchField.textProperty().addListener(searchListener);

        // Keep the posters as large as the column allows.
        resizeDebounce.setOnFinished(event -> {
            if (disposed || !pageVisible) {
                return;
            }
            int previousColumns = columns;
            double width = measurePosterWidth();
            if (Math.abs(width - posterWidth) >= 1 || columns != previousColumns) {
                posterWidth = width;
                if (showingSkeleton) {
                    renderSkeleton(false);
                } else {
                    renderPage(false);
                }
            }
        });
        viewportListener = (observable, before, after) -> {
            if (after == null || after.getWidth() <= 0 || disposed || !pageVisible) {
                return;
            }
            if (!layoutReady) {
                layoutReady = true;
                lastViewportWidth = after.getWidth();
                posterWidth = measurePosterWidth();
                refresh();
                maybeAutoFetchPosters();
                return;
            }
            if (Math.abs(after.getWidth() - lastViewportWidth) < 2) {
                return;
            }
            lastViewportWidth = after.getWidth();
            resizeDebounce.playFromStart();
        };
        cardScroll.viewportBoundsProperty().addListener(viewportListener);
        boolean ready = cardScroll.getViewportBounds() != null
                && cardScroll.getViewportBounds().getWidth() > 0;
        posterWidth = ready ? measurePosterWidth() : MIN_POSTER_WIDTH;
        syncTypeToggles();

        shimmerListener = (observable, before, after) -> {
            if (!disposed && pageVisible) {
                applyShimmer(after.doubleValue());
            }
        };
        shimmerPhase.addListener(shimmerListener);
        shimmerTimeline = new Timeline(
                new KeyFrame(Duration.ZERO,
                        new KeyValue(shimmerPhase, 0, Interpolator.LINEAR)),
                new KeyFrame(Duration.millis(1150),
                        new KeyValue(shimmerPhase, 1, Interpolator.LINEAR)));
        shimmerTimeline.setCycleCount(Animation.INDEFINITE);

        if (ready) {
            layoutReady = true;
            lastViewportWidth = cardScroll.getViewportBounds().getWidth();
            refresh();
            maybeAutoFetchPosters();
        }
    }

    // ------------------------------------------------------------------
    // Asset type quick filters (All / Movies / Songs / Celebrity / Easter Eggs)
    // ------------------------------------------------------------------

    @FXML
    void showAllAssets() {
        selectAssetType("All types");
    }

    @FXML
    void showMovieAssets() {
        selectAssetType("Movie");
    }

    @FXML
    void showSongAssets() {
        selectAssetType("Song");
    }

    @FXML
    void showCelebrityAssets() {
        selectAssetType("Celebrity");
    }

    @FXML
    void showEsterEggAssets() {
        selectAssetType("Easter Egg");
    }

    @FXML
    void showRemovedAssets() {
        selectAssetType("Removed");
    }

    private void selectAssetType(String type) {
        if ("Removed".equals(type)) {
            selectedType = "All types";
            selectedStatus = "Deleted";
        } else {
            selectedType = type;
            if ("Deleted".equalsIgnoreCase(selectedStatus)) {
                selectedStatus = "Any status";
            }
        }
        syncTypeToggles();
        currentPage = 0;
        load();
    }

    private void syncTypeToggles() {
        boolean removed = "Deleted".equalsIgnoreCase(selectedStatus);
        String type = selectedType == null ? "All types" : selectedType;
        allTypeToggle.setSelected(!removed && "All types".equalsIgnoreCase(type));
        movieTypeToggle.setSelected(!removed && "Movie".equalsIgnoreCase(type));
        songTypeToggle.setSelected(!removed && "Song".equalsIgnoreCase(type));
        celebrityTypeToggle.setSelected(!removed && "Celebrity".equalsIgnoreCase(type));
        esterEggTypeToggle.setSelected(!removed
                && AssetTypes.EASTER_EGG.equals(AssetTypes.normalize(type)));
        removedTypeToggle.setSelected(removed);
        if (!allTypeToggle.isSelected() && !movieTypeToggle.isSelected()
                && !songTypeToggle.isSelected() && !celebrityTypeToggle.isSelected()
                && !esterEggTypeToggle.isSelected()
                && !removedTypeToggle.isSelected()) {
            allTypeToggle.setSelected(true);
        }
    }

    // ------------------------------------------------------------------
    // Page lifecycle
    // ------------------------------------------------------------------

    @Override
    public void onPageShown() {
        if (disposed) {
            return;
        }
        pageVisible = true;
    }

    @Override
    public void onPageHidden() {
        if (disposed) {
            return;
        }
        pageVisible = false;
        searchDebounce.stop();
        resizeDebounce.stop();
        if (loadReveal != null) {
            loadReveal.stop();
            loadReveal = null;
        }
        stopShimmer();
        stopCardAnimations();
        loadToken++;
        loading = false;
        showingSkeleton = false;
        filteredAssets.clear();
        if (cardGrid != null) {
            cardGrid.getChildren().clear();
        }
        if (emptyLabel != null) {
            emptyLabel.setVisible(false);
        }
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        onPageHidden();
        disposed = true;
        searchDebounce.stop();
        resizeDebounce.stop();
        if (loadReveal != null) {
            loadReveal.stop();
            loadReveal = null;
        }
        if (shimmerTimeline != null) {
            shimmerTimeline.stop();
            shimmerTimeline = null;
        }
        stopCardAnimations();
        if (searchField != null && searchListener != null) {
            searchField.textProperty().removeListener(searchListener);
            searchListener = null;
        }
        if (cardScroll != null && viewportListener != null) {
            cardScroll.viewportBoundsProperty().removeListener(viewportListener);
            viewportListener = null;
        }
        if (shimmerListener != null) {
            shimmerPhase.removeListener(shimmerListener);
            shimmerListener = null;
        }
        if (cardGrid != null) {
            cardGrid.getChildren().clear();
        }
        filteredAssets.clear();
    }

    private void stopCardAnimations() {
        for (Animation animation : cardAnimations) {
            animation.stop();
        }
        cardAnimations.clear();
    }

    @Override
    public void refresh() {
        if (disposed || !pageVisible) {
            return;
        }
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
                String message = "Asset added";
                statusLabel.setText(message);
                Toast.success(statusLabel, message);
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
        syncTypeToggles();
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
        syncTypeToggles();
        currentPage = 0;
        load();
    }

    // ------------------------------------------------------------------
    // Data
    // ------------------------------------------------------------------

    private void load() {
        load(null);
    }

    private void load(String statusOverride) {
        if (disposed || !pageVisible) {
            return;
        }
        if (loadReveal != null) {
            loadReveal.stop();
            loadReveal = null;
        }
        int token = ++loadToken;
        loadStatusOverride = statusOverride;
        loading = true;
        boolean intro = !introPlayed;
        showingSkeleton = intro;
        String search = searchField.getText() == null ? "" : searchField.getText();
        String type = selectedType;
        String status = selectedStatus;
        LocalDate from = createdFrom;
        LocalDate to = createdTo;

        if (intro) {
            renderSkeleton(true);
        }
        statusLabel.setText("Loading assets\u2026");
        long startedAt = System.nanoTime();
        Thread worker = new Thread(() -> {
            try {
                AssetStats stats = AssetAdminDao.stats();
                List<AssetRow> rows = AssetAdminDao.list(search, type, status, from, to);
                Platform.runLater(() -> completeLoad(token, stats, rows, startedAt, intro));
            } catch (SQLException | RuntimeException e) {
                Platform.runLater(() -> failLoad(token, e, intro));
            }
        }, "asset-load");
        worker.setDaemon(true);
        worker.start();
    }

    private void completeLoad(int token, AssetStats stats, List<AssetRow> rows,
                              long startedAt, boolean intro) {
        if (token != loadToken || disposed || !pageVisible) {
            return;
        }
        long elapsed = (System.nanoTime() - startedAt) / 1_000_000L;
        long wait = intro ? Math.max(0, MIN_LOADING_MS - elapsed) : 0;
        if (wait > 0) {
            PauseTransition reveal = new PauseTransition(Duration.millis(wait));
            loadReveal = reveal;
            reveal.setOnFinished(event -> {
                if (loadReveal == reveal) {
                    loadReveal = null;
                }
                if (token == loadToken && !disposed && pageVisible) {
                    applyLoaded(stats, rows, intro);
                }
            });
            reveal.play();
            return;
        }
        applyLoaded(stats, rows, intro);
    }

    private void applyLoaded(AssetStats stats, List<AssetRow> rows, boolean intro) {
        if (disposed || !pageVisible) {
            return;
        }
        loading = false;
        showingSkeleton = false;
        if (intro) {
            introPlayed = true;
        }
        totalMoviesLabel.setText(String.valueOf(stats.movies()));
        totalSongsLabel.setText(String.valueOf(stats.songs()));
        totalCelebritiesLabel.setText(String.valueOf(stats.celebrities()));
        totalEsterEggsLabel.setText(String.valueOf(stats.esterEggs()));
        totalAssetsLabel.setText(String.valueOf(stats.total()));
        filteredAssets.clear();
        filteredAssets.addAll(rows);
        renderPage(true);
        if (loadStatusOverride != null) {
            statusLabel.setText(loadStatusOverride);
            loadStatusOverride = null;
        }
    }

    private void failLoad(int token, Throwable error, boolean hadSkeleton) {
        if (token != loadToken || disposed || !pageVisible) {
            return;
        }
        loading = false;
        showingSkeleton = false;
        loadStatusOverride = null;
        stopShimmer();
        if (hadSkeleton) {
            filteredAssets.clear();
            cardGrid.getChildren().clear();
            emptyLabel.setVisible(false);
            pageLabel.setText("1 / 1");
            prevButton.setDisable(true);
            nextButton.setDisable(true);
        }
        statusLabel.setText("Database error: " + error.getMessage());
    }

    // ------------------------------------------------------------------
    // Poster backfill for assets that predate the TMDB integration
    // ------------------------------------------------------------------

    /** Runs the backfill once per visit, quietly, when a key is available. */
    private void maybeAutoFetchPosters() {
        if (autoFetchTried || disposed || !pageVisible) {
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
        if (posterFetchRunning || disposed || !pageVisible) {
            return;
        }
        if (!TmdbConfig.configured()) {
            if (!automatic) {
                String message = "Add your TMDB API key to fetch posters: set TMDB_API_KEY in .env";
                statusLabel.setText(message);
                Toast.info(statusLabel, message);
            }
            return;
        }

        List<AssetAdminDao.PosterTarget> targets;
        try {
            targets = AssetAdminDao.missingPosters();
        } catch (SQLException e) {
            statusLabel.setText("Database error: " + e.getMessage());
            Toast.error(statusLabel, "Database error: " + e.getMessage());
            return;
        }
        if (targets.isEmpty()) {
            if (!automatic) {
                statusLabel.setText("Every asset already has a poster.");
                Toast.info(statusLabel, "Every asset already has a poster");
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
                    if (disposed || !pageVisible) {
                        return;
                    }
                    fetchPostersButton.setText("Fetching " + progress + "/" + total);
                    statusLabel.setText("Poster " + progress + " of " + total + ": "
                            + outcome.title() + (outcome.ok() ? " ✓" : " — " + outcome.message()));
                });
            }
            final int fetched = total - missing.size();
            Platform.runLater(() -> finishedPosterFetch(fetched, total, missing, automatic));
        }, "tmdb-posters");
        thread.setDaemon(true);
        thread.start();
    }

    private void finishedPosterFetch(int fetched, int total, List<String> missing,
                                     boolean automatic) {
        posterFetchRunning = false;
        if (disposed) {
            return;
        }
        fetchPostersButton.setDisable(false);
        fetchPostersButton.setText("Fetch posters");
        if (!pageVisible) {
            return;
        }
        String message;
        if (fetched == total) {
            message = total == 1 ? "Poster downloaded from TMDB."
                    : total + " posters downloaded from TMDB.";
        } else {
            message = fetched + " of " + total + " posters downloaded"
                    + (missing.isEmpty() ? "." : " \u2014 no TMDB match for: "
                            + String.join(", ", missing));
        }
        if (!automatic) {
            if (fetched == total) {
                Toast.success(statusLabel, message);
            } else {
                Toast.error(statusLabel, message);
            }
        }
        load(message);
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

    private int pageSize() {
        return columns * ROWS_VISIBLE;
    }

    private int pageCount() {
        return Math.max(1, (filteredAssets.size() + pageSize() - 1) / pageSize());
    }

    private void renderPage() {
        renderPage(true);
    }

    /**
     * Fits as many full card columns as the window allows (at most five) and
     * returns the widest poster for that column count, clamped so cards stay
     * readable on small and huge windows.
     */
    private double measurePosterWidth() {
        double viewport = cardScroll.getViewportBounds() != null
                && cardScroll.getViewportBounds().getWidth() > 0
                ? cardScroll.getViewportBounds().getWidth()
                : cardScroll.getWidth();
        if (viewport <= 0) {
            viewport = 1000;
        }
        double minCard = MIN_POSTER_WIDTH + CARD_H_EXTRA;
        double available = Math.max(minCard, viewport - GRID_PADDING_H);
        columns = Math.max(1, Math.min(MAX_COLUMNS,
                (int) Math.floor((available + GRID_GAP) / (minCard + GRID_GAP))));
        double column = (available - GRID_GAP * (columns - 1)) / columns;
        double poster = Math.floor(column) - CARD_H_EXTRA;
        return Math.max(MIN_POSTER_WIDTH, Math.min(MAX_POSTER_WIDTH, poster));
    }

    private void renderPage(boolean animate) {
        stopShimmer();
        stopCardAnimations();
        int previousPageSize = pageSize();
        int firstVisible = currentPage * previousPageSize;

        posterWidth = measurePosterWidth();
        if (pageSize() != previousPageSize) {
            // Keep showing roughly the same assets after the column count changes.
            currentPage = firstVisible / pageSize();
        }
        currentPage = Math.max(0, Math.min(currentPage, pageCount() - 1));

        cardGrid.getChildren().clear();
        int from = currentPage * pageSize();
        int to = Math.min(filteredAssets.size(), from + pageSize());
        List<AssetRow> pageAssets = filteredAssets.subList(from, to);

        for (int i = 0; i < pageAssets.size(); i++) {
            addGridCard(assetCard(pageAssets.get(i)), i);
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
                : "Showing " + (from + 1) + "\u2013" + to + " of " + filteredAssets.size()
                        + " assets");
        if (animate) {
            cardScroll.setVvalue(0);
        }
    }

    private double cardWidth() {
        return posterWidth + CARD_H_EXTRA;
    }

    private double cardHeight() {
        return posterWidth * 1.5 + CARD_HEIGHT_EXTRA;
    }

    private void renderSkeleton(boolean animate) {
        stopShimmer();
        stopCardAnimations();
        cardGrid.getChildren().clear();
        for (int i = 0; i < pageSize(); i++) {
            addGridCard(skeletonCard(), i);
        }
        emptyLabel.setVisible(false);
        pageLabel.setText("1 / 1");
        prevButton.setDisable(true);
        nextButton.setDisable(true);
        if (animate) {
            animateCards(cardGrid.getChildren().size());
        }
        startShimmer();
    }

    private void startShimmer() {
        if (disposed || !pageVisible || shimmerTimeline == null || shimmerParts.isEmpty()) {
            return;
        }
        applyShimmer(0);
        shimmerTimeline.playFromStart();
    }

    private void stopShimmer() {
        if (shimmerTimeline != null) {
            shimmerTimeline.stop();
        }
        shimmerParts.clear();
    }

    private void applyShimmer(double phase) {
        for (ShimmerPart part : shimmerParts) {
            part.apply(phase);
        }
    }

    private StackPane shimmerSlot(double width, double height, double arc) {
        StackPane slot = new StackPane();
        slot.getStyleClass().addAll("skeleton-block",
                height > 80 ? "skeleton-poster-block" : "skeleton-label-block");
        slot.setMinSize(width, height);
        slot.setPrefSize(width, height);
        slot.setMaxSize(width, height);

        Rectangle clip = new Rectangle(width, height);
        clip.setArcWidth(arc);
        clip.setArcHeight(arc);
        slot.setClip(clip);

        double thickness = Math.max(32, width * 0.6);
        Region shine = new Region();
        shine.getStyleClass().add("skeleton-shine");
        shine.setManaged(false);
        shine.setMouseTransparent(true);
        shine.resizeRelocate(0, 0, thickness, height);
        shimmerParts.add(new ShimmerPart(shine, -thickness, width));
        slot.getChildren().add(shine);
        return slot;
    }

    private VBox skeletonCard() {
        VBox card = new VBox(CARD_SPACING);
        card.getStyleClass().addAll("asset-card", "asset-card-skeleton");
        card.setAlignment(Pos.TOP_CENTER);
        fixCardSize(card);

        StackPane poster = shimmerSlot(posterWidth, posterWidth * 1.5, 20);

        VBox titleBars = new VBox(6,
                shimmerSlot(posterWidth * 0.72, 8, 8),
                shimmerSlot(posterWidth * 0.46, 8, 8));
        titleBars.setAlignment(Pos.CENTER);
        fixHeight(titleBars, TITLE_HEIGHT);

        StackPane metaWrap = new StackPane(
                shimmerSlot(posterWidth * 0.42, 7, 7));
        metaWrap.setAlignment(Pos.CENTER);
        fixHeight(metaWrap, META_HEIGHT);

        HBox badgeRow = new HBox(shimmerSlot(46, 14, 28));
        badgeRow.setAlignment(Pos.CENTER);
        fixHeight(badgeRow, BADGE_HEIGHT);

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        double actionWidth = Math.min(52, posterWidth * 0.38);
        HBox actionRow = new HBox(6,
                shimmerSlot(actionWidth, 18, 12),
                shimmerSlot(actionWidth, 18, 12));
        actionRow.setAlignment(Pos.CENTER);
        fixHeight(actionRow, ACTION_HEIGHT);

        card.getChildren().addAll(poster, titleBars, metaWrap, badgeRow, spacer,
                actionRow);
        return card;
    }

    /** Places a card in the fixed column grid so partial rows stay aligned. */
    private void addGridCard(javafx.scene.Node card, int index) {
        int cols = Math.max(1, columns);
        cardGrid.add(card, index % cols, index / cols);
    }

    private void fixCardSize(VBox card) {
        double width = cardWidth();
        double height = cardHeight();
        card.setMinSize(width, height);
        card.setPrefSize(width, height);
        card.setMaxSize(width, height);
    }

    private static void fixHeight(Region region, double height) {
        region.setMinHeight(height);
        region.setPrefHeight(height);
        region.setMaxHeight(height);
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
            cardAnimations.add(rise);
            cardAnimations.add(fade);
            rise.play();
            fade.play();
        }
    }

    // ------------------------------------------------------------------
    // Card
    // ------------------------------------------------------------------

    private VBox assetCard(AssetRow asset) {
        VBox card = new VBox(CARD_SPACING);
        card.getStyleClass().add("asset-card");
        if (asset.deleted()) {
            card.getStyleClass().add("asset-card-deleted");
        }
        card.setAlignment(Pos.TOP_CENTER);
        fixCardSize(card);

        card.getChildren().add(posterBox(asset, card));

        Label title = new Label(asset.title());
        title.getStyleClass().add("asset-card-title");
        title.setWrapText(true);
        title.setMinWidth(posterWidth);
        title.setPrefWidth(posterWidth);
        title.setMaxWidth(posterWidth);
        fixHeight(title, TITLE_HEIGHT);
        title.setAlignment(Pos.CENTER);
        title.setTextOverrun(OverrunStyle.ELLIPSIS);
        Rectangle titleClip = new Rectangle(posterWidth, TITLE_HEIGHT);
        title.setClip(titleClip);

        Label meta = new Label(asset.metaLine());
        meta.getStyleClass().add("asset-card-meta");
        meta.setMinWidth(posterWidth);
        meta.setPrefWidth(posterWidth);
        meta.setMaxWidth(posterWidth);
        meta.setAlignment(Pos.CENTER);
        meta.setTextOverrun(OverrunStyle.ELLIPSIS);
        fixHeight(meta, META_HEIGHT);

        Label status = new Label(asset.deleted() ? "Removed" : asset.status());
        status.getStyleClass().addAll("asset-pill", switch (asset.status()) {
            case "Active" -> "asset-pill-active";
            case "Inactive" -> "asset-pill-inactive";
            default -> "asset-pill-deleted";
        });

        HBox badgeRow = new HBox(6, status);
        badgeRow.setAlignment(Pos.CENTER);
        fixHeight(badgeRow, BADGE_HEIGHT);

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
            view.setFitHeight(posterWidth * 1.5);
            view.setPreserveRatio(true);
            view.setSmooth(true);
            Rectangle clip = new Rectangle(posterWidth, posterWidth * 1.5);
            clip.setArcWidth(14);
            clip.setArcHeight(14);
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
            StackPane.setMargin(length, new javafx.geometry.Insets(0, 6, 6, 0));
            box.getChildren().add(length);
        }

        if (!asset.deleted()) {
            Button remove = new Button();
            remove.setGraphic(Icons.of(Feather.X, 14));
            remove.getStyleClass().add("asset-card-close");
            remove.setFocusTraversable(false);
            remove.setTooltip(new Tooltip("Remove asset"));
            remove.setOnAction(event -> confirmDelete(asset));
            StackPane.setAlignment(remove, Pos.TOP_RIGHT);
            StackPane.setMargin(remove, new javafx.geometry.Insets(6, 6, 0, 0));
            box.getChildren().add(remove);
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
        fixHeight(row, ACTION_HEIGHT);

        if (asset.deleted()) {
            Button restore = new Button("Restore");
            restore.getStyleClass().addAll("asset-card-action", "asset-card-action-primary");
            restore.setOnAction(event -> restoreAsset(asset));
            Button clear = new Button("Clear");
            clear.getStyleClass().addAll("asset-card-action", "asset-card-action-danger");
            clear.setOnAction(event -> confirmClearAsset(asset));
            row.getChildren().addAll(restore, clear);
            return row;
        }

        boolean active = asset.active();
        boolean easterEgg = AssetTypes.EASTER_EGG.equals(AssetTypes.normalize(asset.type()));
        Button edit = new Button("Edit");
        edit.getStyleClass().addAll("asset-card-action", "asset-card-action-neutral");
        edit.setOnAction(event -> editAsset(asset));

        Button toggle = new Button(active ? "Disable" : "Enable");
        toggle.getStyleClass().addAll("asset-card-action",
                active ? "asset-card-action-danger" : "asset-card-action-primary");
        toggle.setOnAction(event -> change(asset, () ->
                AssetAdminDao.setActive(asset.id(), !active, AdminSession.id(), asset.title()),
                (active ? "Disabled '" : "Enabled '") + asset.title() + "'"
                        + (!active && easterEgg
                        ? " · any previous Easter Egg was disabled" : "")));
        row.getChildren().addAll(edit, toggle);
        return row;
    }

    private void editAsset(AssetRow asset) {
        try {
            AddAssetDialogController.openEdit(
                    cardGrid.getScene().getWindow(), asset.id(), () -> {
                        load();
                        String message = "Saved changes to '" + asset.title() + "'";
                        statusLabel.setText(message + ".");
                        Toast.success(statusLabel, message);
                    });
        } catch (IOException | SQLException e) {
            String message = "Could not edit asset: " + e.getMessage();
            statusLabel.setText(message);
            Toast.error(statusLabel, message);
        }
    }

    private void change(AssetRow asset, DbAction action, String success) {
        try {
            if (action.run()) {
                load();
                statusLabel.setText(success + " · logged to admin_log");
                Toast.success(statusLabel, success);
            }
        } catch (SQLException e) {
            String message = "Database error: " + e.getMessage();
            statusLabel.setText(message);
            Toast.error(statusLabel, message);
        }
    }

    private void confirmDelete(AssetRow asset) {
        AdminModalHost.showConfirmation("Remove asset",
                "Remove '" + asset.title() + "'? It will move to Removed and can be restored"
                        + " from the Removed view. Existing game history is kept.",
                confirmed -> {
                    if (confirmed) {
                        change(asset, () -> AssetAdminDao.delete(asset.id(),
                                AdminSession.id(), asset.title()),
                                "Removed '" + asset.title() + "'");
                    }
                });
    }

    private void confirmClearAsset(AssetRow asset) {
        AdminModalHost.showConfirmation("Clear asset",
                "Clear '" + asset.title() + "' from the admin console? Its database row stays,"
                        + " but it will no longer appear in this console or in the system.",
                confirmed -> {
                    if (confirmed) {
                        change(asset, () -> AssetAdminDao.clear(asset.id(),
                                AdminSession.id(), asset.title()),
                                "Cleared '" + asset.title() + "' from the admin view");
                    }
                });
    }

    private void restoreAsset(AssetRow asset) {
        try {
            AddAssetDialogController.openRestore(
                    cardGrid.getScene().getWindow(), asset.id(), () -> {
                        load();
                        String message = "Restored '" + asset.title()
                                + "' with replacement media as inactive.";
                        statusLabel.setText(message);
                        Toast.success(statusLabel, message);
                    });
        } catch (IOException | SQLException e) {
            String message = "Could not restore asset: " + e.getMessage();
            statusLabel.setText(message);
            Toast.error(statusLabel, message);
        }
    }

    @FunctionalInterface
    private interface DbAction {
        boolean run() throws SQLException;
    }

    private record ShimmerPart(Node node, double start, double end) {
        void apply(double phase) {
            node.setTranslateX(start + (end - start) * phase);
        }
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
