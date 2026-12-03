package io.github.marhotiewer;

import io.github.marhotiewer.MapFinder.Pick;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * The shortest list of maps that gains a given amount of pp, playing each at the expected
 * accuracy: "play these three maps to pass the next rival".
 *
 * Scores are weighted by their place in the player's list, so the gain of one map depends on
 * the maps played before it. The planner therefore picks one map at a time: the one that gains
 * the most on top of the maps already planned, or, once a single map is enough for what is left,
 * the easiest map that is enough. Greedy, but on real profiles it is within a map of the best
 * possible plan and runs in milliseconds.
 */
public final class ClimbPlanner {

    /**
     * One map of the plan.
     *
     * @param gain  what this map adds after the maps before it
     * @param total the pp gained by the plan up to and including this map
     */
    public record Step(Pick pick, double gain, double total) { }

    /**
     * @param reached whether the steps gain at least the target (false: the best that could be done)
     */
    public record Plan(double target, List<Step> steps, boolean reached) {
        public double gained() {
            return steps.isEmpty() ? 0 : steps.getLast().total();
        }
    }

    private static final int CANDIDATES = 400;

    private ClimbPlanner() {
    }

    /**
     * Plans which maps to play to gain {@code target} pp.
     *
     * @param ppList     the player's current pp per score, highest first ({@link SkillProfile#ppList()})
     * @param candidates the maps to choose from (e.g. the picks in the star range that are not hidden)
     * @param maxSteps   give up after this many maps
     */
    public static Plan plan(double[] ppList, Collection<Pick> candidates, double target, int maxSteps) {
        double[] list = PpCalculator.sortDescending(ppList);
        List<Pick> left = new ArrayList<>();
        for (Pick p : candidates) if (p.gain() > 0 && !Double.isNaN(p.expectedPp())) left.add(p);
        // a map's gain only shrinks as better scores are added, so the best plans come from the
        // maps that gain the most on their own
        left.sort(java.util.Comparator.comparingDouble(Pick::gain).reversed());
        if (left.size() > CANDIDATES) left = new ArrayList<>(left.subList(0, CANDIDATES));

        List<Step> steps = new ArrayList<>();
        double total = 0;
        while (total < target && steps.size() < maxSteps && !left.isEmpty()) {
            Pick best = null;
            double bestGain = 0;
            Pick easiest = null;     // the lowest stars among the maps that finish the plan alone
            double easiestGain = 0;
            double needed = target - total;
            for (Pick p : left) {
                double old = p.played() ? p.myScore().pp() : 0;
                double g = PpCalculator.gain(list, old, p.expectedPp());
                if (g > bestGain) {
                    bestGain = g;
                    best = p;
                }
                if (g >= needed && (easiest == null || p.map().stars() < easiest.map().stars()
                        || p.map().stars() == easiest.map().stars() && g > easiestGain)) {
                    easiest = p;
                    easiestGain = g;
                }
            }
            if (easiest != null) {
                best = easiest;
                bestGain = easiestGain;
            }
            if (best == null || bestGain < 0.01) break;
            left.remove(best);
            list = replace(list, best.played() ? best.myScore().pp() : 0, best.expectedPp());
            total += bestGain;
            steps.add(new Step(best, bestGain, total));
        }
        return new Plan(target, List.copyOf(steps), total >= target);
    }

    /**
     * What playing all these maps at the expected accuracy adds together. Less than the sum of
     * their own gains: each new score pushes the others down the weighted list.
     */
    public static double combinedGain(double[] ppList, Collection<Pick> picks) {
        double[] list = PpCalculator.sortDescending(ppList);
        double before = PpCalculator.weightedTotal(list);
        for (Pick p : picks) {
            double old = p.played() ? p.myScore().pp() : 0;
            if (Double.isNaN(p.expectedPp()) || !(p.expectedPp() > old)) continue;
            list = replace(list, old, p.expectedPp());
        }
        return Math.max(0, PpCalculator.weightedTotal(list) - before);
    }

    /** The list with oldPp (if above 0) replaced by newPp, still sorted. */
    static double[] replace(double[] sortedDescending, double oldPp, double newPp) {
        List<Double> values = new ArrayList<>(sortedDescending.length + 1);
        boolean removed = oldPp <= 0;
        for (double v : sortedDescending) {
            if (!removed && v == oldPp) {
                removed = true;
                continue;
            }
            values.add(v);
        }
        values.add(newPp);
        double[] result = values.stream().mapToDouble(Double::doubleValue).toArray();
        Arrays.sort(result);
        for (int i = 0, j = result.length - 1; i < j; i++, j--) {
            double t = result[i];
            result[i] = result[j];
            result[j] = t;
        }
        return result;
    }
}
