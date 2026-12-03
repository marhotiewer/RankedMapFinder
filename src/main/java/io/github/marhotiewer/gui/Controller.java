package io.github.marhotiewer.gui;

import io.github.marhotiewer.Category;
import io.github.marhotiewer.MapFinder;
import io.github.marhotiewer.Platform;
import io.github.marhotiewer.PlayerApi;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.util.Collection;
import java.util.Locale;

/**
 * Runs the long work on one background thread, one job at a time: loading the player, the ranked
 * list and the rivals. Its methods are called on the Swing thread; all results flow back into
 * {@link AppState} on the Swing thread.
 */
final class Controller {

    /** Shows a short notification. */
    @FunctionalInterface
    interface Notifier {
        void notify(Toast.Kind kind, String title, String message);
    }

    /** Work that runs on the background thread. */
    @FunctionalInterface
    private interface Work {
        void run() throws IOException, InterruptedException;
    }

    private final AppState state;
    private final Settings settings;
    private final ActivityLog log;
    private final Notifier notifier;
    private final MapFinder finder = new MapFinder(); // keeps the ranked lists in memory between loads

    private Thread worker; // only touched on the Swing thread
    private boolean cancelling; // Swing thread only: keeps "Cancelling…" from being overwritten by progress

    Controller(AppState state, Settings settings, ActivityLog log, Notifier notifier) {
        this.state = state;
        this.settings = settings;
        this.log = log;
        this.notifier = notifier;
    }

    // ---------------------------------------------------------------- commands (Swing thread)

    /** On startup: restore the lists' filter and hidden maps, and load the player if one is chosen. */
    void start() {
        Platform p = settings.platform();
        state.setHidden(settings.hidden(p));
        state.setQueue(settings.queue(p));
        state.setStyle(settings.style());
        state.setFilter(settings.minStars(p), settings.maxStars(p), settings.unplayedOnly(), false, "");
        if (settings.playerId(p) != null && settings.autoLoad()) load(false);
    }

    boolean busy() {
        return worker != null;
    }

    void cancel() {
        if (worker != null && !cancelling) {
            progress("Cancelling…", "", 0, 0);
            cancelling = true;
            worker.interrupt();
        }
    }

    void shutdown() {
        Thread running = worker;
        if (running != null) {
            running.interrupt();
            try {
                running.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        finder.close();
    }

    /** Whether a player is chosen for the ranking to climb. */
    boolean hasPlayer() {
        return settings.playerId(settings.platform()) != null;
    }

    /**
     * Loads the player's scores, the ranked list and the rivals, and builds the picks.
     *
     * @param refreshRankedList fetch the ranked list again even if the saved one is still fresh
     */
    void load(boolean refreshRankedList) {
        Platform platform = settings.platform();
        String id = settings.playerId(platform);
        if (id == null) return;
        MapFinder.Request request = new MapFinder.Request(platform, id, settings.globalRivals(), settings.countryRivals(),
                refreshRankedList);
        String name = settings.playerName(platform);
        run("Finding maps", () -> loadNow(request, name.isEmpty() ? id : name));
    }

    /** Uses this player for their platform's ranking from now on, and loads their maps. */
    void choosePlayer(PlayerApi.Player player) {
        Platform p = player.platform();
        boolean switching = p != settings.platform();
        settings.setPlayer(p, player.id(), player.name());
        settings.setPlatform(p);
        log.info("Finding maps for " + player.name() + " on " + p.displayName() + " (" + player.id() + ")");
        if (switching) restoreFilter(p);
        if (busy()) cancel();
        SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> {
            if (busy()) notifier.notify(Toast.Kind.INFO, "Player chosen", "Press Refresh once the current job has stopped.");
            else load(false);
        }));
    }

    /** Climbs this ranking from now on; loads its player if one was chosen before. */
    void setPlatform(Platform p) {
        if (p == settings.platform()) return;
        settings.setPlatform(p);
        restoreFilter(p);
        state.setResult(null);
        log.info("Ranking: " + p.displayName());
        if (settings.playerId(p) != null && !busy()) load(false);
    }

    private void restoreFilter(Platform p) {
        state.setHidden(settings.hidden(p));
        state.setQueue(settings.queue(p));
        state.setFilter(settings.minStars(p), settings.maxStars(p), state.unplayedOnly(), state.showHidden(), state.search());
    }

    /** The star range; NaN for the player's default. Remembered per ranking. */
    void setStars(double min, double max) {
        settings.setStars(settings.platform(), min, max);
        state.setFilter(min, max, state.unplayedOnly(), state.showHidden(), state.search());
    }

    void setUnplayedOnly(boolean on) {
        settings.setUnplayedOnly(on);
        state.setFilter(state.minStarsSetting(), state.maxStarsSetting(), on, state.showHidden(), state.search());
    }

    void setShowHidden(boolean on) {
        state.setFilter(state.minStarsSetting(), state.maxStarsSetting(), state.unplayedOnly(), on, state.search());
    }

    void setSearch(String text) {
        state.setFilter(state.minStarsSetting(), state.maxStarsSetting(), state.unplayedOnly(), state.showHidden(), text);
    }

