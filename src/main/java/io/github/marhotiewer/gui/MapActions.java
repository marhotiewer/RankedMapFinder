package io.github.marhotiewer.gui;

import io.github.marhotiewer.FolderOpener;
import io.github.marhotiewer.LinkOpener;
import io.github.marhotiewer.MapFinder;
import io.github.marhotiewer.RankedMap;

import javax.swing.SwingUtilities;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.nio.file.Path;

/** Things you can do with a map from anywhere: copy its !bsr request, open it on the web. */
final class MapActions {

    private MapActions() {
    }

    static void copy(Ctx ctx, String text, String what) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            ctx.frame().toast(Toast.Kind.INFO, "Copied", what + " copied to the clipboard.");
        } catch (IllegalStateException e) { // clipboard busy
            ctx.frame().toast(Toast.Kind.ERROR, "Could not copy", "The clipboard is in use by another app.");
        }
    }

    /**
     * Copies the "!bsr key" request for the stream chat. Several maps are copied one per line,
     * so they can be pasted one after another.
     */
    static void copyRequests(Ctx ctx, java.util.List<MapFinder.Pick> picks) {
        java.util.List<String> lines = picks.stream().map(p -> p.map().bsrCommand()).filter(s -> !s.isEmpty()).toList();
        if (lines.isEmpty()) {
            ctx.frame().toast(Toast.Kind.WARNING, "No BeatSaver key", "This map has no known BeatSaver key to request.");
            return;
        }
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(String.join("\n", lines)), null);
            ctx.frame().toast(Toast.Kind.SUCCESS, lines.size() == 1 ? lines.getFirst() : Format.plural(lines.size(), "request", "requests"),
                    (lines.size() == 1 ? picks.getFirst().map().fullName() : "One per line") + " · ready to paste in the chat.");
            ctx.log().info("Copied " + String.join(", ", lines));
        } catch (IllegalStateException e) { // clipboard busy
            ctx.frame().toast(Toast.Kind.ERROR, "Could not copy", "The clipboard is in use by another app.");
        }
    }

    /** Adds the maps to the stream queue. */
    static void queue(Ctx ctx, java.util.List<MapFinder.Pick> picks) {
        java.util.List<String> keys = picks.stream().map(p -> p.map().mapKey())
                .filter(k -> !ctx.state().isQueued(k)).toList();
        if (keys.isEmpty()) {
            ctx.frame().toast(Toast.Kind.INFO, "Already queued", picks.size() == 1 ? picks.getFirst().map().fullName()
                    : "These maps are in the queue already.");
            return;
        }
        ctx.controller().enqueue(keys);
        ctx.frame().toast(Toast.Kind.SUCCESS, "Queued", (keys.size() == 1 ? picks.stream()
                .filter(p -> p.map().mapKey().equals(keys.getFirst())).findFirst().orElseThrow().map().fullName()
                : Format.plural(keys.size(), "map", "maps")) + " · " + Format.plural(ctx.state().queue().size(), "map", "maps")
                + " in the queue.");
    }

    static void openBeatSaver(Ctx ctx, RankedMap map) {
        browse(ctx, map.beatSaverUrl());
    }

    static void openLeaderboard(Ctx ctx, RankedMap map) {
        browse(ctx, map.leaderboardUrl());
    }

    /** Opens the URL in the default browser, off the Swing thread. */
    static void browse(Ctx ctx, String url) {
        Thread.ofVirtual().start(() -> {
            try {
                LinkOpener.open(url);
            } catch (IOException | RuntimeException e) {
                SwingUtilities.invokeLater(() -> ctx.frame().toast(Toast.Kind.ERROR, "Could not open the browser", url));
            }
        });
    }

    /** Opens the folder in the file manager, off the Swing thread. */
    static void openFolder(Ctx ctx, Path folder) {
        Thread.ofVirtual().start(() -> { // Desktop.open can block for a while on some systems
            try {
                FolderOpener.open(folder);
            } catch (IOException e) {
                SwingUtilities.invokeLater(() -> ctx.frame().toast(Toast.Kind.ERROR, "Could not open the folder", e.getMessage()));
            }
        });
    }
}
