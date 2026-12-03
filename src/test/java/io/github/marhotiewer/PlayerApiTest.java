package io.github.marhotiewer;

import io.github.marhotiewer.PlayerApi.Player;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlayerApiTest {

    private static Player player(String id, String name) {
        return new Player(Platform.SCORESABER, id, name, "NL", 10000, 100, 5, "", 500, 0.95);
    }

    @Test
    void readsIdsFromProfileLinks() {
        assertEquals("76561198000000000", PlayerApi.parsePlayerId("https://scoresaber.com/u/76561198000000000?page=2"));
        assertEquals("someone", PlayerApi.parsePlayerId("beatleader.com/u/someone"));
        assertEquals("12345678", PlayerApi.parsePlayerId("  12345678 "));
        assertEquals("", PlayerApi.parsePlayerId(null));
    }

    @Test
    void tellsIdsAndLinksFromNames() {
        assertTrue(PlayerApi.isIdOrLink("https://scoresaber.com/u/123"));
        assertTrue(PlayerApi.isIdOrLink("76561198000000000"));
        assertFalse(PlayerApi.isIdOrLink("Taichi"));
        assertFalse(PlayerApi.isIdOrLink("1234")); // short numbers can be names
    }

    @Test
    void anObviousMatchNeedsNoChoice() {
        assertEquals("1", PlayerApi.obviousMatch(List.of(player("1", "Alpha")), "alp").id());
        assertEquals("2", PlayerApi.obviousMatch(List.of(player("1", "Alphabet"), player("2", "alpha")), "Alpha").id());
        assertNull(PlayerApi.obviousMatch(List.of(player("1", "Alphabet"), player("2", "Alphas")), "Alpha"));
    }

    @Test
    void beatLeaderKeysLoseTheirPadding() {
        assertEquals("23c7b", RankedMapList.beatLeaderKey("23C7Bxxx"));
        assertEquals("", RankedMapList.beatLeaderKey("not-a-key"));
        assertEquals("Standard", RankedMapList.scoreSaberMode("SoloStandard"));
    }
}
