package io.github.marhotiewer;

import io.github.marhotiewer.PlayerApi.Score;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * What a player's ranked scores say about them: the star range they are used to, and what
 * accuracy they can be expected to get at a given difficulty.
 *
 * <ul>
 *   <li><b>Comfort floor</b>: a quarter of the player's top 50 plays are below this many stars.
 *       Maps below it feel too slow, so they are not suggested by default.</li>
 *   <li><b>Typical</b>: the median stars of the top 50 plays.</li>
 *   <li><b>Peak</b>: the hardest of the top 50 plays.</li>
 *   <li><b>Expected accuracy</b>: a straight line through accuracy against stars of the top
 *       plays, so a harder map gets a lower expected accuracy.</li>
 * </ul>
 */
public final class SkillProfile {

    private static final int TOP_PLAYS = 50;     // for the star range
    private static final int MODEL_PLAYS = 150;  // for the accuracy model

    private final double comfortFloor;
    private final double typical;
    private final double peak;
    private final double intercept;
    private final double slope;
    private final double ppScale;
    private final double bestAccuracy;
    private final double[] sortedPp;

    private SkillProfile(double comfortFloor, double typical, double peak, double intercept, double slope,
                         double ppScale, double bestAccuracy, double[] sortedPp) {
        this.comfortFloor = comfortFloor;
        this.typical = typical;
        this.peak = peak;
        this.intercept = intercept;
        this.slope = slope;
        this.ppScale = ppScale;
        this.bestAccuracy = bestAccuracy;
        this.sortedPp = sortedPp;
    }

    /**
     * Builds the profile from the player's ranked scores (any order).
     *
     * @param mapsByKey the platform's ranked maps, used to calibrate BeatLeader pp against the real scores
     */
    public static SkillProfile of(List<Score> scores, Map<String, RankedMap> mapsByKey) {
        List<Score> byPp = new ArrayList<>(scores);
        byPp.sort(Comparator.comparingDouble(Score::pp).reversed());

        double[] topStars = byPp.stream().limit(TOP_PLAYS).mapToDouble(Score::stars).filter(s -> s > 0).toArray();
        double floor = percentile(topStars, 0.25);
        double typical = percentile(topStars, 0.5);
        double peak = topStars.length == 0 ? 0 : Arrays.stream(topStars).max().orElse(0);

        // accuracy = intercept + slope × stars, least squares over the top plays
        List<Score> model = byPp.stream().limit(MODEL_PLAYS)
                .filter(s -> s.stars() > 0 && s.accuracy() > 0.5 && s.accuracy() <= 1).toList();
        double intercept;
        double slope = 0;
        if (model.isEmpty()) {
            intercept = 0.9;
        } else {
            double mx = model.stream().mapToDouble(Score::stars).average().orElse(0);
            double my = model.stream().mapToDouble(Score::accuracy).average().orElse(0.9);
            double sxx = 0;
            double sxy = 0;
            for (Score s : model) {
                sxx += (s.stars() - mx) * (s.stars() - mx);
                sxy += (s.stars() - mx) * (s.accuracy() - my);
            }
            if (model.size() >= 10 && sxx > 1e-6) slope = sxy / sxx;
            slope = Math.max(-0.05, Math.min(0, slope)); // harder never means better accuracy
            intercept = my - slope * mx;
        }

        // the line is only trusted up to the best accuracy actually reached: far below the player's
        // usual stars it would promise accuracies they never get
        double best = model.stream().mapToDouble(Score::accuracy).max().orElse(0.995);

        double[] pp = scores.stream().mapToDouble(Score::pp).toArray();
        return new SkillProfile(floor, typical, peak, intercept, slope,
                calibrate(byPp, mapsByKey), best, PpCalculator.sortDescending(pp));
    }

    /**
     * The calculated BeatLeader pp can be a few percent off the live site; the median ratio of
     * real to calculated pp over the player's own plays (without modifiers) corrects that.
     * Always 1 for ScoreSaber, whose curve matches exactly.
     */
    private static double calibrate(List<Score> byPp, Map<String, RankedMap> mapsByKey) {
        List<Double> ratios = new ArrayList<>();
        for (Score s : byPp) {
            if (ratios.size() >= 100) break;
            RankedMap map = mapsByKey.get(s.mapKey());
            if (map == null || map.platform() != Platform.BEATLEADER || !s.modifiers().isEmpty()) continue;
            double calculated = PpCalculator.pp(map, s.accuracy());
            if (calculated > 0) ratios.add(s.pp() / calculated);
        }
        if (ratios.size() < 5) return 1;
        double median = percentile(ratios.stream().mapToDouble(Double::doubleValue).toArray(), 0.5);
        return Math.max(0.8, Math.min(1.2, median));
    }

    /** Value below which the given fraction of the values lies (linear interpolation); 0 if empty. */
    static double percentile(double[] values, double fraction) {
        if (values.length == 0) return 0;
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        double pos = fraction * (sorted.length - 1);
        int lo = (int) Math.floor(pos);
        int hi = Math.min(sorted.length - 1, lo + 1);
        return sorted[lo] + (pos - lo) * (sorted[hi] - sorted[lo]);
    }

    // ---------------------------------------------------------------- queries

    public double comfortFloor() { return comfortFloor; }

    public double typicalStars() { return typical; }

    public double peakStars() { return peak; }

    public boolean hasScores() { return sortedPp.length > 0; }

    /** How many ranked scores the profile was built from. */
    public int scoreCount() { return sortedPp.length; }

    /**
     * Expected accuracy (0..1) on a map with these stars: the line through the top plays, never
     * above the best accuracy among them.
     */
    public double expectedAccuracy(double stars) {
        return Math.max(0.6, Math.min(Math.min(0.995, bestAccuracy), intercept + slope * stars));
    }

    /** Expected pp on the map at the expected accuracy, calibrated to the live site. NaN if unknown. */
    public double expectedPp(RankedMap map) {
        double pp = PpCalculator.pp(map, expectedAccuracy(map.stars()));
        return map.platform() == Platform.BEATLEADER ? pp * ppScale : pp;
    }

    /** pp at the given accuracy on the map, calibrated like {@link #expectedPp}. */
    public double ppAt(RankedMap map, double accuracy) {
        double pp = PpCalculator.pp(map, accuracy);
        return map.platform() == Platform.BEATLEADER ? pp * ppScale : pp;
    }

    /** How much the player's total pp grows when a score worth newPp replaces oldPp (0 if unplayed). */
    public double gain(double oldPp, double newPp) {
        return PpCalculator.gain(sortedPp, oldPp, newPp);
    }

    /** The weighted pp of the player's current scores. */
    public double totalPp() {
        return PpCalculator.weightedTotal(sortedPp);
    }
}
