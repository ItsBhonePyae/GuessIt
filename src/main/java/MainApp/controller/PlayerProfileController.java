package MainApp.controller;

import MainApp.dao.StreakDao;
import MainApp.model.User;
import MainApp.util.Anim;
import MainApp.util.AvatarBorders;
import MainApp.util.Icons;
import MainApp.util.Levels;
import MainApp.util.Navigator;
import MainApp.util.ProfileBanners;
import MainApp.util.RewardClaimAnimation;
import MainApp.util.Session;
import MainApp.util.Toast;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import org.kordamp.ikonli.feather.Feather;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Profile viewer shown as a modal over the current page. Banners, avatar
 * borders, rank, friends and social accounts are slots for later systems.
 */
public class PlayerProfileController {

    @FXML private StackPane profileRoot;
    @FXML private Region bannerArt;
    @FXML private Button editProfileButton;
    @FXML private Button closeButton;
    @FXML private VBox profileCard;
    @FXML private StackPane profileAvatar;
    @FXML private Label levelBadge;
    @FXML private Label profileName;
    @FXML private Label streakValue;
    @FXML private Label locationValue;
    @FXML private Label expValue;
    @FXML private Label rankValue;
    @FXML private Label friendsValue;
    @FXML private Button discordButton;
    @FXML private Button twitchButton;
    @FXML private Button youtubeButton;
    @FXML private ScrollPane rewardsScroll;
    @FXML private HBox milestoneRow;
    @FXML private Button claimRewardsButton;

    private static final int MILESTONE_STEP = 10;
    private static final int[] MILESTONES = buildMilestones();
    private static final double MILESTONE_COLUMN_WIDTH = 212;
    private static final double REWARD_SLOT_HEIGHT = 124;
    private static final String DISCORD_PATH =
            "M20.317 4.37a19.791 19.791 0 0 0-4.885-1.515.074.074 0 0 0-.079.037c-.21.375-.444.864-.608 1.25a18.27 18.27 0 0 0-5.487 0 12.64 12.64 0 0 0-.617-1.25.077.077 0 0 0-.079-.037A19.736 19.736 0 0 0 3.677 4.37a.07.07 0 0 0-.032.027C.533 9.046-.32 13.58.099 18.057a.082.082 0 0 0 .031.057 19.9 19.9 0 0 0 5.993 3.03.078.078 0 0 0 .084-.028 14.09 14.09 0 0 0 1.226-1.994.076.076 0 0 0-.041-.106 13.107 13.107 0 0 1-1.872-.892.077.077 0 0 1-.008-.128 10.2 10.2 0 0 0 .372-.292.074.074 0 0 1 .077-.01c3.928 1.793 8.18 1.793 12.062 0a.074.074 0 0 1 .078.01c.12.098.246.198.373.292a.077.077 0 0 1-.006.127 12.299 12.299 0 0 1-1.873.892.077.077 0 0 0-.041.107c.36.698.772 1.362 1.225 1.993a.076.076 0 0 0 .084.028 19.839 19.839 0 0 0 6.002-3.03.077.077 0 0 0 .032-.054c.5-5.177-.838-9.674-3.549-13.66a.061.061 0 0 0-.031-.03zM8.02 15.33c-1.183 0-2.157-1.085-2.157-2.419 0-1.333.956-2.419 2.157-2.419 1.21 0 2.176 1.096 2.157 2.42 0 1.333-.956 2.418-2.157 2.418zm7.975 0c-1.183 0-2.157-1.085-2.157-2.419 0-1.333.955-2.419 2.157-2.419 1.21 0 2.176 1.096 2.157 2.42 0 1.333-.946 2.418-2.157 2.418z";

    private Runnable onClose = () -> { };
    private boolean closed;
    private AnimationTimer rewardScrollAnimation;
    private double rewardScrollTargetPixels = -1;
    private int renderedLevel = 1;
    private boolean rewardScrollPending;

    @FXML
    void initialize() {
        Icons.on(editProfileButton, Feather.EDIT_2, 13);
        Icons.on(claimRewardsButton, Feather.GIFT, 13);
        setUpRewardScroll();
        if (bannerArt != null) {
            Rectangle clip = new Rectangle();
            clip.setArcWidth(32);
            clip.setArcHeight(32);
            clip.widthProperty().bind(bannerArt.widthProperty());
            clip.heightProperty().bind(bannerArt.heightProperty());
            bannerArt.setClip(clip);
        }
        setUpSocials();
        applySession();
        applyBanner();
        loadStreak();
    }

