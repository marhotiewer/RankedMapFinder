package io.github.marhotiewer;

/**
 * The two ranked leaderboards. Each has its own ranking, its own pp curve and its own
 * ranked map pool, so maps are always recommended for one platform at a time.
 */
public enum Platform {
    SCORESABER("ScoreSaber", "SS"),
    BEATLEADER("BeatLeader", "BL");

    private final String displayName;
    private final String shortName;

    Platform(String displayName, String shortName) {
        this.displayName = displayName;
        this.shortName = shortName;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getShortName() {
        return shortName;
    }

    /** The player's profile page on the website. */
    public String profileUrl(String playerId) {
        return switch (this) {
            case SCORESABER -> "https://scoresaber.com/u/" + playerId;
            case BEATLEADER -> "https://beatleader.com/u/" + playerId;
        };
    }

    /** The leaderboard page of one ranked difficulty on the website. */
    public String leaderboardUrl(String leaderboardId) {
        return switch (this) {
            case SCORESABER -> "https://scoresaber.com/leaderboard/" + leaderboardId;
            case BEATLEADER -> "https://beatleader.com/leaderboard/global/" + leaderboardId;
        };
    }

    /** Parses "ss", "scoresaber", "bl", "beatleader" (any case); null if unknown. */
    public static Platform parse(String text) {
        return switch (text.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "ss", "scoresaber" -> SCORESABER;
            case "bl", "beatleader" -> BEATLEADER;
            default -> null;
        };
    }

    @Override
    public String toString() {
        return displayName;
    }
}
