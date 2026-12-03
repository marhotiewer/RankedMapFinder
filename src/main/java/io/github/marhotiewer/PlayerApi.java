package io.github.marhotiewer;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Players and their ranked scores on ScoreSaber and BeatLeader: find players by name, a player's
 * profile, their ranked scores (best first), and the players ranked just above them, globally or
 * in their country.
 */
public final class PlayerApi {

    /**
     * A player's ranking on one platform.
     *
     * @param country     two-letter code in upper case, e.g. "NL"
     * @param rankedPlays number of ranked scores, 0 if unknown
     * @param averageAccuracy average ranked accuracy 0..1, 0 if unknown
     */
    public record Player(Platform platform, String id, String name, String country,
                         double pp, int rank, int countryRank, String avatarUrl, int rankedPlays,
                         double averageAccuracy) {
        public String profileUrl() {
            return platform.profileUrl(id);
        }
    }

    /**
     * One ranked score.
     *
     * @param mapKey   {@link RankedMap#mapKey()} of the difficulty
     * @param accuracy 0..1, including modifiers (what the pp is based on)
     * @param timeSet  when the score was set, null if unknown
     */
    public record Score(String mapKey, String leaderboardId, double stars, double accuracy, double pp,
                        Instant timeSet, String modifiers) { }

    /**
     * The player's ranking on one day.
     *
     * @param pp NaN when the platform does not keep it (ScoreSaber keeps only the rank)
     */
    public record HistoryPoint(LocalDate date, int rank, double pp) { }

    private static final String SS_FULL = "https://scoresaber.com/api/player/%s/full";
    private static final String BL_HISTORY = "https://api.beatleader.xyz/player/%s/history?count=%d";
    private static final String SS_PLAYER = "https://scoresaber.com/api/player/%s/basic";
    private static final String SS_SCORES = "https://scoresaber.com/api/player/%s/scores?sort=top&limit=%d&page=%d";
    private static final String SS_PLAYERS = "https://scoresaber.com/api/players?page=%d";
    private static final String SS_SEARCH = "https://scoresaber.com/api/players?search=%s";
    private static final String BL_PLAYER = "https://api.beatleader.xyz/player/%s?stats=true";
    private static final String BL_SCORES =
            "https://api.beatleader.xyz/player/%s/scores?sortBy=pp&order=desc&type=ranked&count=%d&page=%d";
    private static final String BL_PLAYERS = "https://api.beatleader.xyz/players?sortBy=pp&order=desc&count=%d&page=%d";
    private static final String BL_SEARCH = "https://api.beatleader.xyz/players?search=%s&count=20";

    private static final int SCORES_PAGE = 100;
    private static final int PLAYERS_PAGE = 50;
    private static final Pattern PROFILE_LINK = Pattern.compile("/u/([^/?#\\s]+)");

    private final ApiClient api;

    public PlayerApi(ApiClient api) {
        this.api = api;
    }

    /**
     * The player id in a profile link ("https://scoresaber.com/u/7656...", "beatleader.com/u/name"),
     * or the text itself if it is not a link. Returns "" for blank text.
     */
    public static String parsePlayerId(String text) {
        if (text == null) return "";
        String trimmed = text.trim();
        Matcher m = PROFILE_LINK.matcher(trimmed);
        if (m.find()) return m.group(1);
        return trimmed;
    }

    /**
     * Whether the text points at one player without searching: a profile link, or a player id
     * (Steam ids and other ids are all digits). Anything else is treated as a name to search for.
     */
    public static boolean isIdOrLink(String text) {
        if (text == null) return false;
        String trimmed = text.trim();
        return PROFILE_LINK.matcher(trimmed).find() || trimmed.matches("\\d{5,}");
    }

    // ---------------------------------------------------------------- search

    /**
     * Players whose name contains the text, as the platform's own player search finds them
     * (best ranked first). Empty when nobody matches.
     */
    public List<Player> search(Platform platform, String name) throws IOException, InterruptedException {
        String query = name == null ? "" : name.trim();
        if (query.isEmpty()) return List.of();
        String q = URLEncoder.encode(query, StandardCharsets.UTF_8);
        List<Player> found = new ArrayList<>();
        if (platform == Platform.SCORESABER) {
            JsonNode root;
            try {
                root = api.get(String.format(SS_SEARCH, q));
            } catch (ApiClient.NotFoundException e) {
                return List.of(); // ScoreSaber may answer 404 when nobody matches
            }
            for (JsonNode p : root.path("players")) found.add(parseScoreSaberPlayer(p));
        } else {
            for (JsonNode p : api.get(String.format(BL_SEARCH, q)).path("data")) found.add(parseBeatLeaderPlayer(p));
        }
        return found;
    }

    /**
     * The player the search means without asking: the only result, or the only one whose name
     * is exactly the text (ignoring case). Null when the user has to choose.
     */
    public static Player obviousMatch(List<Player> found, String name) {
        if (found.size() == 1) return found.getFirst();
        List<Player> exact = found.stream().filter(p -> p.name().equalsIgnoreCase(name.trim())).toList();
        return exact.size() == 1 ? exact.getFirst() : null;
    }

