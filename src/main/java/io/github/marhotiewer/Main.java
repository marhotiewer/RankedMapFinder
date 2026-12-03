package io.github.marhotiewer;

import io.github.marhotiewer.Category.Filter;
import io.github.marhotiewer.MapFinder.Pick;
import io.github.marhotiewer.MapFinder.Result;
import io.github.marhotiewer.PlayerApi.Player;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * Entry point. Without arguments the GUI ({@link MainWindow}) opens; with arguments it runs
 * headless as a command line tool that prints map suggestions for a player.
 * Run with --help for usage.
 */
public class Main {

    private static final String USAGE = """
            Usage: java -jar RankedMapFinder.jar                         (opens the GUI)
                   java -jar RankedMapFinder.jar -p <player> [options]   (runs headless)

            Suggests ranked Beat Saber maps for a player: maps to gain pp on, maps the
            players ranked just above them beat them on, tech maps, challenges and more.
            Only maps from the player's comfort level up are suggested.

            Options:
              -p, --player <name|id|link>
                                       player name, or ScoreSaber/BeatLeader id or
                                       profile link (required)
              -b, --beatleader         use the BeatLeader ranking (default: ScoreSaber)
              -c, --category <name>    top-picks (default), rivals, tech, challenge,
                                       improve, fan-favourites or all
              -n, --count <n>          how many maps to list (default 25)
              -r, --rivals <g>,<c>     players above you to compare with, globally and
                                       in your country (default 5,5)
                  --min-stars <stars>  lowest stars to suggest (default: your comfort floor)
                  --max-stars <stars>  highest stars to suggest (default: hardest top play + 1)
              -u, --unplayed           only maps the player has not played
              -h, --help               show this help

            Example:
              java -jar RankedMapFinder.jar -p "YourName" -c tech -n 10
            """;

    private static final int EXIT_OK = 0;
    private static final int EXIT_ERROR = 1;
    private static final int EXIT_USAGE = 2;

    private record Options(String player, Platform platform, Category category, int count,
                           int globalRivals, int countryRivals, double minStars, double maxStars, boolean unplayed) { }

    /** Thrown for invalid command line arguments; the message is shown to the user. */
    private static final class UsageException extends Exception {
        private static final long serialVersionUID = 1L;

        UsageException(String message) {
            super(message);
        }
    }

    public static void main(String[] args) {
        if (args.length == 0 && !GraphicsEnvironment.isHeadless()) {
            MainWindow.open(); // the JVM exits when the window is closed
            return;
        }
        System.exit(run(args));
    }

    /** Runs the tool and returns the process exit code. */
    static int run(String[] args) {
        if (args.length == 0) { // no display available for the GUI
            System.err.print(USAGE);
            return EXIT_USAGE;
        }

        Options options;
        try {
            options = parseArgs(args);
        } catch (UsageException e) {
            System.err.println("Error: " + e.getMessage());
            System.err.println("Run with --help for usage.");
            return EXIT_USAGE;
        }
        if (options == null) { // --help
            System.out.print(USAGE);
            return EXIT_OK;
        }

        try (MapFinder finder = new MapFinder()) {
            return execute(finder, options);
        } catch (ApiClient.NotFoundException e) {
            System.err.println();
            System.err.println("Error: " + options.platform().getDisplayName() + " has no player \"" + options.player() + "\".");
            return EXIT_ERROR;
        } catch (IOException e) {
            System.err.println();
            System.err.println("Error: " + describe(e));
            return EXIT_ERROR;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.err.println();
            System.err.println("Cancelled.");
            return EXIT_ERROR;
        }
    }

    /** The error message plus its root cause, e.g. "Giving up after repeated failures: ... (ConnectException: ...)". */
    static String describe(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String message = e.getMessage() != null ? e.getMessage() : e.toString();
        return root == e ? message : message + " (" + root + ")";
    }

    // ---------------------------------------------------------------- arguments