    /** Opens the card with the shared subtle modal slide-in. */
    public void playIntro() {
        if (profileCard == null) {
            return;
        }
        Anim.modalIn(profileCard);
    }

    void setOnClose(Runnable value) {
        onClose = value == null ? () -> { } : value;
    }

    void dispose() {
        closed = true;
        stopRewardScrollAnimation();
    }

    @FXML
    void close() {
        onClose.run();
    }

    /* ===================================================== identity / stats */

    private void applySession() {
        User user = Session.user();
        int level = user == null ? 1 : Levels.levelFor(user.totalExp());
        if (user == null) {
            profileName.setText("Guest");
            expValue.setText("0 XP");
            profileAvatar.getChildren().clear();
            Label letter = new Label("G");
            letter.getStyleClass().add("profile-page-avatar-letter");
            profileAvatar.getChildren().setAll(letter);
        } else {
            profileName.setText(user.username());
            expValue.setText(String.format(Locale.US, "%,d XP", Math.max(0, user.totalExp())));
            AvatarPicker.fillAccountAvatar(profileAvatar, user.id(), user.username(),
                    "profile-page-avatar-letter", 56, level);
        }
        levelBadge.setText("LVL " + level);
        // Slots for the rank/friends systems.
        rankValue.setText("Unranked");
        friendsValue.setText("0");
        locationValue.setText("Not set");
        renderRewards(level);
    }

    private void applyBanner() {
        User user = Session.user();
        ProfileBanners.apply(bannerArt, ProfileBanners.current(user == null ? 0 : user.id()));
    }

    private void loadStreak() {
        User user = Session.user();
        if (user == null) {
            streakValue.setText("0 days");
            return;
        }
        Task<StreakDao.StreakData> task = new Task<>() {
            @Override
            protected StreakDao.StreakData call() throws Exception {
                return StreakDao.load(user.id());
            }
        };
        task.setOnSucceeded(event -> {
            if (closed) {
                return;
            }
            StreakDao.StreakData data = task.getValue();
            int current = data == null ? 0 : data.currentStreak();
            streakValue.setText(current + (current == 1 ? " day" : " days"));
        });
        task.setOnFailed(event -> {
            if (!closed) {
                streakValue.setText("0 days");
            }
        });
        Thread worker = new Thread(task, "guessit-profile-streak");
        worker.setDaemon(true);
        worker.start();
    }

    private void setUpSocials() {
        SVGPath discord = new SVGPath();
        discord.setContent(DISCORD_PATH);
        discord.getStyleClass().add("profile-social-icon");
        discord.setScaleX(0.62);
        discord.setScaleY(0.62);
        discordButton.setGraphic(discord);
        discordButton.setTooltip(new Tooltip("Discord - coming soon"));

        FontIcon twitch = Icons.of(Feather.TWITCH, 13);
        twitch.getStyleClass().add("profile-social-glyph");
        twitchButton.setGraphic(twitch);
        twitchButton.setTooltip(new Tooltip("Twitch - coming soon"));

        FontIcon youtube = Icons.of(Feather.YOUTUBE, 13);
        youtube.getStyleClass().add("profile-social-glyph");
        youtubeButton.setGraphic(youtube);
        youtubeButton.setTooltip(new Tooltip("YouTube - coming soon"));
    }

    @FXML
    void openDiscord() {
        Toast.info(discordButton, "Discord profile coming soon.");
    }

    @FXML
    void openTwitch() {
        Toast.info(twitchButton, "Twitch profile coming soon.");
    }

    @FXML
    void openYoutube() {
        Toast.info(youtubeButton, "YouTube profile coming soon.");
    }

    /* ============================================================ rewards */

