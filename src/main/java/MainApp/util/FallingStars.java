package MainApp.util;

import javafx.animation.AnimationTimer;
import javafx.geometry.Point2D;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Decorative Hollywood Walk of Fame stars drifting down the sign-in backdrop.
 * The star artwork lives in {@code src/main/resources/assets/stars/hollywood-star.png}
 * and is drawn at several different sizes on a mouse-transparent canvas layered
 * above the trailer backdrop. Moving the mouse near a star pushes it away.
 * The animation stops itself when the page leaves the scene.
 */
public final class FallingStars {

    private static final String STAR_RESOURCE = "/assets/stars/hollywood-star.png";
    /** Distance in pixels within which the cursor pushes stars away. */
    private static final double CURSOR_RADIUS = 120.0;
    private static final double PUSH_STRENGTH = 2600.0;

    private FallingStars() {
    }

    /**
     * Adds the falling-star canvas to {@code host} at {@code layerIndex}
     * (for example above the scrim, below the ticket card).
     */
    public static void install(StackPane host, int layerIndex) {
        if (host == null) {
            return;
        }
        Image starImage = new Image(
                FallingStars.class.getResource(STAR_RESOURCE).toExternalForm());
        Canvas canvas = new Canvas();
        canvas.getStyleClass().add("falling-stars");
        canvas.setMouseTransparent(true);
        canvas.setManaged(false);
        canvas.widthProperty().bind(host.widthProperty());
        canvas.heightProperty().bind(host.heightProperty());

        Random random = new Random();
        List<Star> stars = new ArrayList<>();
        for (int i = 0; i < 85; i++) {
            stars.add(Star.spawn(random, 1320, 860, true));
        }

        // Pointer position in canvas coordinates: [x, y, active(0/1)].
        double[] pointer = {0, 0, 0};
        host.addEventHandler(MouseEvent.MOUSE_MOVED, event -> {
            Point2D p = canvas.sceneToLocal(event.getSceneX(), event.getSceneY());
            pointer[0] = p.getX();
            pointer[1] = p.getY();
            pointer[2] = 1;
        });
        host.addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> {
            Point2D p = canvas.sceneToLocal(event.getSceneX(), event.getSceneY());
            pointer[0] = p.getX();
            pointer[1] = p.getY();
            pointer[2] = 1;
        });
        host.addEventHandler(MouseEvent.MOUSE_EXITED, event -> pointer[2] = 0);

