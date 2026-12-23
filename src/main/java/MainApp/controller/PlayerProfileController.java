package MainApp.controller;

import MainApp.dao.StreakDao;
import MainApp.model.User;
import MainApp.util.Icons;
import MainApp.util.Levels;
import MainApp.util.Navigator;
import MainApp.util.ProfileBanners;
import MainApp.util.Session;
import MainApp.util.Toast;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ParallelTransition;
import javafx.animation.TranslateTransition;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.Locale;

/**
 * Profile viewer shown as a modal over the current page. Banners, avatar
 * borders, rank, friends and social accounts are slots for later systems.
 */
public class PlayerProfileController {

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
    @FXML private HBox milestoneRow;
    @FXML private TilePane rewardRow;
    @FXML private Button claimRewardsButton;
    @FXML private Label rewardsNote;

    /** Reward track levels; the real reward data will replace the placeholders. */
    private static final int[] MILESTONES = {5, 10, 15, 20, 25, 30, 35, 40};
    private static final String[][] REWARDS = {
            {"10% discount", "150 XP"},
            {"Exclusive badge", "300 XP"},
            {"Rare chest", "500 XP"},
            {"25% discount", "750 XP"},
            {"2x XP boost", "1,000 XP"},
            {"Epic chest", "1,200 XP"},
            {"Random game", "1,500 XP"},
            {"Legendary chest", "2,000 XP"}
    };
    private static final Feather[] REWARD_ICONS = {
            Feather.GIFT, Feather.AWARD, Feather.STAR, Feather.ZAP,
            Feather.PACKAGE, Feather.TARGET, Feather.SHIELD, Feather.HEXAGON
    };
    private static final String DISCORD_PATH =
            "M20.317 4.37a19.791 19.791 0 0 0-4.885-1.515.074.074 0 0 0-.079.037c-.21.375-.444.864-.608 1.25a18.27 18.27 0 0 0-5.487 0 12.64 12.64 0 0 0-.617-1.25.077.077 0 0 0-.079-.037A19.736 19.736 0 0 0 3.677 4.37a.07.07 0 0 0-.032.027C.533 9.046-.32 13.58.099 18.057a.082.082 0 0 0 .031.057 19.9 19.9 0 0 0 5.993 3.03.078.078 0 0 0 .084-.028 14.09 14.09 0 0 0 1.226-1.994.076.076 0 0 0-.041-.106 13.107 13.107 0 0 1-1.872-.892.077.077 0 0 1-.008-.128 10.2 10.2 0 0 0 .372-.292.074.074 0 0 1 .077-.01c3.928 1.793 8.18 1.793 12.062 0a.074.074 0 0 1 .078.01c.12.098.246.198.373.292a.077.077 0 0 1-.006.127 12.299 12.299 0 0 1-1.873.892.077.077 0 0 0-.041.107c.36.698.772 1.362 1.225 1.993a.076.076 0 0 0 .084.028 19.839 19.839 0 0 0 6.002-3.03.077.077 0 0 0 .032-.054c.5-5.177-.838-9.674-3.549-13.66a.061.061 0 0 0-.031-.03zM8.02 15.33c-1.183 0-2.157-1.085-2.157-2.419 0-1.333.956-2.419 2.157-2.419 1.21 0 2.176 1.096 2.157 2.42 0 1.333-.956 2.418-2.157 2.418zm7.975 0c-1.183 0-2.157-1.085-2.157-2.419 0-1.333.955-2.419 2.157-2.419 1.21 0 2.176 1.096 2.157 2.42 0 1.333-.946 2.418-2.157 2.418z";

    private Runnable onClose = () -> { };
    private boolean closed;

    @FXML
    void initialize() {
        Icons.on(editProfileButton, Feather.EDIT_2, 13);
        Icons.on(claimRewardsButton, Feather.GIFT, 13);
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

    /** Drops the card in from below when the overlay opens. */
    public void playIntro() {
        if (profileCard == null) {
            return;
        }
        profileCard.setTranslateY(48);
        profileCard.setOpacity(0);
        TranslateTransition slide = new TranslateTransition(Duration.millis(300), profileCard);
        slide.setFromY(48);
        slide.setToY(0);
        slide.setInterpolator(Interpolator.EASE_OUT);
        FadeTransition fade = new FadeTransition(Duration.millis(240), profileCard);
        fade.setFromValue(0);
        fade.setToValue(1);
        new ParallelTransition(slide, fade).play();
    }

    void setOnClose(Runnable value) {
        onClose = value == null ? () -> { } : value;
    }

    void dispose() {
        closed = true;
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
                    "profile-page-avatar-letter", 56);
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
        if (milestoneRow == null || rewardRow == null) {
            return;
        }
        milestoneRow.getChildren().clear();
        rewardRow.getChildren().clear();

        for (int i = 0; i < MILESTONES.length; i++) {
            boolean reached = level >= MILESTONES[i];

            VBox cell = new VBox(5);
            cell.setAlignment(Pos.CENTER);
            Label label = new Label("Lvl " + MILESTONES[i]);
            label.getStyleClass().add("profile-milestone-label");
            Region dot = new Region();
            dot.getStyleClass().add("profile-milestone-dot");
            if (reached) {
                dot.getStyleClass().add("profile-milestone-dot-reached");
            }
            cell.getChildren().addAll(label, dot);
            milestoneRow.getChildren().add(cell);

            if (i < MILESTONES.length - 1) {
                Region line = new Region();
                line.getStyleClass().add("profile-milestone-line");
                if (level >= MILESTONES[i + 1]) {
                    line.getStyleClass().add("profile-milestone-line-reached");
                }
                line.setTranslateY(9);
                HBox.setHgrow(line, Priority.ALWAYS);
                milestoneRow.getChildren().add(line);
            }

            rewardRow.getChildren().add(rewardCard(i, reached));
        }

        if (rewardsNote != null) {
            if (level >= MILESTONES[MILESTONES.length - 1]) {
                rewardsNote.setText("All milestones reached.");
            } else {
                rewardsNote.setText("Next reward at Level " + nextMilestone(level) + ".");
            }
        }
    }

    private int nextMilestone(int level) {
        for (int milestone : MILESTONES) {
            if (milestone > level) {
                return milestone;
            }
        }
        return MILESTONES[MILESTONES.length - 1];
    }

    private VBox rewardCard(int index, boolean reached) {
        StackPane iconBox = new StackPane(Icons.of(REWARD_ICONS[index], 18));
        iconBox.getStyleClass().add("profile-reward-icon");
        Label title = new Label(REWARDS[index][0]);
        title.getStyleClass().add("profile-reward-title");
        Label exp = new Label(REWARDS[index][1]);
        exp.getStyleClass().add("profile-reward-exp");

        VBox card = new VBox(6, iconBox, title, exp);
        card.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().add("profile-reward-card");
        if (reached) {
            card.getStyleClass().add("profile-reward-card-unlocked");
        }
        card.setOnMouseClicked(event -> Toast.info(card, "Rewards are coming soon."));
        return card;
    }

    @FXML
    void claimRewards() {
        Toast.info(claimRewardsButton, "Rewards are coming soon.");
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
