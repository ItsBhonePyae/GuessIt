package MainApp.admin.util;

import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.paint.Color;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.prefs.Preferences;

/**
 * Owns the admin console colour theme: one of ten base palettes (page,
 * surfaces, borders and text) combined with one of ten accent colours
 * (buttons, highlights, links, status tints).
 *
 * <p>Both choices are persisted and turned into a small generated stylesheet
 * that defines the looked-up colour tokens used by every admin stylesheet.</p>
 */
public final class ThemeManager {

    private static final Preferences PREFS =
            Preferences.userNodeForPackage(ThemeManager.class);
    private static final String KEY_BASE = "adminBase";
    private static final String KEY_ACCENT = "adminAccent";
    private static final String LEGACY_KEY = "adminTheme";
    private static final String THEME_URL =
            ThemeManager.class.getResource("/fxml/MainApp/AdminTheme.css").toExternalForm();

    /** A base colour: background, raised surfaces, lines and text. */
    public record BaseColor(String id, String label, String mood, boolean dark,
                            String bg, String surface, String surfaceAlt, String card,
                            String line, String lineStrong,
                            String ink, String inkSoft, String inkFaint) {
    }

    /** An accent colour used for buttons, highlights and selection. */
    public record AccentColor(String id, String label, String mood, String fill) {
    }

    private static final List<BaseColor> BASES = List.of(
            new BaseColor("charcoal", "Charcoal", "neutral dark", true,
                    "#212121", "#2b2b2b", "#262626", "#2e2e2e",
                    "#3a3a3a", "#4a4a4a", "#f5f5f5", "#cfcfcf", "#9e9e9e"),
            new BaseColor("slate", "Slate", "cool dark", true,
                    "#1c222b", "#252d38", "#202731", "#2a3340",
                    "#363f4d", "#4a5668", "#eef2f7", "#c3cdd9", "#8e9bab"),
            new BaseColor("midnight", "Midnight", "cold night", true,
                    "#131a27", "#1b2434", "#172030", "#202b3e",
                    "#2a374c", "#3c4d68", "#e9eff8", "#b9c6da", "#8292aa"),
            new BaseColor("forest", "Forest", "calm green", true,
                    "#18221c", "#202d26", "#1c2822", "#24332b",
                    "#304238", "#455c4f", "#edf3ef", "#c1d1c8", "#8a9e93"),
            new BaseColor("espresso", "Espresso", "warm brown", true,
                    "#241c17", "#2e251f", "#29201a", "#342a23",
                    "#42362d", "#5a4a3d", "#f6f1eb", "#d6cac0", "#a39386"),
            new BaseColor("plum", "Plum", "moody purple", true,
                    "#211a26", "#2a2231", "#251d2b", "#312839",
                    "#3e3348", "#564862", "#f2ecf6", "#cec2d8", "#988ba5"),
            new BaseColor("graphite", "Graphite", "bright dark", true,
                    "#2a2c2f", "#35383c", "#2f3236", "#393d42",
                    "#474b51", "#5d626a", "#f4f5f6", "#cbcfd4", "#969ca4"),
            new BaseColor("paper", "Paper", "warm light", false,
                    "#f2ede4", "#fbf8f2", "#f7f2e9", "#fffdf8",
                    "#e3dacc", "#c9bca9", "#2b2620", "#5c5449", "#8a8073"),
            new BaseColor("mist", "Mist", "cool light", false,
                    "#edf1f6", "#f9fbfd", "#f4f7fb", "#ffffff",
                    "#d9e1ea", "#bcc8d6", "#1f2833", "#4d5a6a", "#7c8a9a"),
            new BaseColor("sage", "Sage", "calm light", false,
                    "#edf2ea", "#f9fbf6", "#f4f7f0", "#ffffff",
                    "#d8e1d3", "#bccdb4", "#212a1f", "#515d4d", "#7f8c79")
    );

