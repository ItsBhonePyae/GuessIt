package MainApp.admin.controller;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.PauseTransition;
import javafx.animation.TranslateTransition;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.util.Duration;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Circle;
import javafx.scene.layout.VBox;
import MainApp.util.Icons;
import org.kordamp.ikonli.feather.Feather;
import MainApp.admin.dao.UserDao;
import MainApp.admin.model.UserFilterCriteria;
import MainApp.admin.model.UserRow;
import MainApp.admin.util.AdminModalHost;
import MainApp.admin.util.AdminSession;
import MainApp.util.Toast;

import java.io.IOException;
import java.net.URL;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;

/**
 * User Management page: accounts are shown as cards, four per row and twelve
 * per page, with the page buttons underneath.
 */
public class UserManagementController implements javafx.fxml.Initializable, AdminPage {

    private static final int COLUMNS = 4;
    private static final int ROWS_VISIBLE = 3;
    private static final int PAGE_SIZE = COLUMNS * ROWS_VISIBLE;

    @FXML private TextField searchField;
    @FXML private ScrollPane cardScroll;
    @FXML private GridPane cardGrid;
    @FXML private Button prevPageButton;
    @FXML private Button nextPageButton;
    @FXML private Label pageLabel;
    @FXML private Label statusLabel;
    @FXML private Label totalPlayersLabel;
    @FXML private Label adminsCountLabel;
    @FXML private Label playersStatIcon;
    @FXML private Label adminsStatIcon;
    @FXML private Button allFilterButton;
    @FXML private Button activeFilterButton;
    @FXML private Button suspendFilterButton;
    @FXML private Button banFilterButton;
    @FXML private Button deletedFilterButton;

    private String selectedRole = "All roles";
    private String selectedStatus = "All statuses";
    private LocalDate registeredFrom;
    private LocalDate registeredTo;

    private final List<UserRow> visibleUsers = new ArrayList<>();
    private final PauseTransition searchDebounce = new PauseTransition(Duration.millis(120));
    private boolean quietSearch;
    private int page = 1;
    private boolean pageVisible = true;
    private boolean disposed;
    private final List<javafx.animation.Animation> cardAnimations = new ArrayList<>();
    private javafx.beans.value.ChangeListener<String> searchListener;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        Icons.on(playersStatIcon, Feather.USERS, 18);
        Icons.on(adminsStatIcon, Feather.SHIELD, 18);
        Icons.on(prevPageButton, Feather.CHEVRON_LEFT, 16);
        Icons.on(nextPageButton, Feather.CHEVRON_RIGHT, 16);

        cardScroll.setFitToWidth(true);