    private void renderRewards(int level) {
        if (milestoneRow == null) {
            return;
        }
        renderedLevel = level;
        milestoneRow.getChildren().clear();

        for (int i = 0; i < MILESTONES.length; i++) {
            int milestone = MILESTONES[i];
            boolean reached = level >= milestone;
            boolean nextReached = i < MILESTONES.length - 1 && level >= MILESTONES[i + 1];

            Label label = new Label("Lvl " + milestone);
            label.getStyleClass().add("profile-milestone-label");
            label.setMaxWidth(Double.MAX_VALUE);
            label.setAlignment(Pos.CENTER);

            Region leftLine = milestoneLine(reached, i > 0);
            Region rightLine = milestoneLine(nextReached, i < MILESTONES.length - 1);
            StackPane.setAlignment(leftLine, Pos.CENTER_LEFT);
            StackPane.setAlignment(rightLine, Pos.CENTER_RIGHT);

            Region dot = new Region();
            dot.getStyleClass().add("profile-milestone-dot");
            if (reached) {
                dot.getStyleClass().add("profile-milestone-dot-reached");
            }

            StackPane marker = new StackPane(leftLine, rightLine, dot);
            marker.setMinWidth(MILESTONE_COLUMN_WIDTH);
            marker.setPrefWidth(MILESTONE_COLUMN_WIDTH);
            marker.setMaxWidth(MILESTONE_COLUMN_WIDTH);
            marker.setMinHeight(12);
            marker.setPrefHeight(12);
            marker.setMaxHeight(12);

            StackPane slot = new StackPane();
            slot.setMinSize(MILESTONE_COLUMN_WIDTH, REWARD_SLOT_HEIGHT);
            slot.setPrefSize(MILESTONE_COLUMN_WIDTH, REWARD_SLOT_HEIGHT);
            slot.setMaxSize(MILESTONE_COLUMN_WIDTH, REWARD_SLOT_HEIGHT);
            AvatarBorders.Border border = rewardAt(milestone);
            if (border != null) {
                slot.getChildren().add(rewardCard(border, reached));
            }

            VBox column = new VBox(4, label, marker, slot);
            column.setAlignment(Pos.TOP_CENTER);
            column.setMinWidth(MILESTONE_COLUMN_WIDTH);
            column.setPrefWidth(MILESTONE_COLUMN_WIDTH);
            column.setMaxWidth(MILESTONE_COLUMN_WIDTH);
            column.getStyleClass().add("profile-milestone-column");
            milestoneRow.getChildren().add(column);
        }

        refreshClaimButton(level);
        rewardScrollPending = true;
        Platform.runLater(this::centerRewardsOnCurrentLevel);
    }

    /** Enables the claim button only while unlocked rewards remain unclaimed. */
    private void refreshClaimButton(int level) {
        if (claimRewardsButton == null) {
            return;
        }
        User user = Session.user();
        int userId = user == null ? 0 : user.id();
        List<AvatarBorders.Border> unlocked = AvatarBorders.LEVEL_REWARDS.stream()
                .filter(border -> level >= border.unlockLevel())
                .toList();
        boolean hasUnclaimed = unlocked.stream()
                .anyMatch(border -> userId > 0 && !AvatarBorders.isClaimed(userId, border));
        boolean allClaimed = !unlocked.isEmpty() && !hasUnclaimed;
        claimRewardsButton.setDisable(allClaimed);
        claimRewardsButton.setText(allClaimed ? "All rewards claimed" : "Claim my rewards");
    }

    private Region milestoneLine(boolean reached, boolean visible) {
        Region line = new Region();
        line.getStyleClass().add("profile-milestone-line");
        if (reached) {
            line.getStyleClass().add("profile-milestone-line-reached");
        }
        if (!visible) {
            line.setOpacity(0);
        }
        double half = MILESTONE_COLUMN_WIDTH / 2;
        line.setMinWidth(half);
        line.setPrefWidth(half);
        line.setMaxWidth(half);
        return line;
    }

    private AvatarBorders.Border rewardAt(int milestone) {
        for (AvatarBorders.Border border : AvatarBorders.LEVEL_REWARDS) {
            if (border.unlockLevel() == milestone) {
                return border;
            }
        }
        return null;
    }

    private static int[] buildMilestones() {
        int count = Levels.MAX_LEVEL / MILESTONE_STEP;
        int[] milestones = new int[count];
        for (int i = 0; i < count; i++) {
            milestones[i] = (i + 1) * MILESTONE_STEP;
        }
        return milestones;
    }

