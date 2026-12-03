package io.github.marhotiewer.gui;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.github.marhotiewer.AppPaths;
import io.github.marhotiewer.Category;
import io.github.marhotiewer.Platform;

import java.awt.Rectangle;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * The user's GUI settings, kept in {@code settings.json} in the app data folder, so deleting that
 * folder resets the whole app. Reads come from memory; every change is written straight away.
 */
final class Settings {

    enum Theme { DARK, LIGHT }

    /** Accent colors offered in the settings. */
    enum Accent {
        VIOLET("Violet", 0x8B5CF6), BLUE("Blue", 0x3B82F6), TEAL("Teal", 0x14B8A6),
        GREEN("Green", 0x22C55E), ORANGE("Orange", 0xF59E0B), PINK("Pink", 0xEC4899);

        final String label;
        final int rgb;

        Accent(String label, int rgb) {
            this.label = label;
            this.rgb = rgb;
        }
    }

    /** Players above you to compare with, per ranking (global and country). */
    static final int DEFAULT_RIVALS = 5;
    static final int MAX_RIVALS = 50;

    private static final JsonMapper JSON = new JsonMapper();

    private static final String THEME = "theme";
    private static final String ACCENT = "accent";
    private static final String PLATFORM = "platform";         // the ranking to climb
    private static final String PLAYER = "player.";            // + platform name: the player id
    private static final String PLAYER_NAME = "playerName.";
    private static final String GLOBAL_RIVALS = "globalRivals";
    private static final String COUNTRY_RIVALS = "countryRivals";
    private static final String MIN_STARS = "minStars.";       // + platform name; absent: the player's comfort floor
    private static final String MAX_STARS = "maxStars.";       // + platform name; absent: hardest top play + 1
    private static final String HIDDEN = "hidden.";            // + platform name: hidden map keys, space separated
    private static final String UNPLAYED_ONLY = "unplayedOnly";
    private static final String CATEGORY = "category";
    private static final String AUTO_LOAD = "autoLoad";
    private static final String VOLUME = "volume";              // 0..100
    private static final String PREVIEW_ON_SELECT = "previewOnSelect";
    private static final String QUEUE = "queue.";              // + platform name: queued map keys, space separated
    private static final String STYLE = "style";               // map style flags to show, 0 for all
    private static final String WINDOW = "window";
    private static final String MAXIMIZED = "maximized";

    private final Path file;
    private final Map<String, String> values = new TreeMap<>();

    Settings() {
        this(AppPaths.settingsFile());
    }

    /** Settings kept in {@code file}. */
    Settings(Path file) {
        this.file = file;
        if (Files.exists(file)) {
            try {
                Map<String, String> read = JSON.readValue(file.toFile(), new TypeReference<>() { });
                if (read != null) read.forEach((k, v) -> { if (k != null && v != null) values.put(k, v); });
            } catch (IOException e) {
                System.err.println("Could not read " + file + ", using default settings: " + e.getMessage());
            }
        }
    }

    private String get(String key, String fallback) {
        return values.getOrDefault(key, fallback);
    }

    private boolean getBoolean(String key, boolean fallback) {
        String v = values.get(key);
        return v == null ? fallback : Boolean.parseBoolean(v);
    }