        cardGrid.getColumnConstraints().clear();
        for (int i = 0; i < COLUMNS; i++) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(100.0 / COLUMNS);
            cardGrid.getColumnConstraints().add(column);
        }

        // Live search: every typed letter filters the cards straight away.
        searchDebounce.setOnFinished(event -> {
            if (disposed || !pageVisible) {
                return;
            }
            page = 1;
            load();
        });
        searchListener = (observable, before, after) -> {
            if (!quietSearch && !disposed && pageVisible) {
                searchDebounce.playFromStart();
            }
        };
        searchField.textProperty().addListener(searchListener);

        updateStatusFilterButtons();
        refresh();
    }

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
        stopCardAnimations();
        if (cardGrid != null) {
            cardGrid.getChildren().clear();
        }
        visibleUsers.clear();
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        onPageHidden();
        disposed = true;
        searchDebounce.stop();
        stopCardAnimations();
        if (searchField != null && searchListener != null) {
            searchField.textProperty().removeListener(searchListener);
            searchListener = null;
        }
        if (cardGrid != null) {
            cardGrid.getChildren().clear();
        }
        visibleUsers.clear();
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
            quietSearch = true;
            searchField.setText(pending);
            quietSearch = false;
        }
        load();
    }

    @FXML
    void applyFilters() {
        searchDebounce.stop();
        page = 1;
        load();
    }

    @FXML
    void filterAll() {
        setStatusFilter("All statuses");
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

    @FXML
    void filterDeleted() {
        setStatusFilter("deleted");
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
        updateStatusFilterButtons();
        load();
    }

    private void updateStatusFilterButtons() {
        setFilterButtonActive(allFilterButton, "All statuses".equalsIgnoreCase(selectedStatus));
        setFilterButtonActive(activeFilterButton, "active".equals(selectedStatus));
        setFilterButtonActive(suspendFilterButton, "suspended".equals(selectedStatus));
        setFilterButtonActive(banFilterButton, "banned".equals(selectedStatus));
        setFilterButtonActive(deletedFilterButton, "deleted".equals(selectedStatus));
    }

    private static void setFilterButtonActive(Button button, boolean active) {
        if (button == null) {
            return;
        }
        button.getStyleClass().remove("filter-pill-active");
        if (active) {
            button.getStyleClass().add("filter-pill-active");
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
        quietSearch = true;
        searchField.setText(criteria.search());
        quietSearch = false;
        selectedRole = criteria.role();
        selectedStatus = criteria.status();
        registeredFrom = criteria.registeredFrom();
        registeredTo = criteria.registeredTo();
        page = 1;
        updateStatusFilterButtons();
        load();
    }

    @FXML void clearFilters() {
        quietSearch = true;
        searchField.clear();
        quietSearch = false;
        searchDebounce.stop();
        selectedRole = "All roles";
        selectedStatus = "All statuses";
        registeredFrom = null;
        registeredTo = null;
        page = 1;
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
                Toast.success(statusLabel, "Created admin " + username);
            });
            AdminModalHost.show(root);
        } catch (IOException e) {
            AdminModalHost.showMessage("Could not open add admin form", e.getMessage());
        }
    }

    private void load() {
        if (disposed || !pageVisible) {
            return;
        }
        try {
            Map<String, Integer> roleCounts = UserDao.roleCounts();
            totalPlayersLabel.setText(String.valueOf(roleCounts.getOrDefault("player", 0)));
            adminsCountLabel.setText(String.valueOf(roleCounts.getOrDefault("admin", 0)));
            visibleUsers.clear();
            visibleUsers.addAll(UserDao.list(searchField.getText(), selectedRole,
                    selectedStatus, registeredFrom, registeredTo));
            renderPage();
        } catch (SQLException e) {
            statusLabel.setText("Database error: " + e.getMessage());
        }
    }

    private int pageCount() {
        return Math.max(1, (visibleUsers.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    }

    private void renderPage() {
        page = Math.max(1, Math.min(page, pageCount()));

        stopCardAnimations();
        cardGrid.getChildren().clear();
        int from = (page - 1) * PAGE_SIZE;
        int to = Math.min(visibleUsers.size(), from + PAGE_SIZE);
        List<UserRow> pageUsers = visibleUsers.subList(from, to);

        for (int i = 0; i < pageUsers.size(); i++) {
            cardGrid.add(userCard(pageUsers.get(i)), i % COLUMNS, i / COLUMNS);
        }
        if (pageUsers.isEmpty()) {
            Label empty = new Label("No users found");
            empty.getStyleClass().add("status");
            cardGrid.add(empty, 0, 0);
        }

        animateCards(pageUsers.size());

        pageLabel.setText(page + " / " + pageCount());
        prevPageButton.setDisable(page <= 1);
        nextPageButton.setDisable(page >= pageCount());
        statusLabel.setText(visibleUsers.size() + " user(s) found"
                + " · " + COLUMNS + " per row");
        cardScroll.setVvalue(0);
    }

    private void animateCards(int count) {
        for (int i = 0; i < count && i < cardGrid.getChildren().size(); i++) {
            Node card = cardGrid.getChildren().get(i);
            // Each card rises from under the grid, left to right.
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

    private StackPane userCard(UserRow user) {
        StackPane card = new StackPane();
        card.getStyleClass().add("user-card");
        boolean deleted = "deleted".equalsIgnoreCase(user.status());
        if (deleted) {
            card.getStyleClass().add("user-card-deleted");
        }
        card.setMaxWidth(Double.MAX_VALUE);

        StackPane avatar = new StackPane();
        javafx.scene.image.Image photo = MainApp.util.AvatarImages.load(user.avatarFile(), 128);
        if (photo != null) {
            javafx.scene.image.ImageView view = new javafx.scene.image.ImageView(photo);
            view.setFitWidth(58);
            view.setFitHeight(58);
            view.setPreserveRatio(true);
            view.setSmooth(true);
            Circle clip = new Circle(29, 29, 29);
            view.setClip(clip);
            avatar.getChildren().add(view);
            avatar.getStyleClass().addAll("user-card-avatar", "user-card-avatar-photo");
        } else {
            Label initial = new Label(user.username() == null || user.username().isBlank()
                    ? "?" : user.username().substring(0, 1).toUpperCase(Locale.ROOT));
            initial.getStyleClass().add("user-card-avatar-letter");
            avatar.getChildren().add(initial);
            avatar.getStyleClass().addAll("user-card-avatar", avatarStyle(user.status()));
        }

        boolean self = user.id() == AdminSession.id();
        boolean locked = self || deleted;

        Button close = new Button();
        close.setGraphic(Icons.of(Feather.X, 14));
        close.getStyleClass().add("user-card-close");
        close.setFocusTraversable(false);
        close.setVisible(!locked);
        close.setManaged(!locked);
        close.setOnAction(e -> confirmDelete(user));
        if (!locked) {
            close.setTooltip(new javafx.scene.control.Tooltip("Delete account"));
        }

        javafx.scene.control.ContextMenu actionsMenu = new javafx.scene.control.ContextMenu();
        actionsMenu.getItems().addAll(actions(user));
        Button menu = new Button();
        menu.setGraphic(Icons.of(Feather.MORE_HORIZONTAL, 16));
        menu.getStyleClass().add("user-card-menu");
        menu.setFocusTraversable(false);
        menu.setOnAction(e -> actionsMenu.show(menu, javafx.geometry.Side.BOTTOM, 0, 0));
        menu.setVisible(!locked);
        menu.setManaged(!locked);
        if (!locked) {
            menu.setTooltip(new javafx.scene.control.Tooltip("Account actions"));
        }

        Label you = new Label(deleted ? "Removed" : "You");
        you.getStyleClass().add("user-card-you");
        you.setVisible(locked);
        you.setManaged(locked);

        Button restore = new Button("Restore");
        restore.setGraphic(Icons.of(Feather.REFRESH_CW, 12));
        restore.getStyleClass().add("user-card-restore");
        restore.setFocusTraversable(false);
        restore.setTooltip(new javafx.scene.control.Tooltip("Restore account"));
        restore.setVisible(deleted);
        restore.setManaged(deleted);
        restore.setOnAction(e -> confirmRestore(user));

        Button clear = new Button("Clear");
        clear.setGraphic(Icons.of(Feather.EYE_OFF, 12));
        clear.getStyleClass().add("user-card-clear");
        clear.setFocusTraversable(false);
        clear.setTooltip(new javafx.scene.control.Tooltip(
                "Clear from the admin view (keeps the database row)"));
        clear.setVisible(deleted);
        clear.setManaged(deleted);
        clear.setOnAction(e -> confirmClear(user));

        Label name = new Label(nvl(user.username()));
        name.getStyleClass().add("user-card-name");
        Label email = new Label(nvl(user.email()));
        email.getStyleClass().add("user-card-email");
        email.setTooltip(new javafx.scene.control.Tooltip(nvl(user.email())));

        Label role = new Label(nvl(user.role()));
        role.getStyleClass().add("user-card-role");

        HBox meta = new HBox(8, statusPill(user.status()), role);
        meta.setAlignment(Pos.CENTER);

        VBox info = new VBox(6, avatar, name, email, meta);
        info.setAlignment(Pos.CENTER);

        HBox controls = new HBox(4, menu, you, restore, clear, close);
        controls.setAlignment(Pos.TOP_RIGHT);
        StackPane.setAlignment(controls, Pos.TOP_RIGHT);

        card.getChildren().addAll(info, controls);
        return card;
    }

    private static Label statusPill(String status) {
        String raw = nvl(status);
        Label pill = new Label(raw.isBlank() ? "Unknown"
                : "deleted".equalsIgnoreCase(raw) ? "Removed"
                : raw.substring(0, 1).toUpperCase(Locale.ROOT) + raw.substring(1));
        pill.getStyleClass().addAll("status-pill", switch (raw.toLowerCase(Locale.ROOT)) {
            case "active" -> "status-active";
            case "suspended" -> "status-suspended";
            case "banned" -> "status-banned";
            default -> "status-neutral";
        });
        return pill;
    }

    private static String avatarStyle(String status) {
        return switch (nvl(status).toLowerCase(Locale.ROOT)) {
            case "active" -> "user-card-avatar-active";
            case "suspended" -> "user-card-avatar-suspended";
            case "banned" -> "user-card-avatar-banned";
            case "deleted" -> "user-card-avatar-deleted";
            default -> "user-card-avatar-neutral";
        };
    }

    /** Compact replacement for the table's action buttons: suspend, unlock, ban. */
    private java.util.List<javafx.scene.control.MenuItem> actions(UserRow user) {
        java.util.List<javafx.scene.control.MenuItem> items = new ArrayList<>();
        boolean active = "active".equals(user.status());

        javafx.scene.control.MenuItem toggle = new javafx.scene.control.MenuItem(
                active ? "Suspend" : "Activate");
        toggle.setOnAction(e -> change(user, () -> UserDao.setStatus(user.id(),
                active ? "suspended" : "active", AdminSession.id(), user.username()),
                (active ? "Suspended " : "Activated ") + nvl(user.username())));

        javafx.scene.control.MenuItem unlock = new javafx.scene.control.MenuItem("Unlock");
        unlock.setOnAction(e -> change(user, () -> UserDao.unlock(user.id(),
                AdminSession.id(), user.username()),
                "Unlocked " + nvl(user.username())));

        javafx.scene.control.MenuItem ban = new javafx.scene.control.MenuItem("Ban");
        ban.setDisable("banned".equals(user.status()));
        ban.setOnAction(e -> AdminModalHost.showConfirmation("Ban user",
                "Ban " + nvl(user.username()) + "? They will no longer be able to use their account.",
                confirmed -> {
                    if (confirmed) {
                        change(user, () -> UserDao.setStatus(user.id(), "banned",
                                AdminSession.id(), user.username()),
                                "Banned " + nvl(user.username()));
                    }
                }));

        items.add(toggle);
        items.add(unlock);
        items.add(ban);
        return items;
    }

    @FunctionalInterface
    private interface DbAction {
        boolean run() throws SQLException;
    }

    private void change(UserRow user, DbAction action, String success) {
        try {
            if (action.run()) {
                load();
                statusLabel.setText(success + " · logged to admin_log");
                Toast.success(statusLabel, success);
            }
        } catch (SQLException e) {
            String message = "Could not update " + nvl(user.username()) + ": " + e.getMessage();
            statusLabel.setText(message);
            Toast.error(statusLabel, message);
        }
    }

    private void confirmDelete(UserRow user) {
        AdminModalHost.showConfirmation("Delete account",
                "Remove " + nvl(user.username()) + "? They will no longer be able to sign in,"
                        + " and the account disappears from this list."
                        + " Their records stay in the database and the e-mail can be used again.",
                confirmed -> {
                    if (!confirmed) {
                        return;
                    }
                    try {
                        if (UserDao.softDelete(user.id(), AdminSession.id(),
                                user.username(), user.email())) {
                            load();
                            String message = "Removed " + nvl(user.username());
                            statusLabel.setText(message + " · logged to admin_log");
                            Toast.success(statusLabel, message);
                        }
                    } catch (SQLException e) {
                        Toast.error(statusLabel, "Delete failed: " + e.getMessage());
                    }
                });
    }

    private void confirmRestore(UserRow user) {
        AdminModalHost.showConfirmation("Restore account",
                "Restore " + nvl(user.username()) + "? The account becomes active again"
                        + " and its original e-mail address is put back.",
                confirmed -> {
                    if (!confirmed) {
                        return;
                    }
                    try {
                        if (UserDao.restore(user.id(), AdminSession.id(), user.username())) {
                            load();
                            String message = "Restored " + nvl(user.username());
                            statusLabel.setText(message + " · logged to admin_log");
                            Toast.success(statusLabel, message);
                        }
                    } catch (SQLException e) {
                        String message = "Could not restore " + nvl(user.username())
                                + ": " + e.getMessage();
                        statusLabel.setText(message);
                        Toast.error(statusLabel, message);
                    }
                });
    }

    private void confirmClear(UserRow user) {
        AdminModalHost.showConfirmation("Clear removed account",
                "Clear " + nvl(user.username()) + " from the admin console? Its database row stays,"
                        + " but it will no longer appear in this console or in the system.",
                confirmed -> {
                    if (!confirmed) {
                        return;
                    }
                    try {
                        if (UserDao.clear(user.id(), AdminSession.id(), user.username())) {
                            load();
                            String message = "Cleared " + nvl(user.username())
                                    + " from the admin view";
                            statusLabel.setText(message + " · logged to admin_log");
                            Toast.success(statusLabel, message);
                        }
                    } catch (SQLException e) {
                        String message = "Could not clear " + nvl(user.username())
                                + ": " + e.getMessage();
                        statusLabel.setText(message);
                        Toast.error(statusLabel, message);
                    }
                });
    }

    private static String nvl(String value) {
        return value == null ? "" : value;
    }
}
