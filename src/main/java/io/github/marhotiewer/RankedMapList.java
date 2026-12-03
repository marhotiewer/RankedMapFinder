package io.github.marhotiewer;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Fetches every ranked difficulty of ScoreSaber or BeatLeader.
 *
 * The first page tells how many pages there are; all other pages are then fetched at the same
 * time (paced by the {@link ApiClient}). About 60 pages for ScoreSaber and 40 for BeatLeader.
 */
public final class RankedMapList {

    private static final String SCORESABER_URL =
            "https://scoresaber.com/api/v2/leaderboards?status=RANKED&page=%d&limit=%d";
    private static final String BEATLEADER_URL =
            "https://api.beatleader.xyz/leaderboards?type=ranked&page=%d&count=%d";

    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 500; // safety cap

    private final ApiClient api;

    public RankedMapList(ApiClient api) {
        this.api = api;
    }

    /**
     * All ranked difficulties of the platform.
     *
     * @param progress optional page progress, may be null
     */
    public List<RankedMap> fetch(Platform platform, ApiClient.ProgressListener progress)
            throws IOException, InterruptedException {
        JsonNode first = api.get(url(platform, 1));
        int pages = Math.min(MAX_PAGES, totalPages(platform, first));

        List<String> rest = new ArrayList<>();
        for (int n = 2; n <= pages; n++) rest.add(url(platform, n));
        ApiClient.ProgressListener shifted = progress == null ? null : (done, total) -> progress.onProgress(done + 1, total + 1);
        if (progress != null) progress.onProgress(1, pages);
        List<JsonNode> others = api.getAll(rest, shifted);

        List<RankedMap> maps = new ArrayList<>();
        parse(platform, first, maps);
        for (JsonNode page : others) parse(platform, page, maps);

        // the same difficulty can show up twice when the list changes while paging
        Map<String, RankedMap> unique = new HashMap<>();
        List<RankedMap> result = new ArrayList<>();
        for (RankedMap m : maps) {
            if (unique.putIfAbsent(m.leaderboardId(), m) == null) result.add(m);
        }
        return result;
    }

    /**
     * Adds BeatLeader's ratings, NJS, NPS, style and votes to ScoreSaber maps of the same
     * difficulty. Maps not ranked on BeatLeader stay as they are.
     */
    public static List<RankedMap> mergeBeatLeaderData(List<RankedMap> scoreSaber, List<RankedMap> beatLeader) {
        Map<String, RankedMap> bl = new HashMap<>();
        for (RankedMap m : beatLeader) bl.put(m.mapKey(), m);
        List<RankedMap> result = new ArrayList<>(scoreSaber.size());
        for (RankedMap m : scoreSaber) {
            RankedMap match = bl.get(m.mapKey());
            result.add(match != null ? m.withBeatLeaderData(match) : m);
        }
        return result;
    }

    // ---------------------------------------------------------------- parsing

    private static String url(Platform platform, int page) {
        return String.format(platform == Platform.SCORESABER ? SCORESABER_URL : BEATLEADER_URL, page, PAGE_SIZE);
    }

    private static int totalPages(Platform platform, JsonNode first) {
        JsonNode meta = first.path("metadata");
        if (platform == Platform.SCORESABER) {
            int pages = meta.path("totalPages").asInt(0);
            if (pages > 0) return pages;
            return (int) Math.ceil(meta.path("totalItems").asDouble(0) / PAGE_SIZE);
        }
        return (int) Math.ceil(meta.path("total").asDouble(0) / PAGE_SIZE);
    }

    private static void parse(Platform platform, JsonNode page, List<RankedMap> into) {
        for (JsonNode item : page.path("data")) {
            RankedMap map = platform == Platform.SCORESABER ? parseScoreSaber(item) : parseBeatLeader(item);
            if (map != null) into.add(map);
        }
    }

    private static RankedMap parseScoreSaber(JsonNode item) {
        JsonNode map = item.path("map");
        JsonNode diff = item.path("difficulty");
        JsonNode realm = item.path("realm");
        String hash = Json.text(map, "hash").toLowerCase(Locale.ROOT);
        double stars = Json.number(realm, "stars");
        if (hash.isEmpty() || Double.isNaN(stars) || stars <= 0) return null;
        return new RankedMap(Platform.SCORESABER, Json.text(item, "id"), hash, Json.text(map, "bsid"),
                Json.text(map, "songName"), Json.text(map, "songSubName"),
                Json.text(map, "songAuthorName"), Json.text(map, "levelAuthorName"),
                diff.path("difficulty").asInt(9), scoreSaberMode(Json.text(diff, "gameMode")), stars,
                Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                Json.number(map, "bpm"), 0, 0, 0, 0);
    }

    private static RankedMap parseBeatLeader(JsonNode item) {
        JsonNode song = item.path("song");
        JsonNode diff = item.path("difficulty");
        String hash = Json.text(song, "hash").toLowerCase(Locale.ROOT);
        double stars = Json.number(diff, "stars");
        if (hash.isEmpty() || Double.isNaN(stars) || stars <= 0) return null;
        return new RankedMap(Platform.BEATLEADER, Json.text(item, "id"), hash, beatLeaderKey(Json.text(song, "id")),
                Json.text(song, "name"), Json.text(song, "subName"),
                Json.text(song, "author"), Json.text(song, "mapper"),
                diff.path("value").asInt(9), Json.text(diff, "modeName"), stars,
                Json.number(diff, "passRating"), Json.number(diff, "accRating"), Json.number(diff, "techRating"),
                Json.number(diff, "njs"), Json.number(diff, "nps"), Json.number(song, "bpm"),
                diff.path("duration").asInt(song.path("duration").asInt(0)),
                item.path("positiveVotes").asInt(0), item.path("negativeVotes").asInt(0),
                diff.path("type").asInt(0));
    }

    /** ScoreSaber writes "SoloStandard"; BeatLeader and BeatSaver write "Standard". */
    static String scoreSaberMode(String gameMode) {
        return gameMode.startsWith("Solo") ? gameMode.substring(4) : gameMode;
    }

    /** BeatLeader pads song ids with "x" for re-uploads (e.g. "23c7bxxx"); BeatSaver keys are plain hex. */
    static String beatLeaderKey(String songId) {
        String key = songId.toLowerCase(Locale.ROOT);
        int end = key.length();
        while (end > 0 && key.charAt(end - 1) == 'x') end--;
        key = key.substring(0, end);
        return key.matches("[0-9a-f]+") ? key : "";
    }
}
