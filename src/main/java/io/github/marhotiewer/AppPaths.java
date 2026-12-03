package io.github.marhotiewer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * Where the app keeps its own files (settings, ranked list cache, cover thumbnails):
 * {@code %APPDATA%\RankedMapFinder} on Windows, {@code ~/Library/Application Support/RankedMapFinder}
 * on macOS and {@code $XDG_DATA_HOME/RankedMapFinder} (default {@code ~/.local/share}) elsewhere.
 * The system property {@code rankedmapfinder.home} overrides it (used by tests).
 */
public final class AppPaths {

    private static final String NAME = "RankedMapFinder";

    private AppPaths() {
    }

    public static Path dataDir() {
        String override = System.getProperty("rankedmapfinder.home");
        if (override != null && !override.isBlank()) return Path.of(override).toAbsolutePath();

        String home = System.getProperty("user.home", ".");
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            if (os.contains("win")) {
                String appData = System.getenv("APPDATA");
                return (appData != null && !appData.isBlank() ? Path.of(appData) : Path.of(home, "AppData", "Roaming"))
                        .resolve(NAME);
            }
            if (os.contains("mac")) return Path.of(home, "Library", "Application Support", NAME);
            String xdg = System.getenv("XDG_DATA_HOME");
            return (xdg != null && !xdg.isBlank() ? Path.of(xdg) : Path.of(home, ".local", "share")).resolve(NAME);
        } catch (InvalidPathException e) {
            return Path.of(home, "." + NAME.toLowerCase(Locale.ROOT));
        }
    }

    /** The saved ranked list of one platform (with BeatLeader's data merged in for ScoreSaber). */
    public static Path rankedListFile(Platform platform) {
        return dataDir().resolve("ranked-" + platform.name().toLowerCase(Locale.ROOT) + ".json");
    }

    /** The app's settings (players, theme, star range, hidden maps...). */
    public static Path settingsFile() {
        return dataDir().resolve("settings.json");
    }

    public static Path coverCacheDir() {
        return dataDir().resolve("covers");
    }

    /** How RankedMapFinder introduces itself to the sites it reads, e.g. "RankedMapFinder/2.0.0". */
    public static final String USER_AGENT = NAME + "/" + version();

    /** The app version from the jar manifest, or "dev" when run from an IDE. */
    public static String version() {
        String v = AppPaths.class.getPackage().getImplementationVersion();
        return v == null || v.isBlank() ? "dev" : v;
    }

    /**
     * Writes the file through a temporary file in the same folder and a rename, so a crash or a
     * full disk never leaves a half-written file behind. Creates the folder if needed.
     */
    public static void writeAtomically(Path target, byte[] content) throws IOException {
        Path dir = target.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, target.getFileName().toString(), ".tmp");
        try {
            Files.write(tmp, content);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
