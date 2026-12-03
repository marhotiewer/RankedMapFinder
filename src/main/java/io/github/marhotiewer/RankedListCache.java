package io.github.marhotiewer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Saves one platform's ranked list to a JSON file and reads it back, so the app does not have to
 * fetch some 60 pages on every start: the list is reused while it is fresh enough, and shown at
 * once (refreshed in the background of the same job) when it is older.
 *
 * <p>The format is versioned; a file from another version, or a damaged one, reads as empty.
 * Requires Jackson.
 */
public final class RankedListCache {

    /** A saved ranked list and when it was fetched. */
    public record Snapshot(Platform platform, Instant fetchedAt, List<RankedMap> maps) { }

    static final int VERSION = 1;
    private static final JsonMapper JSON = new JsonMapper();

    private RankedListCache() {
    }

    public static void save(Path file, Snapshot snapshot) throws IOException {
        ObjectNode root = JSON.createObjectNode();
        root.put("version", VERSION);
        root.put("platform", snapshot.platform().name());
        root.put("fetchedAt", snapshot.fetchedAt().toString());
        ArrayNode maps = root.putArray("maps");
        for (RankedMap m : snapshot.maps()) {
            ObjectNode o = maps.addObject();
            o.put("leaderboardId", m.leaderboardId());
            o.put("hash", m.hash());
            o.put("key", m.key());
            o.put("name", m.name());
            o.put("subName", m.subName());
            o.put("artist", m.artist());
            o.put("mapper", m.mapper());
            o.put("difficulty", m.difficulty());
            o.put("mode", m.mode());
            o.put("stars", m.stars());
            number(o, "passRating", m.passRating());
            number(o, "accRating", m.accRating());
            number(o, "techRating", m.techRating());
            number(o, "njs", m.njs());
            number(o, "nps", m.nps());
            number(o, "bpm", m.bpm());
            o.put("duration", m.durationSeconds());
            o.put("upVotes", m.upVotes());
            o.put("downVotes", m.downVotes());
            o.put("style", m.styleFlags());
        }
        AppPaths.writeAtomically(file, JSON.writeValueAsBytes(root));
    }

    /** The saved list, or empty if there is none, it is damaged, or it is for another platform. */
    public static Optional<Snapshot> load(Path file, Platform platform) {
        if (!Files.isRegularFile(file)) return Optional.empty();
        try {
            JsonNode root = JSON.readTree(file.toFile());
            if (root.path("version").asInt() != VERSION || !platform.name().equals(root.path("platform").asText())) {
                return Optional.empty();
            }
            Instant fetchedAt = Instant.parse(root.path("fetchedAt").asText());
            List<RankedMap> maps = new ArrayList<>();
            for (JsonNode o : root.path("maps")) {
                maps.add(new RankedMap(platform, Json.text(o, "leaderboardId"), Json.text(o, "hash"), Json.text(o, "key"),
                        Json.text(o, "name"), Json.text(o, "subName"), Json.text(o, "artist"), Json.text(o, "mapper"),
                        o.path("difficulty").asInt(9), Json.text(o, "mode"), o.path("stars").asDouble(),
                        Json.number(o, "passRating"), Json.number(o, "accRating"), Json.number(o, "techRating"),
                        Json.number(o, "njs"), Json.number(o, "nps"), Json.number(o, "bpm"),
                        o.path("duration").asInt(0), o.path("upVotes").asInt(0), o.path("downVotes").asInt(0),
                        o.path("style").asInt(0)));
            }
            return maps.isEmpty() ? Optional.empty() : Optional.of(new Snapshot(platform, fetchedAt, List.copyOf(maps)));
        } catch (IOException | RuntimeException e) {
            return Optional.empty(); // damaged: fetch again
        }
    }

    /** NaN (unknown) is left out, so it reads back as NaN. */
    private static void number(ObjectNode o, String field, double value) {
        if (!Double.isNaN(value)) o.put(field, value);
    }
}