        GraphicsContext gc = canvas.getGraphicsContext2D();
        AnimationTimer timer = new AnimationTimer() {
            private long last;

            @Override
            public void handle(long now) {
                if (canvas.getScene() == null) {
                    stop();
                    last = 0;
                    return;
                }
                double width = canvas.getWidth();
                double height = canvas.getHeight();
                if (width <= 0 || height <= 0) {
                    return;
                }
                double dt = last == 0 ? 0.016 : Math.min(0.05, (now - last) / 1_000_000_000.0);
                last = now;
                double time = now / 1_000_000_000.0;

                gc.clearRect(0, 0, width, height);
                for (Star star : stars) {
                    star.update(dt, time, width, height, random, pointer);
                    draw(gc, star, starImage, time);
                }
            }
        };
        // Pause while the auth page is off screen and resume when it returns
        // (signing out later re-shows the cached sign-in page).
        canvas.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                timer.start();
            } else {
                timer.stop();
            }
        });
        if (canvas.getScene() != null) {
            timer.start();
        }

        int index = Math.max(0, Math.min(layerIndex, host.getChildren().size()));
        host.getChildren().add(index, canvas);
    }

    /** The falling-star canvas installed on {@code host}, or null. */
    public static javafx.scene.Node find(StackPane host) {
        if (host == null) {
            return null;
        }
        for (javafx.scene.Node child : host.getChildren()) {
            if (child.getStyleClass().contains("falling-stars")) {
                return child;
            }
        }
        return null;
    }

    private static void draw(GraphicsContext gc, Star star, Image image, double time) {
        double size = star.size;
        double half = size / 2.0;
        double twinkle = 0.80 + 0.20 * Math.sin(time * star.twinkleSpeed + star.phase);
        double alpha = Math.min(1.0, star.alpha * twinkle);

        gc.save();
        gc.translate(star.x, star.y);
        gc.rotate(star.rotation);

        // The Hollywood Walk of Fame star artwork.
        gc.setGlobalAlpha(alpha);
        gc.drawImage(image, -half, -half, size, size);
        gc.restore();
    }

    private static final class Star {
        double x;
        double y;
        double size;
        double speed;      // target fall speed (downward)
        double drift;      // base horizontal drift
        double vx;
        double vy;
        double sway;
        double swayPhase;
        double rotation;
        double rotationSpeed;
        double alpha;
        double twinkleSpeed;
        double phase;

        static Star spawn(Random random, double width, double height, boolean anywhere) {
            Star star = new Star();
            star.x = random.nextDouble() * width;
            star.y = anywhere ? random.nextDouble() * height : -random.nextDouble() * 180 - 60;
            // Three loose size bands so the shower has small, medium and large stars.
            double roll = random.nextDouble();
            if (roll < 0.60) {
                star.size = 14 + random.nextDouble() * 12;       // 14 - 26 px
            } else if (roll < 0.90) {
                star.size = 28 + random.nextDouble() * 14;       // 28 - 42 px
            } else {
                star.size = 46 + random.nextDouble() * 18;       // 46 - 64 px
            }
            star.speed = 26 + random.nextDouble() * 62 + (star.size * 0.25);
            star.drift = (random.nextDouble() - 0.5) * 16;
            star.vx = star.drift;
            star.vy = star.speed;
            star.sway = 5 + random.nextDouble() * 14;
            star.swayPhase = random.nextDouble() * Math.PI * 2;
            star.rotation = (random.nextDouble() - 0.5) * 80;
            star.rotationSpeed = (random.nextDouble() - 0.5) * 34;
            star.alpha = 0.72 + random.nextDouble() * 0.28;
            star.twinkleSpeed = 1.0 + random.nextDouble() * 2.0;
            star.phase = random.nextDouble() * Math.PI * 2;
            return star;
        }

        void update(double dt, double time, double width, double height,
                    Random random, double[] pointer) {
            // Ease back toward the natural falling motion after any push.
            double swayVx = Math.sin(time * 0.9 + swayPhase) * sway;
            double relax = Math.min(1.0, dt * 2.4);
            vx += ((drift + swayVx) - vx) * relax;
            vy += (speed - vy) * relax;

            // Cursor repulsion: push nearby stars away from the pointer.
            if (pointer[2] > 0.5) {
                double dx = x - pointer[0];
                double dy = y - pointer[1];
                double distSq = dx * dx + dy * dy;
                double radius = CURSOR_RADIUS + size * 0.45;
                if (distSq < radius * radius) {
                    double dist = Math.max(1.0, Math.sqrt(distSq));
                    double falloff = 1.0 - dist / radius;
                    double push = PUSH_STRENGTH * falloff * falloff * dt;
                    vx += (dx / dist) * push;
                    vy += (dy / dist) * push;
                    rotation += (dx >= 0 ? 1 : -1) * falloff * 120 * dt;
                }
            }

            x += vx * dt;
            y += vy * dt;
            rotation += rotationSpeed * dt;

            if (y - size * 0.5 > height) {
                Star fresh = spawn(random, width, height, false);
                x = fresh.x;
                y = fresh.y;
                size = fresh.size;
                speed = fresh.speed;
                drift = fresh.drift;
                vx = fresh.vx;
                vy = fresh.vy;
                sway = fresh.sway;
                swayPhase = fresh.swayPhase;
                rotation = fresh.rotation;
                rotationSpeed = fresh.rotationSpeed;
                alpha = fresh.alpha;
                twinkleSpeed = fresh.twinkleSpeed;
                phase = fresh.phase;
            } else if (x < -size * 2) {
                x = width + size * 2;
            } else if (x > width + size * 2) {
                x = -size * 2;
            }
        }
    }
}
