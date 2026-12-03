package io.github.marhotiewer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One ranked difficulty of one song on one platform.
 *
 * ScoreSaber only rates maps with stars; BeatLeader also splits difficulty into pass, acc and
 * tech ratings and knows the note jump speed, notes per second, map style and votes. When a map
 * is ranked on ScoreSaber, the BeatLeader data of the same difficulty is merged in (see
 * {@link #withBeatLeaderData}), so ScoreSaber maps can be sorted by tech or votes as well.
 * Values a map does not have are NaN (numbers) or "" (text).
 *
 * @param leaderboardId the platform's id for this difficulty (used for its leaderboard page)
 * @param hash          lowercase level hash
 * @param key           BeatSaver key (e.g. "23c7b", as in "!bsr 23c7b"), or "" if unknown
 * @param difficulty    1 Easy, 3 Normal, 5 Hard, 7 Expert, 9 Expert+
 * @param mode          characteristic, e.g. "Standard"
 * @param styleFlags    BeatLeader map style bits, see {@link #STYLE_ACC} and friends; 0 if unknown
 */
public record RankedMap(Platform platform, String leaderboardId, String hash, String key,
                        String name, String subName, String artist, String mapper,
                        int difficulty, String mode, double stars,
                        double passRating, double accRating, double techRating,
                        double njs, double nps, double bpm, int durationSeconds,
                        int upVotes, int downVotes, int styleFlags) {

    public static final int STYLE_ACC = 1;
    public static final int STYLE_TECH = 2;
    public static final int STYLE_MIDSPEED = 4;
    public static final int STYLE_SPEED = 8;

    /** Identifies the same difficulty on both platforms: hash, mode and difficulty. */
    public String mapKey() {
        return mapKey(hash, mode, difficulty);
    }

    public static String mapKey(String hash, String mode, int difficulty) {
        return hash.toLowerCase(Locale.ROOT) + "/" + mode + "/" + difficulty;
    }

    /** "Easy", "Normal", "Hard", "Expert" or "Expert+". */
    public String difficultyName() {
        return difficultyName(difficulty);
    }

    public static String difficultyName(int difficulty) {
        return switch (difficulty) {
            case 1 -> "Easy";
            case 3 -> "Normal";
            case 5 -> "Hard";
            case 7 -> "Expert";
            default -> "Expert+";
        };
    }

    /** The difficulty, with the mode added if it is not Standard (e.g. "Expert+ OneSaber"). */
    public String difficultyLabel() {
        return "Standard".equals(mode) ? difficultyName() : difficultyName() + " " + mode;
    }

    /** Name plus sub name, e.g. "Unwelcome School (MRM REMIX)". */
    public String fullName() {
        String n = name.isEmpty() ? hash : name;
        return subName.isEmpty() ? n : n + " " + subName;
    }

    public boolean hasRatings() {
        return !Double.isNaN(accRating) && !Double.isNaN(passRating) && !Double.isNaN(techRating);
    }

    /** "Acc", "Tech", "Midspeed", "Speed" joined with " / ", or "" if unknown. */
    public String styleLabel() {
        List<String> parts = new ArrayList<>();
        if ((styleFlags & STYLE_ACC) != 0) parts.add("Acc");
        if ((styleFlags & STYLE_TECH) != 0) parts.add("Tech");
        if ((styleFlags & STYLE_MIDSPEED) != 0) parts.add("Midspeed");
        if ((styleFlags & STYLE_SPEED) != 0) parts.add("Speed");
        return String.join(" / ", parts);
    }

    /**
     * How much people like the map, 0..1: the lower bound of the Wilson score interval of the
     * up/down votes, so a map with 3 of 3 upvotes ranks below one with 180 of 190. NaN without votes.
     */
    public double voteScore() {
        int n = upVotes + downVotes;
        if (n == 0) return Double.NaN;
        double z = 1.281551565545; // 80% confidence
        double p = (double) upVotes / n;
        double z2 = z * z;
        return (p + z2 / (2 * n) - z * Math.sqrt((p * (1 - p) + z2 / (4 * n)) / n)) / (1 + z2 / n);
    }

    /** The "!bsr" chat command a streamer's song request bot understands, or "" without a key. */
    public String bsrCommand() {
        return key.isEmpty() ? "" : "!bsr " + key;
    }

    /** The cover image on BeatSaver's CDN (every published map has one there). */
    public String coverUrl() {
        return "https://cdn.beatsaver.com/" + hash.toLowerCase(Locale.ROOT) + ".jpg";
    }

    /** BeatSaver's short MP3 preview of the song (the same for every difficulty). */
    public String previewUrl() {
        return "https://cdn.beatsaver.com/" + hash.toLowerCase(Locale.ROOT) + ".mp3";
    }

    public String beatSaverUrl() {
        return key.isEmpty() ? "https://beatsaver.com/?q=" + hash : "https://beatsaver.com/maps/" + key;
    }

    public String leaderboardUrl() {
        return platform.leaderboardUrl(leaderboardId);
    }

    /**
     * This map with the fields that only BeatLeader knows (ratings, NJS, NPS, style, votes)
     * taken from the same difficulty on BeatLeader. Fields this map already has are kept.
     */
    public RankedMap withBeatLeaderData(RankedMap bl) {
        return new RankedMap(platform, leaderboardId, hash, key.isEmpty() ? bl.key : key,
                name, subName, artist, mapper, difficulty, mode, stars,
                bl.passRating, bl.accRating, bl.techRating,
                bl.njs, bl.nps, Double.isNaN(bpm) ? bl.bpm : bpm,
                durationSeconds > 0 ? durationSeconds : bl.durationSeconds,
                bl.upVotes, bl.downVotes, bl.styleFlags);
    }
}
