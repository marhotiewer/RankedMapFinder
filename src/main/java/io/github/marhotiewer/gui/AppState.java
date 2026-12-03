package io.github.marhotiewer.gui;

import io.github.marhotiewer.Category;
import io.github.marhotiewer.MapFinder;
import io.github.marhotiewer.SkillProfile;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Everything the pages show: the loaded player with their picks, what the lists are narrowed down
 * to, the hidden maps and the running job. Lives on the Swing thread: read and change it only there.
 * Every change notifies the listeners with what changed, so pages refresh only what they need.
 */
final class AppState {

    enum Change { RESULT, FILTER, HIDDEN, JOB, QUEUE }

    @FunctionalInterface
    interface Listener {
        void changed(Change change);
    }

    /**
     * The running job, for the status bar.
     *
     * @param total 0 while the amount of work is not known yet
     */
    record Job(String title, String detail, int done, int total) {
        boolean indeterminate() {
            return total <= 0;
        }
    }

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private MapFinder.Result result;
    private Job job;

    private double minStars = Double.NaN;
    private double maxStars = Double.NaN;
    private boolean unplayedOnly;
    private boolean showHidden;
    private String search = "";
    private int style;
    private Set<String> hidden = Set.of();
    private List<String> queue = List.of();

    void addListener(Listener l) {
        listeners.add(l);
    }

    private void fire(Change c) {
        for (Listener l : listeners) l.changed(c);
    }

    // ---------------------------------------------------------------- the player and their picks

    /** The last loaded player and picks, or null before the first load. */
    MapFinder.Result result() {
        return result;
    }

    boolean hasResult() {
        return result != null;
    }

    void setResult(MapFinder.Result r) {
        result = r;
        fire(Change.RESULT);
    }

    // ---------------------------------------------------------------- filter

    /**
     * Sets what the lists are narrowed down to. A NaN star bound means the player's default
     * (see {@link Category.Filter#defaults}).
     */
    void setFilter(double minStars, double maxStars, boolean unplayedOnly, boolean showHidden, String search) {
        String s = search == null ? "" : search;
        if (same(this.minStars, minStars) && same(this.maxStars, maxStars) && this.unplayedOnly == unplayedOnly
                && this.showHidden == showHidden && this.search.equals(s)) return;
        this.minStars = minStars;
        this.maxStars = maxStars;
        this.unplayedOnly = unplayedOnly;
        this.showHidden = showHidden;
        this.search = s;
        fire(Change.FILTER);
    }

    private static boolean same(double a, double b) {
        return Double.compare(a, b) == 0;
    }

    double minStarsSetting() {
        return minStars;
    }

    double maxStarsSetting() {
        return maxStars;
    }

    boolean unplayedOnly() {
        return unplayedOnly;
    }

    boolean showHidden() {
        return showHidden;
    }

    String search() {
        return search;
    }

    /** The filter for the lists, with the player's default star range where none is set. */
    Category.Filter filter() {
        SkillProfile skill = result == null ? null : result.skill();
        double min = !Double.isNaN(minStars) ? minStars : skill != null ? Category.Filter.defaultMinStars(skill) : 0;
        double max = !Double.isNaN(maxStars) ? maxStars : skill != null ? Category.Filter.defaultMaxStars(skill) : 99;
        return new Category.Filter(min, max, unplayedOnly, showHidden, hidden, search, style);
    }

    /** Only maps of these styles (RankedMap.STYLE_ flags), 0 for all. */
    int style() {
        return style;
    }

    void setStyle(int style) {
        if (this.style == style) return;
        this.style = style;
        fire(Change.FILTER);
    }

    // ---------------------------------------------------------------- the queue

    /** Map keys queued to play next, in order. */
    List<String> queue() {
        return queue;
    }

    boolean isQueued(String mapKey) {
        return queue.contains(mapKey);
    }

    void setQueue(List<String> keys) {
        queue = List.copyOf(new java.util.LinkedHashSet<>(keys));
        fire(Change.QUEUE);
    }

    /** The pick of a map key in the loaded result, or null. */
    MapFinder.Pick pick(String mapKey) {
        if (result == null) return null;
        if (picksByKey == null || picksFor != result) {
            java.util.Map<String, MapFinder.Pick> m = new java.util.HashMap<>();
            for (MapFinder.Pick p : result.picks()) m.put(p.map().mapKey(), p);
            picksByKey = m;
            picksFor = result;
        }
        return picksByKey.get(mapKey);
    }

    private java.util.Map<String, MapFinder.Pick> picksByKey;
    private MapFinder.Result picksFor;

    // ---------------------------------------------------------------- hidden maps

    Set<String> hidden() {
        return hidden;
    }

    boolean isHidden(String mapKey) {
        return hidden.contains(mapKey);
    }

    void setHidden(Set<String> keys) {
        hidden = Set.copyOf(keys);
        fire(Change.HIDDEN);
    }

    /** Hides or shows the maps again; returns the new set. */
    Set<String> toggleHidden(java.util.Collection<String> keys, boolean hide) {
        Set<String> next = new LinkedHashSet<>(hidden);
        if (hide) next.addAll(keys);
        else next.removeAll(keys);
        setHidden(next);
        return hidden;
    }

    // ---------------------------------------------------------------- job

    Job job() {
        return job;
    }

    boolean busy() {
        return job != null;
    }

    void setJob(Job j) {
        job = j;
        fire(Change.JOB);
    }
}