    private static final List<AccentColor> ACCENTS = List.of(
            new AccentColor("gold", "Gold", "warm, classic", "#c6a15b"),
            new AccentColor("teal", "Teal", "calm, cool", "#2f8f7c"),
            new AccentColor("coral", "Coral", "vibrant, warm", "#c8664f"),
            new AccentColor("amber", "Amber", "energetic, warm", "#ce8a2f"),
            new AccentColor("rose", "Rose", "soft, vibrant", "#ba5a76"),
            new AccentColor("violet", "Violet", "bold, vibrant", "#7e68b2"),
            new AccentColor("sky", "Sky", "cold, calm", "#4a87b5"),
            new AccentColor("sage", "Sage", "earthy, calm", "#7c9162"),
            new AccentColor("copper", "Copper", "warm, earthy", "#b26c41"),
            new AccentColor("indigo", "Indigo", "deep, cool", "#5568ae")
    );

    private static String cachedCss;
    private static String cachedUrl;

    private ThemeManager() {
    }

    public static List<BaseColor> bases() {
        return BASES;
    }

    public static List<AccentColor> accents() {
        return ACCENTS;
    }

    public static int baseIndex() {
        int stored = PREFS.getInt(KEY_BASE, -1);
        if (stored >= 0 && stored < BASES.size()) {
            return stored;
        }
        // Older builds only stored "dark"/"light".
        if ("light".equals(PREFS.get(LEGACY_KEY, "dark"))) {
            return indexOfBase("paper");
        }
        return 0;
    }

    public static int accentIndex() {
        int stored = PREFS.getInt(KEY_ACCENT, 0);
        return stored >= 0 && stored < ACCENTS.size() ? stored : 0;
    }

    public static BaseColor base() {
        return BASES.get(baseIndex());
    }

    public static AccentColor accent() {
        return ACCENTS.get(accentIndex());
    }

    public static void setBaseIndex(int index) {
        if (index < 0 || index >= BASES.size()) {
            return;
        }
        PREFS.putInt(KEY_BASE, index);
        flushQuietly();
        invalidatePalette();
    }

    public static void setAccentIndex(int index) {
        if (index < 0 || index >= ACCENTS.size()) {
            return;
        }
        PREFS.putInt(KEY_ACCENT, index);
        flushQuietly();
        invalidatePalette();
    }

    /** Kept for compatibility: true when the selected base is dark. */
    public static boolean isDark() {
        return base().dark();
    }

    /** Scene background colour of the selected base, also used as the fill. */
    public static Color backgroundColor() {
        return Color.web(base().bg());
    }

    /** Applies the theme to a whole scene, including the generated palette. */
    public static void apply(Scene scene) {
        if (scene == null) {
            return;
        }
        scene.setFill(backgroundColor());
        String palette = paletteUrl();
        if (palette == null) {
            scene.getStylesheets().setAll(THEME_URL);
        } else {
            // Palette stylesheet comes last so its .root tokens win.
            scene.getStylesheets().setAll(THEME_URL, palette);
        }
    }

    /** Applies the theme to a detached root such as a popover or dialog. */
    public static void apply(Parent root) {
        if (root == null) {
            return;
        }
        if (!root.getStyleClass().contains("theme-scope")) {
            root.getStyleClass().add("theme-scope");
        }
        // Keep any stylesheet already attached by the FXML (for example the
        // standalone add-asset dialog) and append the theme + palette after
        // it so the generated palette wins the token cascade.
        List<String> sheets = new ArrayList<>(root.getStylesheets());
        sheets.remove(THEME_URL);
        String palette = paletteUrl();
        if (palette != null) {
            sheets.remove(palette);
        }
        sheets.add(THEME_URL);
        if (palette != null) {
            sheets.add(palette);
        }
        if (!sheets.equals(root.getStylesheets())) {
            root.getStylesheets().setAll(sheets);
        }
    }

