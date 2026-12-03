package io.github.marhotiewer.gui;

import io.github.marhotiewer.Category;
import io.github.marhotiewer.Platform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SettingsTest {

    @TempDir
    Path dir;

    @Test
    void savesToTheFileAndReadsItBack() {
        Path file = dir.resolve("settings.json");
        Settings s = new Settings(file);
        assertEquals(Settings.Theme.DARK, s.theme());
        assertEquals(Platform.SCORESABER, s.platform());
        assertNull(s.playerId(Platform.SCORESABER));
        assertTrue(Double.isNaN(s.minStars(Platform.SCORESABER)));

        s.setTheme(Settings.Theme.LIGHT);
        s.setPlatform(Platform.BEATLEADER);
        s.setPlayer(Platform.BEATLEADER, "123", "Someone");
        s.setRivals(8, 3);
        s.setStars(Platform.BEATLEADER, 7.25, Double.NaN);
        s.setHidden(Platform.BEATLEADER, Set.of("abc/Standard/9"));
        s.setCategory(Category.TECH);
        assertTrue(Files.exists(file));

        Settings again = new Settings(file);
        assertEquals(Settings.Theme.LIGHT, again.theme());
        assertEquals(Platform.BEATLEADER, again.platform());
        assertEquals("123", again.playerId(Platform.BEATLEADER));
        assertEquals("Someone", again.playerName(Platform.BEATLEADER));
        assertEquals(8, again.globalRivals());
        assertEquals(3, again.countryRivals());
        assertEquals(7.25, again.minStars(Platform.BEATLEADER));
        assertTrue(Double.isNaN(again.maxStars(Platform.BEATLEADER)));
        assertTrue(Double.isNaN(again.minStars(Platform.SCORESABER)), "star ranges are per ranking");
        assertEquals(Set.of("abc/Standard/9"), again.hidden(Platform.BEATLEADER));
        assertEquals(Category.TECH, again.category());

        again.setPlayer(Platform.BEATLEADER, null, null);
        again.setStars(Platform.BEATLEADER, Double.NaN, Double.NaN);
        Settings third = new Settings(file);
        assertNull(third.playerId(Platform.BEATLEADER));
        assertTrue(Double.isNaN(third.minStars(Platform.BEATLEADER)));
    }

    @Test
    void outOfRangeRivalCountsAreClamped() {
        Settings s = new Settings(dir.resolve("settings.json"));
        s.setRivals(500, -3);
        assertEquals(Settings.MAX_RIVALS, s.globalRivals());
        assertEquals(0, s.countryRivals());
    }

    @Test
    void aBrokenFileFallsBackToDefaults() throws Exception {
        Path file = dir.resolve("settings.json");
        Files.writeString(file, "null");
        assertEquals(Settings.Theme.DARK, new Settings(file).theme());
        Files.writeString(file, "{ not json");
        Settings s = new Settings(file);
        assertEquals(Settings.Accent.VIOLET, s.accent());
        s.setAccent(Settings.Accent.PINK);
        assertEquals(Settings.Accent.PINK, new Settings(file).accent());
        Files.writeString(file, "{\"theme\": \"PURPLE\", \"platform\": \"NOPE\"}");
        assertEquals(Settings.Theme.DARK, new Settings(file).theme());
        assertEquals(Platform.SCORESABER, new Settings(file).platform());
    }
}
