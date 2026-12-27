package MainApp.controller;

import MainApp.admin.util.ThemeManager;
import MainApp.util.AvatarImages;
import MainApp.util.Icons;
import MainApp.util.ModalPositioning;
import MainApp.util.Theme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.kordamp.ikonli.feather.Feather;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

/**
 * Modal adjuster shown after picking a profile picture: drag to move and
 * scroll/slide to zoom until the crop fits the round avatar.
 */
public final class AvatarCropDialog {

    private static final double VIEW = 280;
    private static final double MIN_ZOOM = 1;
    private static final double MAX_ZOOM = 4;

    private AvatarCropDialog() {
    }

    /** Returns the cropped square picture, or null when the user cancels. */
    public static BufferedImage show(Window owner, File file) throws IOException {
        BufferedImage source = ImageIO.read(file);
        if (source == null) {
            throw new IOException("That file is not a picture.");
        }
        final int sourceW = source.getWidth();
        final int sourceH = source.getHeight();
        final double baseScale = VIEW / Math.min(sourceW, sourceH);

        Image preview = toFxImage(previewOf(source));
        ImageView view = new ImageView(preview);
        view.setPreserveRatio(false);
        view.setSmooth(true);

        Pane viewport = new Pane(view);
        viewport.getStyleClass().add("avatar-crop-viewport");
        viewport.setMinSize(VIEW, VIEW);
        viewport.setPrefSize(VIEW, VIEW);
        viewport.setMaxSize(VIEW, VIEW);
        viewport.setCursor(Cursor.OPEN_HAND);
        Circle clip = new Circle(VIEW / 2);
        clip.setCenterX(VIEW / 2);
        clip.setCenterY(VIEW / 2);
        viewport.setClip(clip);

        Circle ring = new Circle(VIEW / 2 - 1.5);
        ring.getStyleClass().add("avatar-crop-ring");
        ring.setMouseTransparent(true);

        StackPane frame = new StackPane(viewport, ring);
        frame.setMinSize(VIEW, VIEW);
        frame.setPrefSize(VIEW, VIEW);
        frame.setMaxSize(VIEW, VIEW);

        final double[] zoom = {1};
        final double[] pan = {0, 0};

        Runnable layout = () -> {
            double scale = baseScale * zoom[0];
            double w = sourceW * scale;
            double h = sourceH * scale;
            view.setFitWidth(w);
            view.setFitHeight(h);
            double left = (VIEW - w) / 2 + pan[0];
            double top = (VIEW - h) / 2 + pan[1];
            left = Math.max(VIEW - w, Math.min(0, left));
            top = Math.max(VIEW - h, Math.min(0, top));
            pan[0] = left - (VIEW - w) / 2;
            pan[1] = top - (VIEW - h) / 2;
            view.setLayoutX(left);
            view.setLayoutY(top);
        };

        Slider zoomSlider = new Slider(MIN_ZOOM, MAX_ZOOM, 1);
        zoomSlider.getStyleClass().add("avatar-crop-slider");
        zoomSlider.setMinWidth(124);
        zoomSlider.setPrefWidth(124);
        zoomSlider.setMaxWidth(124);
        zoomSlider.setBlockIncrement(0.1);
        zoomSlider.valueProperty().addListener((observable, before, after) -> {
            double oldZoom = zoom[0];
            double newZoom = after.doubleValue();
            if (Math.abs(newZoom - oldZoom) < 0.0001) {
                return;
            }
            double oldScale = baseScale * oldZoom;
            double newScale = baseScale * newZoom;
            double oldLeft = (VIEW - sourceW * oldScale) / 2 + pan[0];
            double oldTop = (VIEW - sourceH * oldScale) / 2 + pan[1];
            double centerU = (VIEW / 2 - oldLeft) / (sourceW * oldScale);
            double centerV = (VIEW / 2 - oldTop) / (sourceH * oldScale);
            double newLeft = VIEW / 2 - centerU * sourceW * newScale;
            double newTop = VIEW / 2 - centerV * sourceH * newScale;
            pan[0] = newLeft - (VIEW - sourceW * newScale) / 2;
            pan[1] = newTop - (VIEW - sourceH * newScale) / 2;
            zoom[0] = newZoom;
            layout.run();
        });

        final double[] press = {0, 0, 0, 0};
        viewport.setOnMousePressed(event -> {
            press[0] = event.getSceneX();
            press[1] = event.getSceneY();
            press[2] = pan[0];
            press[3] = pan[1];
            viewport.setCursor(Cursor.CLOSED_HAND);
        });
        viewport.setOnMouseDragged(event -> {
            pan[0] = press[2] + (event.getSceneX() - press[0]);
            pan[1] = press[3] + (event.getSceneY() - press[1]);
            layout.run();
        });
        viewport.setOnMouseReleased(event -> viewport.setCursor(Cursor.OPEN_HAND));
        viewport.setOnScroll(event -> {
            double delta = event.getDeltaY() > 0 ? 0.12 : -0.12;
            zoomSlider.setValue(Math.max(MIN_ZOOM,
                    Math.min(MAX_ZOOM, zoomSlider.getValue() + delta)));
            event.consume();
        });
        layout.run();

        final Stage stage = new Stage(StageStyle.TRANSPARENT);

        Label title = new Label("Adjust your picture");
        title.getStyleClass().add("avatar-crop-title");
        Label hint = new Label("Drag to reposition. Scroll or slide to zoom.");
        hint.getStyleClass().add("avatar-crop-hint");
        hint.setWrapText(true);
        VBox titleBox = new VBox(3, title, hint);
        titleBox.setMaxWidth(VIEW - 42);
        HBox.setHgrow(titleBox, Priority.ALWAYS);

        Button close = new Button();
        close.getStyleClass().add("avatar-crop-close");
        close.setGraphic(Icons.of(Feather.X, 16));
        close.setFocusTraversable(false);
        close.setAccessibleText("Close");
        close.setOnAction(event -> stage.close());

        HBox header = new HBox(8, titleBox, close);
        header.setAlignment(Pos.TOP_LEFT);
        header.setMinWidth(VIEW);
        header.setPrefWidth(VIEW);
        header.setMaxWidth(VIEW);
        header.setCursor(Cursor.MOVE);
        final double[] dragOffset = {0, 0};
        header.setOnMousePressed(event -> {
            dragOffset[0] = stage.getX() - event.getScreenX();
            dragOffset[1] = stage.getY() - event.getScreenY();
        });
        header.setOnMouseDragged(event -> {
            stage.setX(event.getScreenX() + dragOffset[0]);
            stage.setY(event.getScreenY() + dragOffset[1]);
        });

        Label zoomLabel = new Label("Zoom");
        zoomLabel.getStyleClass().add("avatar-crop-zoom-label");
        Label zoomValue = new Label("100%");
        zoomValue.getStyleClass().add("avatar-crop-value");
        zoomValue.setAlignment(Pos.CENTER);
        zoomSlider.valueProperty().addListener((observable, before, after) ->
                zoomValue.setText(Math.round(after.doubleValue() * 100) + "%"));
        Region zoomSpacer = new Region();
        HBox.setHgrow(zoomSpacer, Priority.ALWAYS);
        HBox zoomBox = new HBox(10, zoomLabel, zoomSlider, zoomSpacer, zoomValue);
        zoomBox.getStyleClass().add("avatar-crop-zoom-panel");
        zoomBox.setAlignment(Pos.CENTER_LEFT);
        zoomBox.setMinWidth(VIEW);
        zoomBox.setPrefWidth(VIEW);
        zoomBox.setMaxWidth(VIEW);

        final BufferedImage[] result = {null};
        Button cancel = new Button("Cancel");
        cancel.getStyleClass().add("avatar-crop-cancel");
        cancel.setCancelButton(true);
        Button save = new Button("Use picture");
        save.getStyleClass().add("avatar-crop-save");
        save.setDefaultButton(true);
        HBox actions = new HBox(10, cancel, save);
        actions.setAlignment(Pos.CENTER_RIGHT);
        actions.setMinWidth(VIEW);
        actions.setPrefWidth(VIEW);
        actions.setMaxWidth(VIEW);

        cancel.setOnAction(event -> stage.close());
        save.setOnAction(event -> {
            double scale = baseScale * zoom[0];
            double left = view.getLayoutX();
            double top = view.getLayoutY();
            double cropX = (0 - left) / scale;
            double cropY = (0 - top) / scale;
            double cropSize = VIEW / scale;
            result[0] = AvatarImages.cropSquare(source, cropX, cropY, cropSize);
            stage.close();
        });

        VBox card = new VBox(14, header, frame, zoomBox, actions);
        card.getStyleClass().add("avatar-crop-card");
        card.setAlignment(Pos.CENTER);

        StackPane root = new StackPane(card);
        root.getStyleClass().add("avatar-crop-root");
        root.setPadding(new Insets(22));
        root.setBackground(null);
        Scene scene = new Scene(root, Color.TRANSPARENT);
        String pickerCss = AvatarCropDialog.class
                .getResource("/fxml/MainApp/AvatarPicker.css").toExternalForm();
        if (ThemeManager.isAdminScene(owner == null ? null : owner.getScene())) {
            root.getStyleClass().add("avatar-crop-admin");
            ThemeManager.apply(scene);
            scene.getStylesheets().add(pickerCss);
        } else {
            Theme.apply(scene);
            scene.getStylesheets().add(pickerCss);
        }
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                event.consume();
                stage.close();
            }
        });

        if (owner != null) {
            stage.initOwner(owner);
        }
        stage.initModality(Modality.APPLICATION_MODAL);
        stage.setTitle("Adjust profile picture");
        ModalPositioning.configureModal(stage, scene, owner);
        stage.showAndWait();
        return result[0];
    }

    private static BufferedImage previewOf(BufferedImage source) {
        int maxEdge = 1200;
        int max = Math.max(source.getWidth(), source.getHeight());
        if (max <= maxEdge) {
            return source;
        }
        double scale = (double) maxEdge / max;
        int w = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(source.getHeight() * scale));
        BufferedImage scaled = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = scaled.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(source, 0, 0, w, h, null);
        g.dispose();
        return scaled;
    }

    private static Image toFxImage(BufferedImage image) {
        int w = image.getWidth();
        int h = image.getHeight();
        int[] pixels = image.getRGB(0, 0, w, h, null, 0, w);
        WritableImage fx = new WritableImage(w, h);
        fx.getPixelWriter().setPixels(0, 0, w, h,
                PixelFormat.getIntArgbInstance(), pixels, 0, w);
        return fx;
    }
}