    /** True when a scene already carries the admin theme or its generated palette. */
    public static boolean isAdminScene(Scene scene) {
        if (scene == null) {
            return false;
        }
        for (String sheet : scene.getStylesheets()) {
            if (sheet == null) {
                continue;
            }
            String lower = sheet.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("admintheme.css") || lower.contains("admin-theme/palette-")) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Palette maths and CSS generation
    // ------------------------------------------------------------------

    private static String paletteCss() {
        BaseColor b = base();
        AccentColor a = accent();
        boolean dark = b.dark();
        Color bg = Color.web(b.bg());
        Color surface = Color.web(b.surface());
        Color surfaceAlt = Color.web(b.surfaceAlt());
        Color card = Color.web(b.card());
        Color ink = Color.web(b.ink());
        Color accent = Color.web(a.fill());

        Color surfaceHover = dark ? mix(card, ink, 0.07) : mix(card, ink, 0.05);
        Color inset = dark ? mix(bg, Color.BLACK, 0.35) : mix(bg, ink, 0.05);
        Color chip = dark ? mix(card, ink, 0.12) : mix(surfaceAlt, ink, 0.08);

        Color accentHover = dark ? mix(accent, Color.WHITE, 0.12) : mix(accent, Color.BLACK, 0.10);
        Color accentPressed = dark ? mix(accent, Color.BLACK, 0.18) : mix(accent, Color.BLACK, 0.22);
        Color accentText = dark ? mix(accent, Color.WHITE, 0.42) : mix(accent, Color.BLACK, 0.28);
        Color accentSoft = dark ? mix(surfaceAlt, accent, 0.22) : mix(surfaceAlt, accent, 0.16);
        Color onAccent = readableOn(accent);

        Color success = Color.web("#2f9a5e");
        Color successFill = Color.web("#187a40");
        Color onSuccess = Color.WHITE;
        Color warning = Color.web("#c99a3a");
        Color danger = Color.web("#c9565c");

        Color successSoft = dark ? mix(surfaceAlt, success, 0.24) : mix(surfaceAlt, success, 0.16);
        Color successText = dark ? mix(success, Color.WHITE, 0.45) : mix(success, Color.BLACK, 0.38);
        Color successBorder = dark ? mix(surfaceAlt, success, 0.62) : mix(success, surfaceAlt, 0.35);
        Color warnSoft = dark ? mix(surfaceAlt, warning, 0.22) : mix(surfaceAlt, warning, 0.18);
        Color warnText = dark ? mix(warning, Color.WHITE, 0.48) : mix(warning, Color.BLACK, 0.45);
        Color warnBorder = dark ? mix(surfaceAlt, warning, 0.58) : mix(warning, surfaceAlt, 0.30);
        Color dangerText = dark ? mix(danger, Color.WHITE, 0.30) : mix(danger, Color.BLACK, 0.35);
        Color dangerSoft = dark ? mix(surfaceAlt, danger, 0.24) : mix(surfaceAlt, danger, 0.16);
        Color dangerBorder = dark ? mix(surfaceAlt, danger, 0.60) : mix(danger, surfaceAlt, 0.35);
        Color dangerHover = dark ? mix(dangerSoft, Color.WHITE, 0.07) : mix(dangerSoft, danger, 0.10);

        Map<String, Color> tokens = new LinkedHashMap<>();
        tokens.put("-bg", bg);
        tokens.put("-surface", surface);
        tokens.put("-surface-alt", surfaceAlt);
        tokens.put("-card", card);
        tokens.put("-surface-hover", surfaceHover);
        tokens.put("-inset", inset);
        tokens.put("-chip", chip);
        tokens.put("-line", Color.web(b.line()));
        tokens.put("-line-strong", Color.web(b.lineStrong()));
        tokens.put("-ink", ink);
        tokens.put("-ink-soft", Color.web(b.inkSoft()));
        tokens.put("-ink-faint", Color.web(b.inkFaint()));
        tokens.put("-accent", accent);
        tokens.put("-accent-hover", accentHover);
        tokens.put("-accent-pressed", accentPressed);
        tokens.put("-accent-text", accentText);
        tokens.put("-accent-soft", accentSoft);
        tokens.put("-on-accent", onAccent);
        tokens.put("-on-success", onSuccess);
        tokens.put("-success-soft", successSoft);
        tokens.put("-success-text", successText);
        tokens.put("-success-border", successBorder);
        tokens.put("-success-fill", successFill);
        tokens.put("-success-hover", mix(successFill, Color.WHITE, 0.12));
        tokens.put("-success-pressed", mix(successFill, Color.BLACK, 0.18));
        tokens.put("-warn-soft", warnSoft);
        tokens.put("-warn-text", warnText);
        tokens.put("-warn-border", warnBorder);
        tokens.put("-danger", dangerText);
        tokens.put("-danger-soft", dangerSoft);
        tokens.put("-danger-border", dangerBorder);
        tokens.put("-danger-hover", dangerHover);

        StringBuilder css = new StringBuilder();
        css.append("/* Generated by GuessIt admin settings */\n");
        css.append(".root, .theme-scope {\n");
        for (Map.Entry<String, Color> entry : tokens.entrySet()) {
            css.append("    ").append(entry.getKey()).append(": ")
                    .append(hex(entry.getValue())).append(";\n");
        }
        css.append("}\n");
        return css.toString();
    }

    private static void invalidatePalette() {
        cachedCss = null;
        cachedUrl = null;
    }

    /** Writes the generated palette to a file and returns its URL. */
    private static synchronized String paletteUrl() {
        String css = paletteCss();
        if (css.equals(cachedCss) && cachedUrl != null) {
            return cachedUrl;
        }
        try {
            Path dir = Path.of(System.getProperty("user.home"), ".guessit", "admin-theme");
            Files.createDirectories(dir);
            int hash = Math.abs(css.hashCode());
            Path file = dir.resolve("palette-" + hash + ".css");
            if (!Files.exists(file)) {
                Files.writeString(file, css, StandardCharsets.UTF_8);
            }
            cachedCss = css;
            cachedUrl = file.toUri().toString();
            return cachedUrl;
        } catch (IOException | RuntimeException e) {
            // Without the generated sheet the stylesheet defaults still work.
            return null;
        }
    }

    private static int indexOfBase(String id) {
        for (int i = 0; i < BASES.size(); i++) {
            if (BASES.get(i).id().equals(id)) {
                return i;
            }
        }
        return 0;
    }

    private static void flushQuietly() {
        try {
            PREFS.flush();
        } catch (Exception ignored) {
            // Theme choice is cosmetic; a failed flush must not break the app.
        }
    }

    private static Color mix(Color a, Color b, double t) {
        return new Color(
                clamp(a.getRed() + (b.getRed() - a.getRed()) * t),
                clamp(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                clamp(a.getBlue() + (b.getBlue() - a.getBlue()) * t),
                1.0);
    }

    /** Picks the text colour (near-white or near-black) with more contrast. */
    private static Color readableOn(Color background) {
        double luminance = relativeLuminance(background);
        double againstWhite = 1.05 / (luminance + 0.05);
        double againstDark = (luminance + 0.05) / 0.057;
        return againstWhite >= againstDark ? Color.WHITE : Color.web("#141414");
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    private static double relativeLuminance(Color color) {
        return 0.2126 * channel(color.getRed())
                + 0.7152 * channel(color.getGreen())
                + 0.0722 * channel(color.getBlue());
    }

    private static double channel(double value) {
        return value <= 0.03928 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private static String hex(Color color) {
        return String.format("#%02x%02x%02x",
                Math.round(color.getRed() * 255),
                Math.round(color.getGreen() * 255),
                Math.round(color.getBlue() * 255));
    }

    /** Colour swatch list for the settings UI. */
    public static List<String> baseSwatchColors() {
        List<String> colors = new ArrayList<>();
        for (BaseColor base : BASES) {
            colors.add(base.bg());
        }
        return colors;
    }
}
