package io.github.marhotiewer;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes maps as a Beat Saber playlist ({@code .bplist}), the format PlaylistManager and the
 * BeatSaver mod read: one entry per song, with the difficulties to highlight in game. Several
 * difficulties of the same song become one entry.
 */
public final class PlaylistExport {

    private static final JsonMapper JSON = new JsonMapper();

    private PlaylistExport() {
    }

    /** The playlist as JSON text. */
    public static String toJson(String title, String author, List<RankedMap> maps) throws IOException {
        ObjectNode root = JSON.createObjectNode();
        root.put("playlistTitle", title);
        root.put("playlistAuthor", author);
        root.put("playlistDescription", "Made with RankedMapFinder");
        ArrayNode songs = root.putArray("songs");
        Map<String, ObjectNode> byHash = new LinkedHashMap<>();
        for (RankedMap m : maps) {
            ObjectNode song = byHash.computeIfAbsent(m.hash(), h -> {
                ObjectNode s = songs.addObject();
                s.put("hash", h.toUpperCase(java.util.Locale.ROOT));
                if (!m.key().isEmpty()) s.put("key", m.key());
                s.put("songName", m.fullName());
                if (!m.mapper().isEmpty()) s.put("levelAuthorName", m.mapper());
                s.putArray("difficulties");
                return s;
            });
            ArrayNode diffs = (ArrayNode) song.get("difficulties");
            ObjectNode d = JSON.createObjectNode();
            d.put("characteristic", m.mode());
            d.put("name", difficultyId(m.difficulty()));
            boolean present = false;
            for (var existing : diffs) present |= existing.equals(d);
            if (!present) diffs.add(d);
        }
        return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(root);
    }

    /** Writes the playlist to the file (replacing it). */
    public static void write(Path file, String title, String author, List<RankedMap> maps) throws IOException {
        AppPaths.writeAtomically(file, toJson(title, author, maps).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** The difficulty as playlists name it: "expertPlus", "expert", ... */
    static String difficultyId(int difficulty) {
        return switch (difficulty) {
            case 1 -> "easy";
            case 3 -> "normal";
            case 5 -> "hard";
            case 7 -> "expert";
            default -> "expertPlus";
        };
    }
}
