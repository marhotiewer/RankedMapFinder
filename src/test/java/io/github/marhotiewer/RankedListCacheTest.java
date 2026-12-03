package io.github.marhotiewer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RankedListCacheTest {

    @TempDir
    Path dir;

    static RankedMap map(Platform platform, String hash, double stars, double tech) {
        return new RankedMap(platform, "lb" + hash, hash, "1a2b", "Song " + hash, "", "Artist", "Mapper", 9, "Standard",
                stars, Double.NaN, Double.NaN, tech, 18, Double.NaN, 200, 150, 10, 2, RankedMap.STYLE_TECH);
    }

    @Test
    void savesAndReadsBackIncludingUnknownValues() throws Exception {
        Path file = dir.resolve("ranked.json");
        Instant at = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        List<RankedMap> maps = List.of(map(Platform.SCORESABER, "aa", 9.5, 4.2), map(Platform.SCORESABER, "bb", 11, Double.NaN));
        RankedListCache.save(file, new RankedListCache.Snapshot(Platform.SCORESABER, at, maps));

        RankedListCache.Snapshot back = RankedListCache.load(file, Platform.SCORESABER).orElseThrow();
        assertEquals(at, back.fetchedAt());
        assertEquals(maps, back.maps()); // records compare NaN fields as equal
        assertTrue(Double.isNaN(back.maps().get(1).techRating()));
    }

    @Test
    void anotherPlatformOrADamagedFileReadsAsEmpty() throws Exception {
        Path file = dir.resolve("ranked.json");
        RankedListCache.save(file, new RankedListCache.Snapshot(Platform.BEATLEADER, Instant.now(),
                List.of(map(Platform.BEATLEADER, "aa", 9.5, 4.2))));
        assertTrue(RankedListCache.load(file, Platform.SCORESABER).isEmpty());
        Files.writeString(file, "{ broken");
        assertTrue(RankedListCache.load(file, Platform.BEATLEADER).isEmpty());
        assertTrue(RankedListCache.load(dir.resolve("missing.json"), Platform.BEATLEADER).isEmpty());
    }
}
