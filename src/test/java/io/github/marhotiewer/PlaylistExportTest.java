package io.github.marhotiewer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlaylistExportTest {

    @TempDir
    Path dir;

    private static RankedMap map(String hash, int difficulty) {
        RankedMap m = RankedListCacheTest.map(Platform.SCORESABER, hash, 9, Double.NaN);
        return new RankedMap(m.platform(), m.leaderboardId(), m.hash(), m.key(), m.name(), m.subName(), m.artist(), m.mapper(),
                difficulty, m.mode(), m.stars(), m.passRating(), m.accRating(), m.techRating(), m.njs(), m.nps(), m.bpm(),
                m.durationSeconds(), m.upVotes(), m.downVotes(), m.styleFlags());
    }

    @Test
    void oneEntryPerSongWithItsDifficulties() throws Exception {
        Path file = dir.resolve("queue.bplist");
        PlaylistExport.write(file, "Stream", "Me", List.of(map("aa", 9), map("bb", 7), map("aa", 7), map("aa", 9)));
        JsonNode root = new ObjectMapper().readTree(Files.readString(file));
        assertEquals("Stream", root.path("playlistTitle").asText());
        JsonNode songs = root.path("songs");
        assertEquals(2, songs.size());
        assertEquals("AA", songs.get(0).path("hash").asText());
        assertEquals("1a2b", songs.get(0).path("key").asText());
        assertEquals(2, songs.get(0).path("difficulties").size(), "the duplicate Expert+ is listed once");
        assertEquals("expertPlus", songs.get(0).path("difficulties").get(0).path("name").asText());
        assertEquals("Standard", songs.get(0).path("difficulties").get(0).path("characteristic").asText());
        assertEquals("expert", songs.get(1).path("difficulties").get(0).path("name").asText());
    }
}