    /** Only maps of these styles (RankedMap.STYLE_ flags), 0 for all. */
    void setStyle(int style) {
        settings.setStyle(style);
        state.setStyle(style);
    }

    // ---------------------------------------------------------------- the queue

    /** Adds the maps to the end of the queue (maps already queued stay where they are). */
    void enqueue(Collection<String> mapKeys) {
        java.util.List<String> next = new java.util.ArrayList<>(state.queue());
        for (String k : mapKeys) if (!next.contains(k)) next.add(k);
        setQueue(next);
    }

    void dequeue(Collection<String> mapKeys) {
        java.util.List<String> next = new java.util.ArrayList<>(state.queue());
        next.removeAll(mapKeys);
        setQueue(next);
    }

    void setQueue(java.util.List<String> keys) {
        settings.setQueue(settings.platform(), keys);
        state.setQueue(keys);
    }

    void setCategory(Category c) {
        settings.setCategory(c);
    }

    /** Hides the maps from the lists ("played it already"), or shows them again. */
    void hide(Collection<String> mapKeys, boolean hide) {
        if (mapKeys.isEmpty()) return;
        settings.setHidden(settings.platform(), state.toggleHidden(mapKeys, hide));
    }

    void unhideAll() {
        state.setHidden(java.util.Set.of());
        settings.setHidden(settings.platform(), java.util.Set.of());
        log.info("All hidden maps are shown again");
    }

    // ---------------------------------------------------------------- job runner

    private void run(String title, Work work) {
        if (worker != null) return;
        cancelling = false;
        progress(title, "", 0, 0);
        worker = new Thread(() -> {
            try {
                work.run();
            } catch (InterruptedException e) {
                ui(() -> {
                    log.warn(title + " cancelled");
                    notifier.notify(Toast.Kind.INFO, "Cancelled", title + " was cancelled.");
                });
            } catch (IOException | RuntimeException e) {
                String message = describe(e);
                ui(() -> {
                    log.error(title + " failed: " + message);
                    notifier.notify(Toast.Kind.ERROR, title + " failed", message);
                });
            } finally {
                ui(() -> {
                    worker = null;
                    cancelling = false;
                    state.setJob(null);
                });
            }
        }, "ranked-map-finder-" + title.toLowerCase(Locale.ROOT).replace(' ', '-'));
        worker.setDaemon(true);
        worker.start();
    }

    // ---------------------------------------------------------------- the work (background thread)

    private void loadNow(MapFinder.Request request, String who) throws IOException, InterruptedException {
        String title = "Finding maps for " + who;
        String[] step = {""};
        MapFinder.Result result = finder.find(request, new MapFinder.ProgressListener() {
            @Override
            public void onStep(int number, String description) {
                step[0] = "Step " + number + " of " + MapFinder.STEPS + " · " + description;
                post(title, step[0], 0, 0);
            }

            @Override
            public void onProgress(int done, int total) {
                post(title, step[0], done, total);
            }

            @Override
            public void onRateLimited(String host, int secondsLeft) {
                post(title, host + " asked to slow down · continuing in " + secondsLeft + " s", -1, -1);
            }
        });
        ui(() -> {
            if (request.platform() != settings.platform()) return; // switched meanwhile
            settings.setPlayer(request.platform(), result.player().id(), result.player().name());
            state.setResult(result);
            long gains = result.picks().stream().filter(p -> p.gain() > 0).count();
            log.success("Loaded " + result.player().name() + ": " + Format.plural(result.skill().scoreCount(),
                    "ranked score", "ranked scores") + ", " + Format.plural(result.rivals().size(), "rival", "rivals")
                    + ", " + Format.count(gains) + " of " + Format.plural(result.picks().size(), "ranked map", "ranked maps")
                    + " with pp to gain");
            log.info("Ranked list from " + Format.ago(result.rankedListAt()));
        });
    }

    // ---------------------------------------------------------------- helpers

    static String describe(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String message = e.getMessage() != null ? e.getMessage() : e.toString();
        return root == e ? message : message + " (" + root.getClass().getSimpleName()
                + (root.getMessage() != null ? ": " + root.getMessage() : "") + ")";
    }

    private static void ui(Runnable r) {
        SwingUtilities.invokeLater(r);
    }

    /** Posts a progress update from the background thread. */
    private void post(String title, String detail, int done, int total) {
        ui(() -> progress(title, detail, done, total));
    }

    /**
     * Shows the running job's progress (Swing thread). A detail-only update (done = -1) keeps the
     * current numbers. Progress still arriving after Cancel is ignored, so "Cancelling…" stays
     * until the job has stopped.
     */
    private void progress(String title, String detail, int done, int total) {
        if (cancelling) return;
        AppState.Job current = state.job();
        if (done < 0 && current != null) {
            state.setJob(new AppState.Job(title, detail, current.done(), current.total()));
        } else {
            state.setJob(new AppState.Job(title, detail, Math.max(0, done), Math.max(0, total)));
        }
    }
}
