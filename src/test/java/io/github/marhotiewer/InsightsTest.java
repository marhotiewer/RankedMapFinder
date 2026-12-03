package io.github.marhotiewer;

import io.github.marhotiewer.MapFinder.Pick;
import io.github.marhotiewer.PlayerApi.Score;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class InsightsTest {

    private static RankedMap styled(String hash, double stars, int style) {
        RankedMap m = RankedListCacheTest.map(Platform.SCORESABER, hash, stars, Double.NaN);
        return new RankedMap(m.platform(), m.leaderboardId(), m.hash(), m.key(), m.name(), m.subName(), m.artist(), m.mapper(),
                m.difficulty(), m.mode(), m.stars(), m.passRating(), m.accRating(), m.techRating(), m.njs(), m.nps(), m.bpm(),
                m.durationSeconds(), m.upVotes(), m.downVotes(), style);
    }

    @Test
    void findsTheStylesThePlayerIsBetterAt() {
        List<Score> scores = new ArrayList<>();
        Map<String, RankedMap> maps = new HashMap<>();
        List<Pick> picks = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            boolean tech = i % 2 == 0;
            RankedMap m = styled("m" + i, 9 + (i % 5) * 0.2, tech ? RankedMap.STYLE_TECH : RankedMap.STYLE_SPEED);
            double acc = tech ? 0.95 : 0.93; // better on tech
            Score s = new Score(m.mapKey(), m.leaderboardId(), m.stars(), acc, PpCalculator.scoreSaber(m.stars(), acc), null, "");
            scores.add(s);
            maps.put(m.mapKey(), m);
            picks.add(new Pick(m, s, 0.94, 0, 0, List.of(), 0));
        }
        SkillProfile skill = SkillProfile.of(scores, maps);
        MapFinder.Result r = new MapFinder.Result(new MapFinder.Request(Platform.SCORESABER, "me", 0, 0, false), null, skill,
                List.of(), picks, scores, List.of(), null, null);
        List<Insights.StyleStat> styles = Insights.styles(r, 5);
        assertEquals(List.of("Tech", "Speed"), styles.stream().map(Insights.StyleStat::label).toList());
        assertTrue(styles.get(0).difference() > 0);
        assertTrue(styles.get(1).difference() < 0);
        assertEquals(20, styles.get(0).plays());
        assertTrue(Insights.styles(r, 21).isEmpty());
    }

    @Test
    void countsScoresPerWeek() {
        LocalDate today = LocalDate.of(2026, 12, 3); // a Thursday
        List<Score> scores = List.of(
                score(LocalDate.of(2026, 12, 1)), score(LocalDate.of(2026, 11, 30)), // this week (from Monday 30th)
                score(LocalDate.of(2026, 11, 29)),                                   // last week
                score(LocalDate.of(2025, 1, 1)));                                    // long ago
        List<Insights.Week> weeks = Insights.activity(scores, 4, today, ZoneOffset.UTC);
        assertEquals(4, weeks.size());
        assertEquals(LocalDate.of(2026, 11, 30), weeks.getLast().monday());
        assertEquals(2, weeks.getLast().scores());
        assertEquals(1, weeks.get(2).scores());
        assertEquals(3, weeks.stream().mapToInt(Insights.Week::scores).sum());
    }

    private static Score score(LocalDate day) {
        return new Score("k" + day, "lb", 10, 0.9, 100, day.atStartOfDay().toInstant(ZoneOffset.UTC), "");
    }

    @Test
    void groupsThePpToGainByStars() {
        List<Pick> picks = List.of(
                new Pick(styled("a", 9.2, 0), null, 0.9, 200, 3, List.of(), 0),
                new Pick(styled("b", 9.4, 0), null, 0.9, 200, 1, List.of(), 0),
                new Pick(styled("c", 10.6, 0), null, 0.9, 200, 0, List.of(), 0),
                new Pick(styled("d", 13, 0), null, 0.9, 200, 5, List.of(), 0));
        List<Insights.StarBand> bands = Insights.starBands(picks, 9, 11, 0.5);
        assertEquals(4, bands.size());
        assertEquals(2, bands.get(0).maps());
        assertEquals(3, bands.get(0).bestGain(), 1e-9);
        assertEquals(4, bands.get(0).totalGain(), 1e-9);
        assertEquals(1, bands.get(3).maps());
        assertEquals(0, bands.get(3).withGain());
    }
}
