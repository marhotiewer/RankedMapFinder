package io.github.marhotiewer;

import io.github.marhotiewer.PlayerApi.Score;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SkillProfileTest {

    /** Accuracy drops from 96% at 8 stars to 92% at 10 stars. */
    private static SkillProfile profile() {
        List<Score> scores = new ArrayList<>();
        Map<String, RankedMap> maps = new HashMap<>();
        for (int i = 0; i < 60; i++) {
            double stars = 8 + i / 30.0;
            double acc = 0.96 - (stars - 8) * 0.02;
            RankedMap m = RankedListCacheTest.map(Platform.SCORESABER, "p" + i, stars, Double.NaN);
            maps.put(m.mapKey(), m);
            scores.add(new Score(m.mapKey(), m.leaderboardId(), stars, acc, PpCalculator.scoreSaber(stars, acc), Instant.now(), ""));
        }
        return SkillProfile.of(scores, maps);
    }

    @Test
    void harderMapsAreExpectedToGoWorse() {
        SkillProfile skill = profile();
        assertTrue(skill.expectedAccuracy(9) > skill.expectedAccuracy(10));
        assertTrue(skill.expectedAccuracy(10) > skill.expectedAccuracy(11));
    }

    @Test
    void easyMapsNeverPromiseMoreThanTheBestPlay() {
        SkillProfile skill = profile();
        double best = 0.96;
        // the line would give 1.03 at 4.5 stars
        assertTrue(skill.expectedAccuracy(4.5) <= best + 1e-9, "" + skill.expectedAccuracy(4.5));
        assertTrue(skill.expectedAccuracy(1) <= best + 1e-9);
    }
}
