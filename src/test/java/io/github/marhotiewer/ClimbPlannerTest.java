package io.github.marhotiewer;

import io.github.marhotiewer.MapFinder.Pick;
import io.github.marhotiewer.PlayerApi.Score;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ClimbPlannerTest {

    private static final double[] MY_PP = {400, 380, 360, 340, 320, 300, 280, 260, 240, 220};

    private static Pick pick(String hash, double expectedPp, Score mine) {
        return pick(hash, 10, expectedPp, mine);
    }

    private static Pick pick(String hash, double stars, double expectedPp, Score mine) {
        RankedMap m = RankedListCacheTest.map(Platform.SCORESABER, hash, stars, Double.NaN);
        double old = mine == null ? 0 : mine.pp();
        return new Pick(m, mine, 0.95, expectedPp, PpCalculator.gain(MY_PP, old, expectedPp), List.of(), 0);
    }

    @Test
    void picksTheFewestMapsThatReachTheTarget() {
        List<Pick> candidates = List.of(pick("a", 390, null), pick("b", 250, null), pick("c", 370, null), pick("d", 100, null));
        ClimbPlanner.Plan plan = ClimbPlanner.plan(MY_PP, candidates, 300, 10);
        assertTrue(plan.reached());
        assertEquals(List.of("a", "c"), plan.steps().stream().map(s -> s.pick().map().hash()).toList());

        // the plan's total is exactly what the scores would add together
        double[] after = ClimbPlanner.replace(ClimbPlanner.replace(MY_PP, 0, 390), 0, 370);
        assertEquals(PpCalculator.weightedTotal(after) - PpCalculator.weightedTotal(MY_PP), plan.gained(), 1e-9);
        // later maps gain less than they would alone: the first one pushed the rest down
        assertTrue(plan.steps().get(1).gain() < candidates.get(2).gain());
    }

    @Test
    void whenOneMapIsEnoughItPicksTheEasiest() {
        List<Pick> candidates = List.of(pick("hard", 14, 600, null), pick("easy", 9, 300, null), pick("easier", 8, 120, null));
        ClimbPlanner.Plan plan = ClimbPlanner.plan(MY_PP, candidates, 100, 10);
        assertTrue(plan.reached());
        assertEquals(List.of("easy"), plan.steps().stream().map(s -> s.pick().map().hash()).toList());
    }

    @Test
    void anImprovedScoreReplacesTheOldOne() {
        Score old = new Score("x", "lb", 10, 0.9, 300, Instant.now(), "");
        Pick improve = pick("x", 330, old);
        ClimbPlanner.Plan plan = ClimbPlanner.plan(MY_PP, List.of(improve), 1000, 5);
        assertFalse(plan.reached());
        assertEquals(1, plan.steps().size());
        assertEquals(improve.gain(), plan.gained(), 1e-9);
    }

    @Test
    void stopsWhenNothingHelps() {
        List<Pick> none = new ArrayList<>();
        none.add(pick("low", 10, null));
        ClimbPlanner.Plan plan = ClimbPlanner.plan(MY_PP, none, 50, 10);
        assertFalse(plan.reached());
        assertTrue(plan.gained() < 50);
        assertTrue(ClimbPlanner.plan(MY_PP, List.of(), 5, 10).steps().isEmpty());
    }

    @Test
    void theCombinedGainMatchesThePlan() {
        List<Pick> candidates = List.of(pick("a", 390, null), pick("c", 370, null));
        ClimbPlanner.Plan plan = ClimbPlanner.plan(MY_PP, candidates, 1000, 10);
        assertEquals(plan.gained(), ClimbPlanner.combinedGain(MY_PP, candidates), 1e-9);
        assertTrue(ClimbPlanner.combinedGain(MY_PP, candidates) < candidates.get(0).gain() + candidates.get(1).gain());
        // a score already better than the expected one adds nothing
        Score good = new Score("g", "lb", 10, 0.97, 300, Instant.now(), "");
        assertEquals(0, ClimbPlanner.combinedGain(MY_PP, List.of(pick("g", 290, good))), 1e-9);
    }
}
