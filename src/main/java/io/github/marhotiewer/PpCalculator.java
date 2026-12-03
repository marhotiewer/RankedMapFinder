package io.github.marhotiewer;

import java.util.Arrays;

/**
 * pp of a score and what a new score adds to a player's total, for both platforms.
 *
 * ScoreSaber: pp = stars × 42.117 × curve(accuracy). BeatLeader: pass, acc and tech pp from the
 * map's three ratings, then "inflated" (the formula of the open source BeatLeader server). The
 * BeatLeader value can differ a few percent from the live site, so {@link SkillProfile} scales
 * it to match the player's real scores.
 *
 * A player's total is the weighted sum of all scores, best first, each worth 0.965× the one
 * before. So a new score counts for less the further down the player's list it lands.
 */
public final class PpCalculator {

    /** Weight of each next score in the total, on both platforms. */
    public static final double WEIGHT = 0.965;

    private static final double SCORESABER_PP_PER_STAR = 42.117208413;

    // accuracy -> multiplier, highest accuracy first
    private static final double[][] SCORESABER_CURVE = {
            {1.0, 5.367394282890631}, {0.9995, 5.019543595874787}, {0.999, 4.715470646416203},
            {0.99825, 4.325027383589547}, {0.9975, 3.996793606763322}, {0.99625, 3.5526145337555373},
            {0.995, 3.2022017597337955}, {0.99375, 2.9190155639254955}, {0.9925, 2.685667856592722},
            {0.99125, 2.4902905794106913}, {0.99, 2.324506282149922}, {0.9875, 2.058947159052738},
            {0.985, 1.8563887693647105}, {0.9825, 1.697536248647543}, {0.98, 1.5702410055532239},
            {0.9775, 1.4664726399289512}, {0.975, 1.3807102743105126}, {0.9725, 1.3090333065057616},
            {0.97, 1.2485807759957321}, {0.965, 1.1552120359501035}, {0.96, 1.0871883573850478},
            {0.955, 1.0388633331418984}, {0.95, 1.0}, {0.94, 0.9417362980580238},
            {0.93, 0.9039994071865736}, {0.92, 0.8728710341448851}, {0.91, 0.8488375988124467},
            {0.9, 0.825756123560842}, {0.875, 0.7816934560296046}, {0.85, 0.7462290664143185},
            {0.825, 0.7150465663454271}, {0.8, 0.6872268862950283}, {0.75, 0.6451808210101443},
            {0.7, 0.6125565959114954}, {0.65, 0.5866010012767576}, {0.6, 0.18223233667439062},
            {0.0, 0.0},
    };

    private static final double[][] BEATLEADER_ACC_CURVE = {
            {1.0, 7.424}, {0.999, 6.241}, {0.9975, 5.158}, {0.995, 4.010}, {0.9925, 3.241},
            {0.99, 2.700}, {0.9875, 2.303}, {0.985, 2.007}, {0.9825, 1.786}, {0.98, 1.618},
            {0.9775, 1.490}, {0.975, 1.392}, {0.9725, 1.315}, {0.97, 1.256}, {0.965, 1.167},
            {0.96, 1.094}, {0.955, 1.039}, {0.95, 1.000}, {0.94, 0.931}, {0.93, 0.867},
            {0.92, 0.813}, {0.91, 0.768}, {0.9, 0.729}, {0.875, 0.650}, {0.85, 0.581},
            {0.825, 0.522}, {0.8, 0.473}, {0.75, 0.404}, {0.7, 0.345}, {0.65, 0.296},
            {0.6, 0.256}, {0.0, 0.0},
    };

    private PpCalculator() {
    }

    /** ScoreSaber pp of a score with this accuracy (0..1) on a map with these stars. */
    public static double scoreSaber(double stars, double accuracy) {
        return stars * SCORESABER_PP_PER_STAR * interpolate(SCORESABER_CURVE, accuracy);
    }

    /** BeatLeader pp of a score with this accuracy (0..1) on a map with these ratings (no modifiers). */
    public static double beatLeader(double accuracy, double accRating, double passRating, double techRating) {
        double passPp = 15.2 * Math.exp(Math.pow(passRating, 1 / 2.62)) - 30;
        if (!Double.isFinite(passPp) || passPp < 0) passPp = 0;
        double accPp = interpolate(BEATLEADER_ACC_CURVE, accuracy) * accRating * 34;
        double techPp = Math.exp(1.9 * accuracy) * 1.08 * techRating;
        double raw = passPp + accPp + techPp;
        return 650 * Math.pow(raw, 1.3) / Math.pow(650, 1.3);
    }

    /** The pp a map gives at this accuracy on its platform, or NaN if the map lacks the ratings. */
    public static double pp(RankedMap map, double accuracy) {
        if (map.platform() == Platform.SCORESABER) return scoreSaber(map.stars(), accuracy);
        if (!map.hasRatings()) return Double.NaN;
        return beatLeader(accuracy, map.accRating(), map.passRating(), map.techRating());
    }

    /** Weighted total of scores sorted from highest to lowest pp. */
    public static double weightedTotal(double[] sortedDescending) {
        double total = 0;
        double weight = 1;
        for (double pp : sortedDescending) {
            total += pp * weight;
            weight *= WEIGHT;
        }
        return total;
    }

    /**
     * How much the weighted total grows when a score of {@code newPp} is set on a map where the
     * player had {@code oldPp} (0 if unplayed). Zero if the new score is not better.
     *
     * @param sortedDescending all the player's pp values, highest first (not changed)
     */
    public static double gain(double[] sortedDescending, double oldPp, double newPp) {
        if (!(newPp > oldPp)) return 0;
        double total = 0;
        double weight = 1;
        boolean inserted = false;
        boolean removed = oldPp <= 0;
        for (double pp : sortedDescending) {
            if (!removed && pp == oldPp) { // the old score is replaced by the new one
                removed = true;
                continue;
            }
            if (!inserted && newPp >= pp) {
                total += newPp * weight;
                weight *= WEIGHT;
                inserted = true;
            }
            total += pp * weight;
            weight *= WEIGHT;
        }
        if (!inserted) total += newPp * weight;
        return Math.max(0, total - weightedTotal(sortedDescending));
    }

    /** Sorted copy, highest first. */
    public static double[] sortDescending(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        for (int i = 0, j = sorted.length - 1; i < j; i++, j--) {
            double t = sorted[i];
            sorted[i] = sorted[j];
            sorted[j] = t;
        }
        return sorted;
    }

    /** Linear interpolation in a curve of {accuracy, multiplier} points, highest accuracy first. */
    private static double interpolate(double[][] curve, double accuracy) {
        if (Double.isNaN(accuracy)) return 0;
        if (accuracy >= curve[0][0]) return curve[0][1];
        for (int i = 1; i < curve.length; i++) {
            if (accuracy >= curve[i][0]) {
                double[] hi = curve[i - 1];
                double[] lo = curve[i];
                double t = (accuracy - lo[0]) / (hi[0] - lo[0]);
                return lo[1] + t * (hi[1] - lo[1]);
            }
        }
        return 0;
    }
}