    // ---------------------------------------------------------------- profile

    /** @throws ApiClient.NotFoundException if the platform does not know this player */
    public Player player(Platform platform, String id) throws IOException, InterruptedException {
        String encoded = URLEncoder.encode(id, StandardCharsets.UTF_8);
        if (platform == Platform.SCORESABER) {
            return parseScoreSaberPlayer(api.get(String.format(SS_PLAYER, encoded)));
        }
        return parseBeatLeaderPlayer(api.get(String.format(BL_PLAYER, encoded)));
    }

    // ---------------------------------------------------------------- history

    /**
     * The player's global rank per day, oldest first, ending today with their current rank and
     * pp. ScoreSaber keeps about the last 50 days to a few months and only the rank; BeatLeader
     * keeps rank and pp for up to {@code days} days.
     */
    public List<HistoryPoint> history(Player player, int days) throws IOException, InterruptedException {
        String id = URLEncoder.encode(player.id(), StandardCharsets.UTF_8);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        List<HistoryPoint> points = player.platform() == Platform.SCORESABER
                ? parseScoreSaberHistory(Json.text(api.get(String.format(SS_FULL, id)), "histories"), today)
                : parseBeatLeaderHistory(api.get(String.format(BL_HISTORY, id, days)));
        // today is the current ranking, whatever the history says
        List<HistoryPoint> result = new ArrayList<>(points.stream().filter(p -> p.date().isBefore(today)).toList());
        if (player.rank() > 0) result.add(new HistoryPoint(today, player.rank(), player.pp()));
        LocalDate first = today.minusDays(days);
        result.removeIf(p -> p.date().isBefore(first));
        return result;
    }

    /** "990,985,-1,...,951": one rank per day, the last one today; -1 for days without one. */
    static List<HistoryPoint> parseScoreSaberHistory(String histories, LocalDate today) {
        List<HistoryPoint> points = new ArrayList<>();
        if (histories == null || histories.isBlank()) return points;
        String[] ranks = histories.split(",");
        for (int i = 0; i < ranks.length; i++) {
            int rank;
            try {
                rank = Integer.parseInt(ranks[i].trim());
            } catch (NumberFormatException e) {
                continue;
            }
            if (rank > 0) points.add(new HistoryPoint(today.minusDays(ranks.length - 1L - i), rank, Double.NaN));
        }
        return points;
    }

    static List<HistoryPoint> parseBeatLeaderHistory(JsonNode list) {
        Map<LocalDate, HistoryPoint> byDay = new TreeMap<>();
        for (JsonNode n : list) {
            long ts = n.path("timestamp").asLong(0);
            int rank = n.path("rank").asInt(0);
            if (ts <= 0 || rank <= 0) continue;
            LocalDate day = Instant.ofEpochSecond(ts).atZone(ZoneOffset.UTC).toLocalDate();
            byDay.put(day, new HistoryPoint(day, rank, n.path("pp").asDouble(Double.NaN)));
        }
        return new ArrayList<>(byDay.values());
    }

    // ---------------------------------------------------------------- scores

    /**
     * The player's ranked scores, highest pp first.
     *
     * @param maxScores stop after this many (e.g. 200 for a rival's top plays); 0 for all
     * @param progress  optional page progress, may be null
     */
    public List<Score> rankedScores(Player player, int maxScores, ApiClient.ProgressListener progress)
            throws IOException, InterruptedException {
        String id = URLEncoder.encode(player.id(), StandardCharsets.UTF_8);
        String format = player.platform() == Platform.SCORESABER ? SS_SCORES : BL_SCORES;

        JsonNode first = api.get(String.format(format, id, SCORES_PAGE, 1));
        List<Score> scores = new ArrayList<>(parseScores(player.platform(), first));
        // BeatLeader counts ranked scores only; ScoreSaber's "top" list goes on with unranked
        // scores (0 pp) after the ranked ones, so its page count comes from the ranked play count
        int total = player.platform() == Platform.BEATLEADER || player.rankedPlays() <= 0
                ? first.path("metadata").path("total").asInt(scores.size())
                : player.rankedPlays();
        int pages = (int) Math.ceil((double) total / SCORES_PAGE);
        if (maxScores > 0) pages = Math.min(pages, (int) Math.ceil((double) maxScores / SCORES_PAGE));
        if (scores.size() < SCORES_PAGE) pages = 1; // the first page already holds every ranked score
        if (progress != null) progress.onProgress(1, Math.max(1, pages));

        List<String> urls = new ArrayList<>();
        for (int n = 2; n <= pages; n++) urls.add(String.format(format, id, SCORES_PAGE, n));
        ApiClient.ProgressListener shifted = progress == null ? null : (d, t) -> progress.onProgress(d + 1, t + 1);
        for (JsonNode page : api.getAll(urls, shifted)) scores.addAll(parseScores(player.platform(), page));

        // one score per difficulty, best first
        Map<String, Score> best = new LinkedHashMap<>();
        for (Score s : scores) best.merge(s.mapKey(), s, (a, b) -> a.pp() >= b.pp() ? a : b);
        List<Score> result = new ArrayList<>(best.values());
        result.sort(Comparator.comparingDouble(Score::pp).reversed());
        if (maxScores > 0 && result.size() > maxScores) return new ArrayList<>(result.subList(0, maxScores));
        return result;
    }