    private int getInt(String key, int fallback) {
        try {
            return Integer.parseInt(values.get(key));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** The number, or NaN when it is not set. */
    private double getDouble(String key) {
        try {
            String v = values.get(key);
            return v == null ? Double.NaN : Double.parseDouble(v);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private <E extends Enum<E>> E getEnum(String key, E fallback) {
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), get(key, fallback.name()));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private void put(String key, Object value) {
        putAll(Map.of(key, String.valueOf(value)));
    }

    private void putAll(Map<String, String> changes) {
        if (changes.entrySet().stream().allMatch(e -> e.getValue().equals(values.get(e.getKey())))) return;
        values.putAll(changes);
        trySave();
    }

    private void remove(String... keys) {
        boolean changed = false;
        for (String k : keys) changed |= values.remove(k) != null;
        if (changed) trySave();
    }

    private void trySave() {
        try {
            AppPaths.writeAtomically(file, JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(values));
        } catch (IOException e) {
            System.err.println("Could not save the settings to " + file + ": " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- look

    Theme theme() {
        return getEnum(THEME, Theme.DARK);
    }

    void setTheme(Theme theme) {
        put(THEME, theme.name());
    }

    Accent accent() {
        return getEnum(ACCENT, Accent.VIOLET);
    }

    void setAccent(Accent accent) {
        put(ACCENT, accent.name());
    }

    // ---------------------------------------------------------------- the player

    /** The ranking to climb: maps are suggested for this platform. */
    Platform platform() {
        return getEnum(PLATFORM, Platform.SCORESABER);
    }

    void setPlatform(Platform platform) {
        put(PLATFORM, platform.name());
    }

    /** The chosen player on this platform, or null. */
    String playerId(Platform platform) {
        String id = get(PLAYER + platform.name(), "");
        return id.isBlank() ? null : id;
    }

    /** The player's name as last seen ("" if none). */
    String playerName(Platform platform) {
        return get(PLAYER_NAME + platform.name(), "");
    }

    /** Chooses a player, or forgets the player with null. */
    void setPlayer(Platform platform, String id, String name) {
        if (id == null || id.isBlank()) {
            remove(PLAYER + platform.name(), PLAYER_NAME + platform.name());
        } else {
            putAll(Map.of(PLAYER + platform.name(), id, PLAYER_NAME + platform.name(), name == null ? "" : name));
        }
    }

    int globalRivals() {
        return Math.clamp(getInt(GLOBAL_RIVALS, DEFAULT_RIVALS), 0, MAX_RIVALS);
    }

    int countryRivals() {
        return Math.clamp(getInt(COUNTRY_RIVALS, DEFAULT_RIVALS), 0, MAX_RIVALS);
    }

    void setRivals(int global, int country) {
        putAll(Map.of(GLOBAL_RIVALS, String.valueOf(Math.clamp(global, 0, MAX_RIVALS)),
                COUNTRY_RIVALS, String.valueOf(Math.clamp(country, 0, MAX_RIVALS))));
    }

    /** Load the maps at startup when a player is chosen. */
    boolean autoLoad() {
        return getBoolean(AUTO_LOAD, true);
    }

    void setAutoLoad(boolean on) {
        put(AUTO_LOAD, on);
    }

    // ---------------------------------------------------------------- the map lists

    /** The lowest stars to suggest, or NaN for the player's comfort floor. */
    double minStars(Platform platform) {
        return getDouble(MIN_STARS + platform.name());
    }

    /** The highest stars to suggest, or NaN for one star past the hardest top play. */
    double maxStars(Platform platform) {
        return getDouble(MAX_STARS + platform.name());
    }

    /** Sets the star range; NaN for the player's default. */
    void setStars(Platform platform, double min, double max) {
        for (Map.Entry<String, Double> e : Map.of(MIN_STARS, min, MAX_STARS, max).entrySet()) {
            String key = e.getKey() + platform.name();
            if (Double.isNaN(e.getValue())) remove(key);
            else put(key, Math.round(e.getValue() * 100) / 100.0);
        }
    }

    /** Map keys the user hid on this platform ("played it already"). */
    Set<String> hidden(Platform platform) {
        String v = get(HIDDEN + platform.name(), "").trim();
        if (v.isEmpty()) return Set.of();
        return Arrays.stream(v.split("\\s+")).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    void setHidden(Platform platform, Set<String> keys) {
        if (keys.isEmpty()) remove(HIDDEN + platform.name());
        else put(HIDDEN + platform.name(), String.join(" ", keys));
    }

    boolean unplayedOnly() {
        return getBoolean(UNPLAYED_ONLY, false);
    }

    void setUnplayedOnly(boolean on) {
        put(UNPLAYED_ONLY, on);
    }

    /** The list shown last. */
    Category category() {
        return getEnum(CATEGORY, Category.TOP_PICKS);
    }

    void setCategory(Category category) {
        put(CATEGORY, category.name());
    }

    /** Only maps of this style (RankedMap.STYLE_ flags), 0 for every map. */
    int style() {
        return Math.max(0, getInt(STYLE, 0));
    }

    void setStyle(int style) {
        put(STYLE, style);
    }

    // ---------------------------------------------------------------- previews and the queue

    /** Preview volume, 0..100. */
    int volume() {
        return Math.clamp(getInt(VOLUME, 60), 0, 100);
    }

    void setVolume(int volume) {
        put(VOLUME, Math.clamp(volume, 0, 100));
    }

    /** Play a map's preview as soon as it is selected in a list. */
    boolean previewOnSelect() {
        return getBoolean(PREVIEW_ON_SELECT, false);
    }

    void setPreviewOnSelect(boolean on) {
        put(PREVIEW_ON_SELECT, on);
    }

    /** The maps queued on this platform, in order (map keys). */
    java.util.List<String> queue(Platform platform) {
        String v = get(QUEUE + platform.name(), "").trim();
        if (v.isEmpty()) return java.util.List.of();
        return Arrays.stream(v.split("\\s+")).distinct().toList();
    }

    void setQueue(Platform platform, java.util.List<String> keys) {
        if (keys.isEmpty()) remove(QUEUE + platform.name());
        else put(QUEUE + platform.name(), String.join(" ", keys));
    }

    // ---------------------------------------------------------------- window

    /** The last window bounds (unscaled screen pixels), or null. */
    Rectangle windowBounds() {
        String[] p = get(WINDOW, "").split(",");
        if (p.length != 4) return null;
        try {
            Rectangle r = new Rectangle(Integer.parseInt(p[0]), Integer.parseInt(p[1]),
                    Integer.parseInt(p[2]), Integer.parseInt(p[3]));
            return r.width > 200 && r.height > 200 ? r : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    void setWindowBounds(Rectangle r, boolean maximized) {
        putAll(Map.of(WINDOW, r.x + "," + r.y + "," + r.width + "," + r.height,
                MAXIMIZED, String.valueOf(maximized)));
    }

    boolean maximized() {
        return getBoolean(MAXIMIZED, false);
    }
}
