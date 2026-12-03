package io.github.marhotiewer;

import io.github.marhotiewer.MapFinder.Pick;
import io.github.marhotiewer.MapFinder.Result;
import io.github.marhotiewer.MapFinder.RivalScore;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The lists of suggestions: which picks each one shows, in what order, and why.
 *
 * Every list only shows maps inside the {@link Filter}'s star range (by default from the
 * player's comfort floor to a bit above their hardest top play), so nothing is much slower
 * than what they are used to.
 */
public enum Category {
    TOP_PICKS("Top picks", "The best mix of pp to gain, rivals to beat, tech and well-liked maps"),
    RIVALS("Rival maps", "Maps the players ranked just above you have better scores on"),
    TECH("Tech", "The most technical maps (BeatLeader tech rating) in your range"),
    CHALLENGE("Challenge", "Harder than what you usually play, up to a bit past your best"),
    IMPROVE("Improve", "Maps you have played where a better score should be within reach"),
    FAN_FAVOURITES("Fan favourites", "The best voted maps in your range"),
    ALL("All", "Every ranked map in your range");

    /** How many picks the Top picks list keeps. */
    private static final int TOP_PICKS_SIZE = 75;
    private static final DateTimeFormatter MONTH_YEAR =
            DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH).withZone(ZoneId.systemDefault());

    private final String displayName;
    private final String description;

    Category(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String displayName() {
        return displayName;
    }

    public String description() {
        return description;
    }

    /** Parses a name like "tech", "top-picks" or "TOP_PICKS"; null if unknown. */
    public static Category parse(String text) {
        String normalized = text.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        for (Category c : values()) {
            if (c.name().equals(normalized) || c.name().replace("_", "").equals(normalized.replace("_", ""))) return c;
        }
        return switch (normalized) {
            case "TOP", "BEST" -> TOP_PICKS;
            case "FUN", "FAVOURITES", "FAVORITES", "LIKED" -> FAN_FAVOURITES;
            default -> null;
        };
    }

    @Override
    public String toString() {
        return displayName;
    }

    /**
     * What the user narrowed the lists down to.
     *
     * @param hidden     map keys the user hid ("played it already")
     * @param search     text to look for in name, artist and mapper; "" for all
     * @param style      only maps with one of these BeatLeader styles ({@link RankedMap#STYLE_ACC} and
     *                   friends); 0 for all maps
     */
    public record Filter(double minStars, double maxStars, boolean unplayedOnly, boolean showHidden,
                         Set<String> hidden, String search, int style) {

        public Filter(double minStars, double maxStars, boolean unplayedOnly, boolean showHidden,
                      Set<String> hidden, String search) {
            this(minStars, maxStars, unplayedOnly, showHidden, hidden, search, 0);
        }

        /** The default range: comfort floor to one star past the hardest top play. */
        public static Filter defaults(SkillProfile skill) {
            return new Filter(defaultMinStars(skill), defaultMaxStars(skill), false, false, Set.of(), "");
        }

        public static double defaultMinStars(SkillProfile skill) {
            return Math.floor(skill.comfortFloor() * 10) / 10;
        }

        public static double defaultMaxStars(SkillProfile skill) {
            return Math.ceil((skill.peakStars() + 1.0) * 10) / 10;
        }

        public boolean accepts(Pick p) {
            RankedMap m = p.map();
            if (m.stars() < minStars || m.stars() > maxStars) return false;
            if (unplayedOnly && p.played()) return false;
            if (!showHidden && hidden.contains(m.mapKey())) return false;
            if (style != 0 && (m.styleFlags() & style) == 0) return false;
            if (!search.isBlank()) {
                String needle = search.trim().toLowerCase(Locale.ROOT);
                String haystack = (m.fullName() + " " + m.artist() + " " + m.mapper() + " " + m.key()).toLowerCase(Locale.ROOT);
                return haystack.contains(needle);
            }
            return true;
        }
    }

    // ---------------------------------------------------------------- selection

    /** The picks of this list, in the order to show them. */
    public List<Pick> select(Result result, Filter filter) {
        List<Pick> pool = result.picks().stream().filter(filter::accepts).toList();
        Predicate<Pick> worthPlaying = p -> !p.played() || p.gain() > 0 || !p.rivals().isEmpty();

        List<Pick> list = new ArrayList<>(switch (this) {
            case TOP_PICKS -> pool.stream().filter(p -> p.gain() > 0 || !p.rivals().isEmpty()).toList();
            case RIVALS -> pool.stream().filter(p -> !p.rivals().isEmpty()).toList();
            case TECH -> pool.stream().filter(p -> !Double.isNaN(p.map().techRating())).filter(worthPlaying).toList();
            case CHALLENGE -> pool.stream()
                    .filter(p -> p.map().stars() >= result.skill().typicalStars()).filter(worthPlaying).toList();
            case IMPROVE -> pool.stream().filter(p -> p.played() && p.gain() > 0).toList();
            case FAN_FAVOURITES -> pool.stream()
                    .filter(p -> !Double.isNaN(p.map().voteScore())).filter(worthPlaying).toList();
            case ALL -> pool;
        });

        Comparator<Pick> byGain = Comparator.comparingDouble(Pick::gain).reversed();
        switch (this) {
            case TOP_PICKS -> {
                Map<Pick, Double> score = topPickScores(list);
                list.sort(Comparator.comparingDouble((Pick p) -> score.get(p)).reversed());
                if (list.size() > TOP_PICKS_SIZE) list = new ArrayList<>(list.subList(0, TOP_PICKS_SIZE));
            }
            case RIVALS -> list.sort(Comparator.comparingInt((Pick p) -> p.rivals().size()).reversed()
                    .thenComparing(Comparator.comparingDouble(Pick::rivalGain).reversed()));
            case TECH -> list.sort(Comparator.comparingDouble((Pick p) -> p.map().techRating()).reversed());
            case CHALLENGE -> list.sort(Comparator.comparingDouble((Pick p) -> p.map().stars()).reversed());
            case IMPROVE, ALL -> list.sort(byGain.thenComparing(Comparator.comparingDouble((Pick p) -> p.map().stars()).reversed()));
            case FAN_FAVOURITES -> list.sort(Comparator.comparingDouble((Pick p) -> p.map().voteScore()).reversed());
        }
        return list;
    }

    /**
     * Mix for Top picks, each part 0..1: where the pp gain ranks among the candidates (most
     * weight), how many rivals beat you there, how technical and how well liked the map is.
     */
    private static Map<Pick, Double> topPickScores(List<Pick> picks) {
        double[] gains = picks.stream().mapToDouble(p -> Math.max(p.gain(), p.rivalGain())).sorted().toArray();
        double[] techs = picks.stream().mapToDouble(p -> p.map().techRating()).filter(t -> !Double.isNaN(t)).sorted().toArray();
        Map<Pick, Double> scores = new IdentityHashMap<>();
        for (Pick p : picks) {
            double gain = rankOf(gains, Math.max(p.gain(), p.rivalGain()));
            double rivals = Math.min(1, p.rivals().size() / 3.0);
            double tech = Double.isNaN(p.map().techRating()) ? 0.3 : rankOf(techs, p.map().techRating());
            double votes = Double.isNaN(p.map().voteScore()) ? 0.5 : p.map().voteScore();
            scores.put(p, 0.5 * gain + 0.25 * rivals + 0.1 * tech + 0.15 * votes);
        }
        return scores;
    }

    /** Fraction of the sorted values below the value, 0..1. */
    private static double rankOf(double[] sorted, double value) {
        if (sorted.length <= 1) return 1;
        int i = Arrays.binarySearch(sorted, value);
        if (i < 0) i = -i - 1;
        return (double) i / (sorted.length - 1);
    }

    // ---------------------------------------------------------------- reasons

    /** One line on why this map is in this list; the list's own reason first. */
    public String reason(Pick p, Result result) {
        List<String> parts = new ArrayList<>();
        reasons(p, result, parts);
        return String.join("  ·  ", parts);
    }

    /**
     * The list's own reason, then the rivals, then whatever else explains the map. The pp gain
     * and expected accuracy have their own columns, so they are only mentioned when nothing
     * else applies.
     */
    private void reasons(Pick p, Result result, List<String> parts) {
        switch (this) {
            case RIVALS -> add(parts, rivalReason(p, result));
            case TECH -> add(parts, techReason(p));
            case CHALLENGE -> add(parts, challengeReason(p, result.skill()));
            case IMPROVE -> add(parts, improveReason(p));
            case FAN_FAVOURITES -> add(parts, voteReason(p));
            case TOP_PICKS, ALL -> { }
        }
        add(parts, rivalReason(p, result));
        add(parts, p.played() ? improveReason(p) : techReason(p));
        if (parts.isEmpty()) add(parts, gainReason(p, result));
    }

    private static void add(List<String> parts, String part) {
        if (part != null && !part.isEmpty() && parts.size() < 2 && !parts.contains(part)) parts.add(part);
    }

    private static String gainReason(Pick p, Result result) {
        if (p.gain() < 0.05) return null;
        return String.format(Locale.ROOT, "+%.1f pp at %s", p.gain(), percent(p.expectedAcc()))
                + passes(p.gain(), result);
    }

    private static String rivalReason(Pick p, Result result) {
        RivalScore best = p.bestRival();
        if (best == null) return null;
        // how many rivals beat you here has its own column, so only the best one is named
        String gain = p.rivalGain() >= 0.05
                ? String.format(Locale.ROOT, ": +%.1f pp", p.rivalGain()) + passes(p.rivalGain(), result) : "";
        return "Match " + best.rival().name() + "'s " + percent(best.score().accuracy()) + gain;
    }

    /**
     * ", passes 3 rivals": how many of the loaded rivals a pp gain would overtake; "" for none.
     * Only the players that were loaded count, so this is a lower bound.
     */
    static String passes(double gain, Result result) {
        long passed = rivalsPassed(gain, result);
        if (passed == 0) return "";
        return passed == 1 ? ", passes 1 rival" : ", passes " + passed + " rivals";
    }

    /** How many of the loaded rivals a pp gain would overtake. */
    public static long rivalsPassed(double gain, Result result) {
        double now = result.player().pp();
        return result.rivals().stream().filter(r -> r.pp() > now && r.pp() < now + gain).count();
    }

    private static String techReason(Pick p) {
        double tech = p.map().techRating();
        if (Double.isNaN(tech)) return null;
        // the style adds something only when the map is not (just) tagged as tech
        String style = p.map().styleLabel().replace("Tech / ", "").replace(" / Tech", "").replace("Tech", "");
        return String.format(Locale.ROOT, "Tech %.1f", tech) + (style.isEmpty() ? "" : ", " + style.toLowerCase(Locale.ROOT) + " map");
    }

    private static String challengeReason(Pick p, SkillProfile skill) {
        double above = p.map().stars() - skill.typicalStars();
        if (p.map().stars() > skill.peakStars()) {
            return String.format(Locale.ROOT, "%.1f★ past your hardest top play", p.map().stars() - skill.peakStars());
        }
        return String.format(Locale.ROOT, "%.1f★ above your usual", above);
    }

    private static String improveReason(Pick p) {
        if (!p.played()) return null;
        Instant when = p.myScore().timeSet();
        return "Your " + percent(p.myScore().accuracy()) + (when != null ? " from " + MONTH_YEAR.format(when) : "");
    }

    private static String voteReason(Pick p) {
        RankedMap m = p.map();
        int votes = m.upVotes() + m.downVotes();
        if (votes == 0) return null;
        return String.format(Locale.ROOT, "%d%% liked (%d votes)", Math.round(100.0 * m.upVotes() / votes), votes);
    }

    static String percent(double accuracy) {
        return Double.isNaN(accuracy) ? "–" : String.format(Locale.ROOT, "%.2f%%", accuracy * 100);
    }
}