    /** Returns the parsed options, or null if help was requested. */
    private static Options parseArgs(String[] args) throws UsageException {
        String player = null;
        Platform platform = Platform.SCORESABER;
        Category category = Category.TOP_PICKS;
        int count = 25;
        int globalRivals = 5;
        int countryRivals = 5;
        double minStars = Double.NaN;
        double maxStars = Double.NaN;
        boolean unplayed = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "-h", "--help", "/?" -> {
                    return null;
                }
                case "-b", "--beatleader" -> platform = Platform.BEATLEADER;
                case "-u", "--unplayed" -> unplayed = true;
                case "-p", "--player" -> {
                    player = value(args, i++).trim();
                    if (player.isEmpty()) throw new UsageException("Player is empty");
                }
                case "-c", "--category" -> {
                    String name = value(args, i++);
                    category = Category.parse(name);
                    if (category == null) throw new UsageException("Unknown category: " + name);
                }
                case "-n", "--count" -> count = positiveInt(arg, value(args, i++));
                case "-r", "--rivals" -> {
                    String[] parts = value(args, i++).split(",");
                    if (parts.length != 2) throw new UsageException(arg + " needs two numbers, e.g. 5,5");
                    globalRivals = nonNegativeInt(arg, parts[0]);
                    countryRivals = nonNegativeInt(arg, parts[1]);
                }
                case "--min-stars" -> minStars = stars(arg, value(args, i++));
                case "--max-stars" -> maxStars = stars(arg, value(args, i++));
                default -> throw new UsageException("Unknown option: " + arg);
            }
        }

        if (player == null) throw new UsageException("No player given (use -p <name, id or profile link>)");
        if (!Double.isNaN(minStars) && !Double.isNaN(maxStars) && minStars > maxStars) {
            throw new UsageException("--min-stars is above --max-stars");
        }
        return new Options(player, platform, category, count, globalRivals, countryRivals, minStars, maxStars, unplayed);
    }

    private static String value(String[] args, int i) throws UsageException {
        if (i + 1 >= args.length) throw new UsageException(args[i] + " needs a value");
        return args[i + 1];
    }

    private static int positiveInt(String option, String text) throws UsageException {
        int n = nonNegativeInt(option, text);
        if (n == 0) throw new UsageException(option + " must be at least 1");
        return n;
    }

    private static int nonNegativeInt(String option, String text) throws UsageException {
        try {
            int n = Integer.parseInt(text.trim());
            if (n < 0) throw new NumberFormatException();
            return n;
        } catch (NumberFormatException e) {
            throw new UsageException(option + " needs a whole number, not \"" + text + "\"");
        }
    }

    private static double stars(String option, String text) throws UsageException {
        try {
            double v = Double.parseDouble(text.trim());
            if (v < 0 || v > 30) throw new NumberFormatException();
            return v;
        } catch (NumberFormatException e) {
            throw new UsageException(option + " needs a star rating like 9.5, not \"" + text + "\"");
        }
    }

    // ---------------------------------------------------------------- the actual work

    private static int execute(MapFinder finder, Options options) throws IOException, InterruptedException {
        String id = resolvePlayer(finder, options);
        if (id == null) return EXIT_USAGE;
        MapFinder.Settings settings = new MapFinder.Settings(options.platform(), id,
                options.globalRivals(), options.countryRivals());

        Result result = finder.find(settings, new MapFinder.ProgressListener() {
            private String step = "";
            private int done;
            private int total;

            @Override
            public void onStep(int number, String description) {
                if (!step.isEmpty()) System.out.println();
                step = "Step " + number + "/" + MapFinder.STEPS + " " + description;
                done = 0;
                total = 0;
                print("");
            }

            @Override
            public void onProgress(int pagesDone, int pagesTotal) {
                done = pagesDone;
                total = pagesTotal;
                print(done + "/" + total);
            }

            @Override
            public void onRateLimited(String host, int secondsLeft) {
                print(host + " asked to slow down, continuing in " + secondsLeft + " s");
            }

            private void print(String status) {
                // pad so a shorter line fully overwrites a longer one
                System.out.printf("\r%s %s %-50s", step, total > 0 ? bar(done, total) : "", status);
            }
        });
        System.out.println();
        System.out.println();

        printProfile(result);

        SkillProfile skill = result.skill();
        Filter defaults = Filter.defaults(skill);
        Filter filter = new Filter(
                Double.isNaN(options.minStars()) ? defaults.minStars() : options.minStars(),
                Double.isNaN(options.maxStars()) ? defaults.maxStars() : options.maxStars(),
                options.unplayed(), false, java.util.Set.of(), "");

        List<Pick> picks = options.category().select(result, filter);
        System.out.printf("%s (%s, %.1f-%.1f*): %d maps%n", options.category().getDisplayName(),
                options.category().getDescription().toLowerCase(Locale.ROOT), filter.minStars(), filter.maxStars(), picks.size());
        System.out.println();
        printTable(picks.subList(0, Math.min(options.count(), picks.size())), options.category(), result);
        return EXIT_OK;
    }

    /**
     * The player id for -p: links and ids as given; a name is searched. Prints the matches and
     * returns null when the name matches several players and none exactly.
     */
    private static String resolvePlayer(MapFinder finder, Options options) throws IOException, InterruptedException {
        if (PlayerApi.isIdOrLink(options.player())) return PlayerApi.parsePlayerId(options.player());
        Platform platform = options.platform();
        System.out.println("Searching " + platform.getDisplayName() + " for \"" + options.player() + "\"...");
        List<Player> found = finder.search(platform, options.player());
        Player match = PlayerApi.obviousMatch(found, options.player());
        if (match != null) {
            System.out.println("Found " + match.name() + " (" + ascii(PlayerSearchDialog.describe(match)) + ")");
            System.out.println();
            return match.id();
        }
        if (found.isEmpty()) {
            System.err.println("Error: no " + platform.getDisplayName() + " player found named \"" + options.player() + "\".");
            return null;
        }
        System.err.println("Several players match. Run again with the id of the right one:");
        for (Player p : found) {
            System.err.printf("  %-24s %s%s%n", p.name(), p.country().isEmpty() ? "" : p.country() + "  ", ascii(PlayerSearchDialog.describe(p)));
        }
        return null;
    }

    private static void printProfile(Result result) {
        Player p = result.player();
        SkillProfile skill = result.skill();
        System.out.printf("%s on %s: #%d global, #%d %s, %,.0f pp%n", p.name(), p.platform().getDisplayName(),
                p.rank(), p.countryRank(), p.country(), p.pp());
        System.out.printf("Top plays: comfort from %.1f*, usually %.1f*, hardest %.1f*%n",
                skill.comfortFloor(), skill.typicalStars(), skill.peakStars());
        if (!result.rivals().isEmpty()) {
            System.out.print("Rivals: ");
            System.out.println(String.join(", ", result.rivals().stream()
                    .map(r -> r.name() + " (#" + r.rank() + ")").toList()));
        }
        System.out.println();
    }

    private static void printTable(List<Pick> picks, Category category, Result result) {
        System.out.printf("%-9s %-40s %-8s %6s %5s %8s %8s %5s %6s  %s%n",
                "!bsr", "Song", "Diff", "Stars", "Tech", "You", "Expect", "pp", "+pp", "Why");
        for (Pick p : picks) {
            RankedMap m = p.map();
            System.out.printf(Locale.ROOT, "%-9s %-40s %-8s %6.2f %5s %8s %8s %5s %6s  %s%n",
                    m.key().isEmpty() ? "-" : m.key(),
                    cut(m.fullName() + " - " + m.mapper(), 40),
                    cut(m.difficultyLabel(), 8),
                    m.stars(),
                    Double.isNaN(m.techRating()) ? "-" : String.format(Locale.ROOT, "%.1f", m.techRating()),
                    p.played() ? Category.percent(p.myScore().accuracy()) : "-",
                    Category.percent(p.expectedAcc()),
                    Double.isNaN(p.expectedPp()) ? "-" : String.format(Locale.ROOT, "%.0f", p.expectedPp()),
                    p.gain() >= 0.05 ? String.format(Locale.ROOT, "%.1f", p.gain()) : "-",
                    ascii(category.reason(p, result)));
        }
    }

    private static String cut(String text, int width) {
        return text.length() <= width ? text : text.substring(0, width - 1) + "~";
    }

    /** Consoles often cannot show ★ and ·, so the command line sticks to ASCII. */
    private static String ascii(String text) {
        return text.replace("★", "*").replace("  ·  ", " | ");
    }

    private static String bar(int done, int total) {
        int width = 30;
        int filled = total <= 0 ? 0 : Math.min(width, (int) ((long) done * width / total));
        return "[" + "#".repeat(filled) + "-".repeat(width - filled) + "]";
    }
}
