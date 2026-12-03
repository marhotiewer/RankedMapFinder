package io.github.marhotiewer;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class PpCalculatorTest {

    @Test
    void scoreSaberPpGrowsWithStarsAndAccuracy() {
        assertEquals(2 * PpCalculator.scoreSaber(5, 0.95), PpCalculator.scoreSaber(10, 0.95), 1e-9);
        assertTrue(PpCalculator.scoreSaber(10, 0.96) > PpCalculator.scoreSaber(10, 0.95));
        assertEquals(0, PpCalculator.scoreSaber(10, Double.NaN));
    }

    @Test
    void beatLeaderPpGrowsWithAccuracy() {
        double low = PpCalculator.beatLeader(0.94, 10, 9, 4);
        double high = PpCalculator.beatLeader(0.97, 10, 9, 4);
        assertTrue(high > low && low > 0);
    }

    @Test
    void weightedTotalWeighsEachNextScoreLess() {
        assertEquals(100 + 100 * 0.965, PpCalculator.weightedTotal(new double[]{100, 100}), 1e-9);
        assertEquals(0, PpCalculator.weightedTotal(new double[0]));
    }

    /** The gain must equal the difference of the weighted totals with the score replaced, computed the slow way. */
    @Test
    void gainMatchesRecomputingTheWholeTotal() {
        Random random = new Random(42);
        for (int round = 0; round < 500; round++) {
            int n = random.nextInt(60);
            double[] pp = new double[n];
            for (int i = 0; i < n; i++) pp[i] = Math.round(random.nextDouble() * 500 * 100) / 100.0;
            double[] sorted = PpCalculator.sortDescending(pp);
            double oldPp = n > 0 && random.nextBoolean() ? sorted[random.nextInt(n)] : 0;
            double newPp = random.nextDouble() * 600;

            List<Double> after = new ArrayList<>();
            boolean removed = oldPp <= 0;
            for (double v : sorted) {
                if (!removed && v == oldPp) {
                    removed = true;
                    continue;
                }
                after.add(v);
            }
            after.add(Math.max(newPp, oldPp));
            double[] next = PpCalculator.sortDescending(after.stream().mapToDouble(Double::doubleValue).toArray());
            double expected = Math.max(0, PpCalculator.weightedTotal(next) - PpCalculator.weightedTotal(sorted));
            assertEquals(expected, PpCalculator.gain(sorted, oldPp, newPp), 1e-6, "round " + round);
        }
    }

    @Test
    void noGainWithoutABetterScore() {
        double[] sorted = {300, 200, 100};
        assertEquals(0, PpCalculator.gain(sorted, 200, 150));
        assertEquals(0, PpCalculator.gain(sorted, 200, 200));
    }
}