    // ---------------------------------------------------------------- rivals

    /**
     * Up to {@code count} players ranked directly above the player, nearest first:
     * globally, or (with {@code inCountry}) within the player's country.
     */
    public List<Player> playersAbove(Player me, int count, boolean inCountry) throws IOException, InterruptedException {
        int myRank = inCountry ? me.countryRank() : me.rank();
        if (count <= 0 || myRank <= 1) return List.of();
        int lo = Math.max(1, myRank - count);
        int hi = myRank - 1;

        List<String> urls = new ArrayList<>();
        for (int page = (lo - 1) / PLAYERS_PAGE + 1; page <= (hi - 1) / PLAYERS_PAGE + 1; page++) {
            String url = me.platform() == Platform.SCORESABER
                    ? String.format(SS_PLAYERS, page)
                    : String.format(BL_PLAYERS, PLAYERS_PAGE, page);
            if (inCountry && !me.country().isEmpty()) url += "&countries=" + me.country().toLowerCase(Locale.ROOT);
            urls.add(url);
        }

        List<Player> found = new ArrayList<>();
        for (JsonNode page : api.getAll(urls, null)) {
            JsonNode list = me.platform() == Platform.SCORESABER ? page.path("players") : page.path("data");
            for (JsonNode item : list) {
                Player p = me.platform() == Platform.SCORESABER ? parseScoreSaberPlayer(item) : parseBeatLeaderPlayer(item);
                int rank = inCountry ? p.countryRank() : p.rank();
                if (rank >= lo && rank <= hi && !p.id().equals(me.id())) found.add(p);
            }
        }
        found.sort(Comparator.comparingInt((Player p) -> inCountry ? p.countryRank() : p.rank()).reversed());
        return found;
    }

    // ---------------------------------------------------------------- parsing

    private static Player parseScoreSaberPlayer(JsonNode n) {
        return new Player(Platform.SCORESABER, Json.text(n, "id"), Json.text(n, "name"),
                Json.text(n, "country").toUpperCase(Locale.ROOT), n.path("pp").asDouble(0),
                n.path("rank").asInt(0), n.path("countryRank").asInt(0), Json.text(n, "profilePicture"),
                n.path("scoreStats").path("rankedPlayCount").asInt(0),
                n.path("scoreStats").path("averageRankedAccuracy").asDouble(0) / 100); // ScoreSaber: percent
    }

    private static Player parseBeatLeaderPlayer(JsonNode n) {
        return new Player(Platform.BEATLEADER, Json.text(n, "id"), Json.text(n, "name"),
                Json.text(n, "country").toUpperCase(Locale.ROOT), n.path("pp").asDouble(0),
                n.path("rank").asInt(0), n.path("countryRank").asInt(0), Json.text(n, "avatar"),
                n.path("scoreStats").path("rankedPlayCount").asInt(0),
                n.path("scoreStats").path("averageRankedAccuracy").asDouble(0)); // BeatLeader: 0..1
    }

    private static List<Score> parseScores(Platform platform, JsonNode page) {
        List<Score> scores = new ArrayList<>();
        if (platform == Platform.SCORESABER) {
            for (JsonNode item : page.path("playerScores")) {
                JsonNode score = item.path("score");
                JsonNode lb = item.path("leaderboard");
                double pp = score.path("pp").asDouble(0);
                if (!lb.path("ranked").asBoolean(false) || pp <= 0) continue;
                JsonNode diff = lb.path("difficulty");
                double maxScore = lb.path("maxScore").asDouble(0);
                double acc = maxScore > 0 ? score.path("modifiedScore").asDouble(0) / maxScore : Double.NaN;
                String key = RankedMap.mapKey(Json.text(lb, "songHash"),
                        RankedMapList.scoreSaberMode(Json.text(diff, "gameMode")), diff.path("difficulty").asInt(9));
                scores.add(new Score(key, Json.text(lb, "id"), lb.path("stars").asDouble(0),
                        Math.min(1, acc), pp, Json.time(score, "timeSet"), Json.text(score, "modifiers")));
            }
        } else {
            for (JsonNode item : page.path("data")) {
                JsonNode lb = item.path("leaderboard");
                JsonNode diff = lb.path("difficulty");
                double pp = item.path("pp").asDouble(0);
                if (pp <= 0) continue;
                String key = RankedMap.mapKey(Json.text(lb.path("song"), "hash"),
                        Json.text(diff, "modeName"), diff.path("value").asInt(9));
                scores.add(new Score(key, Json.text(lb, "id"), diff.path("stars").asDouble(0),
                        item.path("accuracy").asDouble(Double.NaN), pp, Json.time(item, "timeset"),
                        Json.text(item, "modifiers")));
            }
        }
        return scores;
    }
}