    private VBox rewardCard(AvatarBorders.Border border, boolean reached) {
        User user = Session.user();
        boolean claimed = reached && user != null
                && AvatarBorders.isClaimed(user.id(), border);
        Image preview = AvatarBorders.image(border, 58);
        StackPane previewBox = new StackPane();
        previewBox.getStyleClass().add("profile-reward-preview");
        if (preview != null) {
            ImageView view = new ImageView(preview);
            view.setFitWidth(58);
            view.setFitHeight(58);
            view.setPreserveRatio(true);
            view.setSmooth(true);
            previewBox.getChildren().add(view);
        }
        Label title = new Label(border.name());
        title.getStyleClass().add("profile-reward-title");
        Label detail = new Label(reached
                ? (claimed ? "Avatar border - Claimed" : "Avatar border - Unlocked")
                : "Avatar border - Level " + border.unlockLevel());
        detail.getStyleClass().add("profile-reward-exp");

        VBox card = new VBox(6, previewBox, title, detail);
        card.setAlignment(Pos.CENTER_LEFT);
        card.setMinHeight(REWARD_SLOT_HEIGHT);
        card.setPrefHeight(REWARD_SLOT_HEIGHT);
        card.getStyleClass().add("profile-reward-card");
        if (reached) {
            card.getStyleClass().add("profile-reward-card-unlocked");
        }
        card.setOnMouseClicked(event -> {
            if (!reached) {
                Toast.info(card, border.name() + " border unlocks at Level "
                        + border.unlockLevel() + ".");
                return;
            }
            User current = Session.user();
            if (current == null) {
                Toast.info(card, "Sign in to claim your rewards.");
                return;
            }
            if (AvatarBorders.isClaimed(current.id(), border)) {
                Toast.info(card, "Already claimed - equip it in Edit Profile.");
                return;
            }
            AvatarBorders.markClaimed(current.id(), border);
            renderRewards(renderedLevel);
            RewardClaimAnimation.play(profileRoot,
                    AvatarBorders.image(border, 200),
                    border.name(),
                    "Avatar border unlocked at Level " + border.unlockLevel()
                            + " - equip it in Edit Profile.");
        });
        return card;
    }

