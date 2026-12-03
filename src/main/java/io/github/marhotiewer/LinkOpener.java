package io.github.marhotiewer;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.util.Locale;

/**
 * Opens a web page in the default browser.
 *
 * <p>Uses {@link Desktop} where supported and falls back to {@code rundll32}, {@code open} or
 * {@code xdg-open}. May block briefly, so call it off the UI thread. No dependencies.
 */
public final class LinkOpener {

    private LinkOpener() {
    }

    /** @throws IOException if no browser could be started */
    public static void open(String url) throws IOException {
        URI uri = URI.create(url);
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            try {
                Desktop.getDesktop().browse(uri);
                return;
            } catch (IOException | UnsupportedOperationException | SecurityException ignored) {
                // fall back to the platform command below
            }
        }

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        ProcessBuilder builder = os.contains("win")
                ? new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", uri.toString())
                : new ProcessBuilder(os.contains("mac") ? "open" : "xdg-open", uri.toString());
        builder.redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
    }
}
