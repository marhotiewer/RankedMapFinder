package io.github.marhotiewer;

import io.github.marhotiewer.MapFinder.Pick;
import io.github.marhotiewer.MapFinder.RivalScore;
import io.github.marhotiewer.PlayerApi.Player;
import io.github.marhotiewer.PlayerApi.Score;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CategoryTest {

    private static final Player ME = new Player(Platform.SCORESABER, "me", "Me", "NL", 10_000, 500, 20, "", 200, 0.95);
    private static final Player RIVAL = new Player(Platform.SCORESABER, "r", "Rival", "NL", 10_010, 499, 19, "", 200, 0.96);

    /** A player with 60 scores between 8 and 10 stars, and a pick for every map from 5 to 13 stars. */
    private static MapFinder.Result result() {
        List<Score> scores = new ArrayList<>();
        Map<String, RankedMap> maps = new HashMap<>();
        for (int i = 0; i < 60; i++) {
            double stars = 8 + i / 30.0;
            RankedMap m = RankedListCacheTest.map(Platform.SCORESABER, "p" + i, stars, Double.NaN);
            maps.put(m.mapKey(), m);
            scores.add(new Score(m.mapKey(), m.leaderboardId(), stars, 0.94, PpCalculator.scoreSaber(stars, 0.94), Instant.now(), ""));
        }
        SkillProfile skill = SkillProfile.of(scores, maps);

        List<Pick> picks = new ArrayList<>();
        for (int i = 0; i <= 8; i++) {
            RankedMap m = RankedListCacheTest.map(Platform.SCORESABER, "u" + i, 5 + i, i % 2 == 0 ? 3 + i : Double.NaN);
            double acc = skill.expectedAccuracy(m.stars());
            double pp = skill.expectedPp(m);
            List<RivalScore> rivals = i == 4
                    ? List.of(new RivalScore(RIVAL, true, new Score(m.mapKey(), m.leaderboardId(), m.stars(), 0.97, pp * 1.2, Instant.now(), "")))
                    : List.of();
            double rivalGain = rivals.isEmpty() ? 0 : skill.gain(0, pp * 1.2);
            picks.add(new Pick(m, null, acc, pp, skill.gain(0, pp), rivals, rivalGain));
        }
        return new MapFinder.Result(new MapFinder.Request(Platform.SCORESABER, "me", 5, 5, false), ME, skill, List.of(RIVAL),
                picks, scores, List.of(), Instant.now(), Instant.now());
    }

    @Test
    void theDefaultRangeStartsAtTheComfortFloor() {
        MapFinder.Result r = result();
        Category.Filter f = Category.Filter.defaults(r.skill());
        // the top 50 plays by pp are the hardest 50 (8.33 to 9.97 stars)
        assertEquals(8.7, f.minStars(), 1e-9); // a quarter of them are below it, rounded down
        assertEquals(11.0, f.maxStars(), 1e-9); // one star past the hardest, rounded up
        for (Category c : Category.values()) {
            for (Pick p : c.select(r, f)) {
                assertTrue(p.map().stars() >= f.minStars() && p.map().stars() <= f.maxStars(), c + " " + p.map().stars());
            }
        }
    }

    @Test
    void everyListShowsWhatItSays() {
        MapFinder.Result r = result();
        Category.Filter all = new Category.Filter(0, 20, false, false, Set.of(), "");
        assertEquals(List.of("u4"), Category.RIVALS.select(r, all).stream().map(p -> p.map().hash()).toList());
        assertTrue(Category.TECH.select(r, all).stream().noneMatch(p -> Double.isNaN(p.map().techRating())));
        List<Pick> tech = Category.TECH.select(r, all);
        for (int i = 1; i < tech.size(); i++) assertTrue(tech.get(i - 1).map().techRating() >= tech.get(i).map().techRating());
        assertTrue(Category.IMPROVE.select(r, all).isEmpty(), "nothing was played");
        assertTrue(Category.CHALLENGE.select(r, all).stream().allMatch(p -> p.map().stars() >= r.skill().typicalStars()));
        assertEquals(9, Category.ALL.select(r, all).size());
    }

    @Test
    void hiddenAndSearchedMapsAreFilteredOut() {
        MapFinder.Result r = result();
        Category.Filter hidden = new Category.Filter(0, 20, false, false, Set.of(r.picks().getFirst().map().mapKey()), "");
        assertEquals(8, Category.ALL.select(r, hidden).size());
        Category.Filter shown = new Category.Filter(0, 20, false, true, hidden.hidden(), "");
        assertEquals(9, Category.ALL.select(r, shown).size());
        Category.Filter search = new Category.Filter(0, 20, false, false, Set.of(), "song u3");
        assertEquals(List.of("u3"), Category.ALL.select(r, search).stream().map(p -> p.map().hash()).toList());
    }

    @Test
    void reasonsNameTheRival() {
        MapFinder.Result r = result();
        Pick withRival = r.picks().get(4);
        assertTrue(Category.RIVALS.reason(withRival, r).startsWith("Match Rival's 97.00%"));
        assertEquals(1, Category.rivalsPassed(withRival.rivalGain() + 20, r));
    }
}
