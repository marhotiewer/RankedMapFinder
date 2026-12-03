package io.github.marhotiewer;

import io.github.marhotiewer.PlayerApi.Player;
import io.github.marhotiewer.PlayerApi.Score;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Loads everything needed to suggest maps to one player and turns it into one {@link Pick}
 * per ranked difficulty:
 * <ol>
 *   <li>the player's profile and all their ranked scores,</li>
 *   <li>every ranked map of the platform (kept for {@value #RANKED_LIST_HOURS} hours, so
 *       refreshing after a play only reloads the scores),</li>
 *   <li>the players ranked just above them, globally and in their country, with their top plays.</li>
 * </ol>
 * Which picks to show and in what order is up to {@link Category}.
 *
 * Callbacks run on the calling thread; interrupting it cancels with an InterruptedException.
 */
public final class MapFinder implements AutoCloseable {

    public static final int STEPS = 3;
    private static final int RANKED_LIST_HOURS = 6;
    private static final int RIVAL_TOP_PLAYS = 200;
    private static final int HISTORY_DAYS = 90;

    /**
     * What to load. Rival counts may be 0.
     *
     * @param refreshRankedList fetch the ranked list again even if the saved one is still fresh
     */
    public record Request(Platform platform, String playerId, int globalRivals, int countryRivals,
                          boolean refreshRankedList) { }

    /** Receives progress; every method has a default, so implement only what you show. */
    public interface ProgressListener {
        default void onStep(int number, String description) { }

        default void onProgress(int done, int total) { }

        default void onRateLimited(String host, int secondsLeft) { }
    }

    /** A player ranked above you and their score on one map. */
    public record RivalScore(Player rival, boolean sameCountry, Score score) { }

    /**
     * One ranked difficulty and everything known about it for this player.
     *
     * @param myScore      the player's score on it, or null if unplayed
     * @param expectedAcc  the accuracy the player can be expected to get (0..1)
     * @param expectedPp   the pp at that accuracy (NaN if unknown)
     * @param gain         how much the player's total grows with that score (0 if not better)
     * @param rivals       scores of the rivals on this map that beat the player's, highest pp first
     * @param rivalGain    how much the total grows by matching the best rival's score
     */
    public record Pick(RankedMap map, Score myScore, double expectedAcc, double expectedPp, double gain,
                       List<RivalScore> rivals, double rivalGain) {
        public boolean played() {
            return myScore != null;
        }

        public RivalScore bestRival() {
            return rivals.isEmpty() ? null : rivals.getFirst();
        }
    }

    /**
     * Everything one {@link #find} call loaded.
     *
     * @param scores       all the player's ranked scores, highest pp first
     * @param history      the player's rank (and on BeatLeader pp) per day, oldest first; may be empty
     * @param rankedListAt when the ranked list was fetched (it may come from the disk cache)
     */
    public record Result(Request request, Player player, SkillProfile skill, List<Player> rivals,
                         List<Pick> picks, List<Score> scores, List<PlayerApi.HistoryPoint> history,
                         Instant loadedAt, Instant rankedListAt) { }

    private final ApiClient api = new ApiClient();
    private final PlayerApi players = new PlayerApi(api);
    private final RankedMapList rankedMaps = new RankedMapList(api);
    private final Map<Platform, RankedListCache.Snapshot> cache = new EnumMap<>(Platform.class);

    /** Loads the player, the ranked maps and the rivals, and builds a pick per ranked difficulty. */
    public Result find(Request request, ProgressListener listener) throws IOException, InterruptedException {
        ProgressListener progress = listener != null ? listener : new ProgressListener() { };
        api.setRateLimitListener((host, seconds) -> safe(() -> progress.onRateLimited(host, seconds)));
        ApiClient.ProgressListener pages = (done, total) -> safe(() -> progress.onProgress(done, total));

        // 1) the player
        safe(() -> progress.onStep(1, "Loading the profile and ranked scores"));
        Player player = players.player(request.platform(), request.playerId());
        safe(() -> progress.onStep(1, "Loading " + player.name() + "'s ranked scores"));
        List<Score> scores = players.rankedScores(player, 0, pages);
        List<PlayerApi.HistoryPoint> history;
        try {
            history = players.history(player, HISTORY_DAYS);
        } catch (IOException e) {
            history = List.of(); // only for the graphs
        }

        // 2) the ranked maps
        safe(() -> progress.onStep(2, "Fetching the " + request.platform().displayName() + " ranked maps"));
        RankedListCache.Snapshot list = rankedList(request.platform(), request.refreshRankedList(), progress, pages);
        List<RankedMap> maps = list.maps();
        Map<String, RankedMap> byKey = new HashMap<>();
        for (RankedMap m : maps) byKey.put(m.mapKey(), m);
        SkillProfile skill = SkillProfile.of(scores, byKey);

        // 3) the rivals
        safe(() -> progress.onStep(3, "Looking at the players ranked above " + player.name()));
        List<Player> rivals = rivals(player, request);
        Map<Player, List<Score>> rivalScores = rivalScores(rivals, pages);

        List<Pick> picks = buildPicks(maps, player, scores, skill, rivalScores);
        return new Result(request, player, skill, rivals, picks, List.copyOf(scores), List.copyOf(history),
                Instant.now(), list.fetchedAt());
    }

    /** Players whose name contains the text on the platform, best ranked first; see {@link PlayerApi#search}. */
    public List<Player> search(Platform platform, String name) throws IOException, InterruptedException {
        return players.search(platform, name);
    }


    @Override
    public void close() {
        api.close();
    }

    // ---------------------------------------------------------------- loading

    /**
     * The platform's ranked list: from memory or the disk cache while it is younger than
     * {@value #RANKED_LIST_HOURS} hours, otherwise fetched again and saved. When fetching fails
     * (offline, site down), an older saved list is used rather than failing.
     */
    private RankedListCache.Snapshot rankedList(Platform platform, boolean refresh, ProgressListener progress,
                                                ApiClient.ProgressListener pages)
            throws IOException, InterruptedException {
        RankedListCache.Snapshot saved;
        synchronized (cache) {
            saved = cache.get(platform);
        }
        if (saved == null) saved = RankedListCache.load(AppPaths.rankedListFile(platform), platform).orElse(null);
        if (saved != null && !refresh && saved.fetchedAt().plus(Duration.ofHours(RANKED_LIST_HOURS)).isAfter(Instant.now())) {
            remember(saved);
            return saved;
        }

        List<RankedMap> maps;
        try {
            maps = rankedMaps.fetch(platform, pages);
        } catch (IOException e) {
            if (saved == null) throw e;
            remember(saved);
            return saved; // offline: the older list is better than nothing
        }
        if (platform == Platform.SCORESABER) {
            // BeatLeader's ratings, NJS, style and votes make ScoreSaber maps easier to choose from
            safe(() -> progress.onStep(2, "Fetching the BeatLeader ratings of the ranked maps"));
            try {
                maps = RankedMapList.mergeBeatLeaderData(maps, rankedMaps.fetch(Platform.BEATLEADER, pages));
            } catch (IOException e) {
                // nice to have only: the ScoreSaber maps work without it
            }
        }
        RankedListCache.Snapshot fresh = new RankedListCache.Snapshot(platform, Instant.now(), List.copyOf(maps));
        remember(fresh);
        try {
            RankedListCache.save(AppPaths.rankedListFile(platform), fresh);
        } catch (IOException e) {
            // fetched again next start; nothing else is lost
        }
        return fresh;
    }

    private void remember(RankedListCache.Snapshot snapshot) {
        synchronized (cache) {
            cache.put(snapshot.platform(), snapshot);
        }
    }

    private List<Player> rivals(Player player, Request settings) throws IOException, InterruptedException {
        Map<String, Player> unique = new LinkedHashMap<>();
        for (Player p : players.playersAbove(player, settings.globalRivals(), false)) unique.put(p.id(), p);
        for (Player p : players.playersAbove(player, settings.countryRivals(), true)) unique.putIfAbsent(p.id(), p);
        return new ArrayList<>(unique.values());
    }

    /** The rivals' top plays, all rivals at the same time. */
    private Map<Player, List<Score>> rivalScores(List<Player> rivals, ApiClient.ProgressListener pages)
            throws IOException, InterruptedException {
        Map<Player, List<Score>> result = new LinkedHashMap<>();
        if (rivals.isEmpty()) return result;
        ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
        try {
            Map<Player, Future<List<Score>>> futures = new LinkedHashMap<>();
            for (Player rival : rivals) {
                futures.put(rival, pool.submit(() -> players.rankedScores(rival, RIVAL_TOP_PLAYS, null)));
            }
            int done = 0;
            for (Map.Entry<Player, Future<List<Score>>> e : futures.entrySet()) {
                try {
                    result.put(e.getKey(), e.getValue().get());
                } catch (ExecutionException ex) {
                    if (ex.getCause() instanceof InterruptedException ie) throw ie;
                    // one rival failing to load is not worth failing everything for
                }
                pages.onProgress(++done, rivals.size());
            }
        } finally {
            pool.shutdownNow();
        }
        return result;
    }

    // ---------------------------------------------------------------- picks

    private static List<Pick> buildPicks(List<RankedMap> maps, Player player, List<Score> scores,
                                         SkillProfile skill, Map<Player, List<Score>> rivalScores) {
        Map<String, Score> mine = new HashMap<>();
        for (Score s : scores) mine.merge(s.mapKey(), s, (a, b) -> a.pp() >= b.pp() ? a : b);

        Map<String, List<RivalScore>> byMap = new HashMap<>();
        for (Map.Entry<Player, List<Score>> e : rivalScores.entrySet()) {
            boolean sameCountry = !player.country().isEmpty() && player.country().equals(e.getKey().country());
            for (Score s : e.getValue()) {
                byMap.computeIfAbsent(s.mapKey(), k -> new ArrayList<>()).add(new RivalScore(e.getKey(), sameCountry, s));
            }
        }

        List<Pick> picks = new ArrayList<>(maps.size());
        for (RankedMap map : maps) {
            Score my = mine.get(map.mapKey());
            double myPp = my != null ? my.pp() : 0;
            double expectedAcc = skill.expectedAccuracy(map.stars());
            double expectedPp = expectedPp(skill, map, my, expectedAcc);
            double gain = Double.isNaN(expectedPp) ? 0 : skill.gain(myPp, expectedPp);

            List<RivalScore> ahead = new ArrayList<>();
            for (RivalScore r : byMap.getOrDefault(map.mapKey(), List.of())) {
                if (r.score().pp() > myPp) ahead.add(r);
            }
            ahead.sort(Comparator.comparingDouble((RivalScore r) -> r.score().pp()).reversed());
            // matching the best rival's score is worth exactly the pp they got for it
            double rivalGain = ahead.isEmpty() ? 0 : skill.gain(myPp, ahead.getFirst().score().pp());
            picks.add(new Pick(map, my, expectedAcc, expectedPp, gain, List.copyOf(ahead), rivalGain));
        }
        return picks;
    }

    /**
     * The pp of a score at the expected accuracy. For a map the player already played, it is
     * scaled from their real pp there (pp at the expected accuracy / pp at their accuracy), so
     * the few percent the formula can be off never turn into a "gain" for a score that is
     * already as good as expected. Not better than the current score: the current pp.
     */
    private static double expectedPp(SkillProfile skill, RankedMap map, Score my, double expectedAcc) {
        double expected = skill.expectedPp(map);
        if (my == null || Double.isNaN(expected)) return expected;
        if (!(expectedAcc > my.accuracy())) return my.pp();
        double atMine = skill.ppAt(map, my.accuracy());
        return atMine > 0 ? my.pp() * skill.ppAt(map, expectedAcc) / atMine : expected;
    }

    private static void safe(Runnable callback) {
        try {
            callback.run();
        } catch (RuntimeException ignored) {
            // a misbehaving listener (e.g. a GUI exception) must never break the work
        }
    }
}