    private void setUpRewardScroll() {
        if (rewardsScroll == null) {
            return;
        }
        rewardsScroll.addEventFilter(ScrollEvent.SCROLL, event -> {
            double dx = event.getDeltaX();
            double dy = event.getDeltaY();
            double delta = Math.abs(dx) > Math.abs(dy) ? dx : dy;
            if (delta == 0) {
                return;
            }
            event.consume();
            double factor = event.isInertia() ? 1.0 : 1.35;
            scrollRewardsBy(-delta * factor);
        });
        rewardsScroll.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            stopRewardScrollAnimation();
            rewardScrollTargetPixels = -1;
        });
        rewardsScroll.viewportBoundsProperty().addListener((obs, oldBounds, bounds) -> {
            if (rewardScrollPending && bounds.getWidth() > 0) {
                Platform.runLater(this::centerRewardsOnCurrentLevel);
            }
        });
    }

    private void centerRewardsOnCurrentLevel() {
        if (!rewardScrollPending || rewardsScroll == null || milestoneRow == null) {
            return;
        }
        double viewportWidth = rewardsScroll.getViewportBounds().getWidth();
        if (viewportWidth <= 0) {
            return;
        }
        rewardScrollPending = false;
        stopRewardScrollAnimation();
        double contentWidth = milestoneRow.getBoundsInLocal().getWidth();
        double maxScroll = Math.max(0, contentWidth - viewportWidth);
        if (maxScroll <= 0) {
            rewardsScroll.setHvalue(0);
            rewardScrollTargetPixels = -1;
            return;
        }
        int index = Math.max(0, Math.min(MILESTONES.length - 1,
                (renderedLevel / MILESTONE_STEP) - 1));
        double centerX = index * MILESTONE_COLUMN_WIDTH + MILESTONE_COLUMN_WIDTH / 2;
        double pixels = clamp(centerX - viewportWidth / 2, 0, maxScroll);
        rewardsScroll.setHvalue(pixels / maxScroll);
        rewardScrollTargetPixels = -1;
    }

    private void scrollRewardsBy(double deltaPixels) {
        if (rewardsScroll == null || milestoneRow == null) {
            return;
        }
        double contentWidth = milestoneRow.getBoundsInLocal().getWidth();
        double viewportWidth = rewardsScroll.getViewportBounds().getWidth();
        double maxScroll = Math.max(0, contentWidth - viewportWidth);
        if (maxScroll <= 0) {
            return;
        }
        if (rewardScrollTargetPixels < 0) {
            rewardScrollTargetPixels = rewardsScroll.getHvalue() * maxScroll;
        }
        rewardScrollTargetPixels = clamp(rewardScrollTargetPixels + deltaPixels, 0, maxScroll);
        startRewardScrollAnimation();
    }

    /**
     * Frame-rate independent smoothing so both touchpads (many tiny events)
     * and mouse wheels (single large steps) glide instead of stepping.
     */
    private void startRewardScrollAnimation() {
        if (rewardScrollAnimation != null) {
            return;
        }
        rewardScrollAnimation = new AnimationTimer() {
            private long lastNanos;

            @Override
            public void handle(long now) {
                if (rewardsScroll == null || milestoneRow == null) {
                    stopRewardScrollAnimation();
                    return;
                }
                double contentWidth = milestoneRow.getBoundsInLocal().getWidth();
                double viewportWidth = rewardsScroll.getViewportBounds().getWidth();
                double maxScroll = Math.max(0, contentWidth - viewportWidth);
                if (maxScroll <= 0) {
                    stopRewardScrollAnimation();
                    rewardScrollTargetPixels = -1;
                    return;
                }
                if (rewardScrollTargetPixels < 0) {
                    rewardScrollTargetPixels = rewardsScroll.getHvalue() * maxScroll;
                }
                if (lastNanos == 0) {
                    lastNanos = now;
                    return;
                }
                double dt = Math.min(0.05, Math.max(0.001,
                        (now - lastNanos) / 1_000_000_000.0));
                lastNanos = now;
                double currentPixels = rewardsScroll.getHvalue() * maxScroll;
                double diff = rewardScrollTargetPixels - currentPixels;
                if (Math.abs(diff) < 0.35) {
                    rewardsScroll.setHvalue(clamp(rewardScrollTargetPixels / maxScroll, 0, 1));
                    stopRewardScrollAnimation();
                    rewardScrollTargetPixels = -1;
                    return;
                }
                double factor = 1.0 - Math.exp(-dt * 24.0);
                double nextPixels = currentPixels + diff * factor;
                rewardsScroll.setHvalue(clamp(nextPixels / maxScroll, 0, 1));
            }
        };
        rewardScrollAnimation.start();
    }

    private void stopRewardScrollAnimation() {
        if (rewardScrollAnimation != null) {
            rewardScrollAnimation.stop();
            rewardScrollAnimation = null;
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    @FXML
    void claimRewards() {
        User user = Session.user();
        if (user == null) {
            Toast.info(claimRewardsButton, "Sign in to claim your rewards.");
            return;
        }
        int level = Levels.levelFor(user.totalExp());
        List<AvatarBorders.Border> unlocked = AvatarBorders.LEVEL_REWARDS.stream()
                .filter(border -> level >= border.unlockLevel())
                .toList();
        if (unlocked.isEmpty()) {
            Toast.info(claimRewardsButton,
                    "No rewards to claim yet. Reach Level 50 for your first avatar border.");
            return;
        }
        List<AvatarBorders.Border> toClaim = unlocked.stream()
                .filter(border -> !AvatarBorders.isClaimed(user.id(), border))
                .toList();
        if (toClaim.isEmpty()) {
            Toast.info(claimRewardsButton, "All unlocked rewards have already been claimed.");
            refreshClaimButton(level);
            return;
        }
        for (AvatarBorders.Border border : toClaim) {
            AvatarBorders.markClaimed(user.id(), border);
        }
        List<String> unlockedNames = toClaim.stream()
                .map(AvatarBorders.Border::name)
                .toList();
        List<Image> rewardImages = toClaim.stream()
                .map(border -> AvatarBorders.image(border, 200))
                .filter(Objects::nonNull)
                .toList();
        String names = formatRewardNames(unlockedNames);
        String title;
        String message;
        if (toClaim.size() == 1) {
            title = names;
            message = "Avatar border unlocked at Level "
                    + toClaim.get(0).unlockLevel() + " - equip it in Edit Profile.";
        } else {
            title = toClaim.size() + " Rewards Claimed!";
            message = names + " avatar borders are now yours. Equip them in Edit Profile.";
        }
        renderRewards(level);
        RewardClaimAnimation.play(profileRoot, rewardImages, title, message);
    }

    private static String formatRewardNames(List<String> names) {
        if (names.size() == 1) {
            return names.get(0);
        }
        if (names.size() == 2) {
            return names.get(0) + " and " + names.get(1);
        }
        return String.join(", ", names.subList(0, names.size() - 1))
                + " and " + names.get(names.size() - 1);
    }

    /* ========================================================= profile edit */

    @FXML
    void editProfile() {
        if (Session.user() == null) {
            Toast.info(editProfileButton, "Sign in to edit your profile.");
            return;
        }
        // Modal: returns after the edit dialog closes, then repaint from session.
        ProfileDialog.show(Navigator.stage());
        applySession();
        applyBanner();
    }
}
