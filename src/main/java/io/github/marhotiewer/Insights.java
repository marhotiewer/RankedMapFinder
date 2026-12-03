package io.github.marhotiewer;

import io.github.marhotiewer.MapFinder.Pick;
import io.github.marhotiewer.MapFinder.Result;
import io.github.marhotiewer.PlayerApi.Score;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/**
 * What a player's scores say beyond the suggestions, for the Stats page: which map styles they
 * do better or worse on than usual, how much they played lately, and at which stars the pp is.
 */
public final class Insights {

    /**
     * How the player does on one kind of map compared to what the accuracy model expects.
     *
     * @param flag       {@link RankedMap#STYLE_ACC} and friends
     * @param plays      ranked scores on maps of this style
     * @param difference average of (accuracy − expected accuracy): above 0 means better than usual
     */
    public record StyleStat(String label, int flag, int plays, double difference) { }

    /** One week of play: ranked scores set (new or improved) in the week starting on Monday. */
    public record Week(LocalDate monday, int scores, double pp) { }

    /**
     * Maps around one star rating.
     *
     * @param bestGain   the most a single map there adds at the expected accuracy
     * @param totalGain  what all of them add, each as if it were the only new score
     * @param withGain   how many have something to gain
     */
    public record StarBand(double fromStars, double toStars, int maps, int withGain, double bestGain, double totalGain) { }

    private static final int[] STYLES = {RankedMap.STYLE_ACC, RankedMap.STYLE_TECH, RankedMap.STYLE_MIDSPEED, RankedMap.STYLE_SPEED};
    private static final String[] STYLE_LABELS = {"Acc", "Tech", "Midspeed", "Speed"};

    private Insights() {
    }

    /** The label of one style flag, e.g. "Tech". */
    public static String styleLabel(int flag) {
        for (int i = 0; i < STYLES.length; i++) if (STYLES[i] == flag) return STYLE_LABELS[i];
        return "";
    }

    /**
     * Per map style: how much better or worse than expected the player's scores are. Styles with
     * fewer than {@code minPlays} scores are left out.
     */
    public static List<StyleStat> styles(Result result, int minPlays) {
        double[] sum = new double[STYLES.length];
        int[] count = new int[STYLES.length];
        for (Pick p : result.picks()) {
            if (!p.played() || p.map().styleFlags() == 0) continue;
            double acc = p.myScore().accuracy();
            if (Double.isNaN(acc) || acc <= 0.5) continue;
            double diff = acc - result.skill().expectedAccuracy(p.map().stars());
            for (int i = 0; i < STYLES.length; i++) {
                if ((p.map().styleFlags() & STYLES[i]) != 0) {
                    sum[i] += diff;
                    count[i]++;
                }
            }
        }
        List<StyleStat> stats = new ArrayList<>();
        for (int i = 0; i < STYLES.length; i++) {
            if (count[i] >= minPlays) stats.add(new StyleStat(STYLE_LABELS[i], STYLES[i], count[i], sum[i] / count[i]));
        }
        return stats;
    }

    /** Ranked scores set per week, the last {@code weeks} weeks up to and including this one, oldest first. */
    public static List<Week> activity(List<Score> scores, int weeks, LocalDate today, ZoneId zone) {
        LocalDate thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate first = thisMonday.minusWeeks(weeks - 1L);
        int[] counts = new int[weeks];
        double[] pp = new double[weeks];
        for (Score s : scores) {
            Instant t = s.timeSet();
            if (t == null) continue;
            LocalDate day = t.atZone(zone).toLocalDate();
            long week = ChronoUnit.WEEKS.between(first, day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)));
            if (day.isBefore(first) || week < 0 || week >= weeks) continue;
            counts[(int) week]++;
            pp[(int) week] += s.pp();
        }
        List<Week> result = new ArrayList<>();
        for (int i = 0; i < weeks; i++) result.add(new Week(first.plusWeeks(i), counts[i], pp[i]));
        return result;
    }

    /** The picks in bands of {@code width} stars from {@code from} to {@code to}. */
    public static List<StarBand> starBands(List<Pick> picks, double from, double to, double width) {
        int n = Math.max(1, (int) Math.ceil((to - from) / width - 1e-9));
        int[] maps = new int[n];
        int[] withGain = new int[n];
        double[] best = new double[n];
        double[] total = new double[n];
        for (Pick p : picks) {
            double s = p.map().stars();
            if (s < from || s > to) continue;
            int b = Math.min(n - 1, (int) Math.floor((s - from) / width));
            maps[b]++;
            if (p.gain() > 0) {
                withGain[b]++;
                best[b] = Math.max(best[b], p.gain());
                total[b] += p.gain();
            }
        }
        List<StarBand> bands = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            bands.add(new StarBand(from + i * width, Math.min(to, from + (i + 1) * width), maps[i], withGain[i], best[i], total[i]));
        }
        return bands;
    }
}
