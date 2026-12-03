package io.github.marhotiewer.gui;

import io.github.marhotiewer.AppPaths;
import io.github.marhotiewer.RankedMap;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Loads map covers in the background: from a disk cache, else from BeatSaver's CDN (saved to the
 * disk cache).
 *
 * <p>Thumbnails are kept in memory (least recently used dropped). Requests are served newest
 * first, so while scrolling, the rows on screen load before rows already scrolled past. A cover
 * that cannot be loaded is not tried again this session; a placeholder shows instead.
 * {@link #thumbnail} is called on the Swing thread; listeners are notified there too.
 */
final class CoverCache {

    /** Thumbnail edge in pixels: sharp at 2× scaling for the biggest list cover. */
    static final int THUMB = 112;
    private static final int MAX_THUMBS = 800;
    private static final long MAX_COVER_BYTES = 8L * 1024 * 1024;

    private final Path diskCache = AppPaths.coverCacheDir();
    private final Set<Runnable> listeners = Collections.synchronizedSet(new java.util.LinkedHashSet<>());

    private final Map<String, BufferedImage> thumbs = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> eldest) {
            return size() > MAX_THUMBS;
        }
    };
    private final Set<String> pending = new HashSet<>();
    private final Set<String> failed = new HashSet<>();

    private static final int MAX_QUEUED = 120;

    /** A thumbnail request; remembers its map so a dropped request can be asked again later. */
    private record Task(String hash, Runnable work) implements Runnable {
        @Override
        public void run() {
            work.run();
        }
    }

    private final LinkedBlockingDeque<Runnable> queue = new LinkedBlockingDeque<>() {
        @Override
        public boolean offer(Runnable r) {
            // newest request first; the oldest (rows long scrolled past) are dropped
            while (size() >= MAX_QUEUED) {
                Runnable dropped = pollLast();
                if (dropped instanceof Task t) SwingUtilities.invokeLater(() -> pending.remove(t.hash()));
            }
            return offerFirst(r);
        }
    };
    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS, queue,
            Thread.ofPlatform().daemon().name("cover-", 0).factory());
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    CoverCache() {
        pool.allowCoreThreadTimeOut(true);
    }

    /** Called whenever a thumbnail finished loading, to repaint. */
    void addListener(Runnable listener) {
        listeners.add(listener);
    }

    /** The thumbnail if loaded; otherwise starts loading it and returns null. Swing thread only. */
    BufferedImage thumbnail(RankedMap song) {
        BufferedImage img = thumbs.get(song.hash());
        if (img != null || failed.contains(song.hash()) || !pending.add(song.hash())) return img;
        pool.execute(new Task(song.hash(), () -> {
            BufferedImage loaded = null;
            try {
                BufferedImage full = load(song);
                if (full != null) loaded = scale(full, THUMB);
            } catch (RuntimeException | OutOfMemoryError ignored) {
                // a broken image just shows the placeholder
            }
            BufferedImage result = loaded;
            SwingUtilities.invokeLater(() -> {
                pending.remove(song.hash());
                if (result != null) thumbs.put(song.hash(), result);
                else failed.add(song.hash());
                for (Runnable l : listeners.toArray(Runnable[]::new)) l.run();
            });
        }));
        return null;
    }

    /** Loads the full-size cover in the background and hands it over on the Swing thread (null if none). */
    void full(RankedMap song, Consumer<BufferedImage> callback) {
        Thread.ofVirtual().name("cover-full").start(() -> { // never dropped like thumbnail requests
            BufferedImage img = null;
            try {
                img = load(song);
            } catch (RuntimeException | OutOfMemoryError ignored) {
                // placeholder
            }
            BufferedImage result = img;
            SwingUtilities.invokeLater(() -> callback.accept(result));
        });
    }

    /** Forgets the covers in memory and on disk. */
    void clear() throws IOException {
        thumbs.clear();
        failed.clear();
        if (!Files.isDirectory(diskCache)) return;
        try (var files = Files.list(diskCache)) {
            for (Path p : (Iterable<Path>) files::iterator) Files.deleteIfExists(p);
        }
    }

    /** Size of the disk cache in bytes. */
    long diskUsage() {
        if (!Files.isDirectory(diskCache)) return 0;
        try (var files = Files.list(diskCache)) {
            return files.mapToLong(p -> {
                try {
                    return Files.size(p);
                } catch (IOException e) {
                    return 0;
                }
            }).sum();
        } catch (IOException e) {
            return 0;
        }
    }

    // ---------------------------------------------------------------- loading (background)

    private BufferedImage load(RankedMap song) {
        Path cached = diskCache.resolve(song.hash() + ".img");
        try {
            if (Files.isRegularFile(cached)) {
                BufferedImage img = ImageIO.read(cached.toFile());
                if (img != null) return img;
            }
        } catch (IOException | RuntimeException ignored) {
            // download again
        }
        if (!song.coverUrl().startsWith("https://")) return null;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(song.coverUrl()))
                    .timeout(Duration.ofSeconds(20))
                    .header("User-Agent", io.github.marhotiewer.AppPaths.USER_AGENT)
                    .GET().build();
            HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200 || response.body().length > MAX_COVER_BYTES) return null;
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(response.body()));
            if (img == null) return null;
            try {
                Files.createDirectories(diskCache);
                Files.write(cached, response.body());
            } catch (IOException ignored) {
                // still shown, just not cached
            }
            return img;
        } catch (IOException | RuntimeException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /** The centered square crop, smoothly scaled. */
    static BufferedImage scale(BufferedImage image, int pixels) {
        int side = Math.min(image.getWidth(), image.getHeight());
        BufferedImage square = image.getSubimage((image.getWidth() - side) / 2, (image.getHeight() - side) / 2, side, side);
        Image smooth = square.getScaledInstance(pixels, pixels, Image.SCALE_SMOOTH); // area averaging
        BufferedImage out = new BufferedImage(pixels, pixels, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(smooth, 0, 0, null);
        g.dispose();
        return out;
    }
}
