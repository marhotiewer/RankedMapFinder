package io.github.marhotiewer.gui;

import io.github.marhotiewer.RankedMap;
import io.github.marhotiewer.SongPreview;

import javax.swing.SwingUtilities;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The song preview the whole window shares: what is playing, how far it is, and the volume.
 * Swing thread only; listeners hear about every change (start, progress, stop).
 */
final class Previews {

    enum Status { IDLE, LOADING, PLAYING }

    private final SongPreview player = new SongPreview();
    private final Settings settings;
    private final Controller.Notifier notifier;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private RankedMap map;
    private Status status = Status.IDLE;
    private double progress;
    private Duration length = Duration.ZERO;
    private int generation; // callbacks of a replaced preview are ignored

    Previews(Settings settings, Controller.Notifier notifier) {
        this.settings = settings;
        this.notifier = notifier;
        player.setVolume(settings.volume() / 100.0);
    }

    void addListener(Runnable l) {
        listeners.add(l);
    }

    void removeListener(Runnable l) {
        listeners.remove(l);
    }

    private void fire() {
        for (Runnable l : listeners) l.run();
    }

    /** The map playing or loading, or null. */
    RankedMap map() {
        return status == Status.IDLE ? null : map;
    }

    Status status() {
        return status;
    }

    /** 0..1 */
    double progress() {
        return progress;
    }

    Duration length() {
        return length;
    }

    /** Whether this song's preview is playing or loading (any difficulty: they share it). */
    boolean isActive(RankedMap m) {
        return m != null && status != Status.IDLE && map != null && map.hash().equals(m.hash());
    }

    /** Plays the preview, or stops it if this song is the one playing. */
    void toggle(RankedMap m) {
        if (isActive(m)) stop();
        else play(m);
    }

    void play(RankedMap m) {
        int gen = ++generation;
        map = m;
        status = Status.LOADING;
        progress = 0;
        length = Duration.ZERO;
        fire();
        player.play(m, new SongPreview.Listener() {
            @Override
            public void started(RankedMap played, Duration len) {
                ui(gen, () -> {
                    status = Status.PLAYING;
                    length = len;
                });
            }

            @Override
            public void progress(RankedMap played, double fraction) {
                ui(gen, () -> progress = fraction);
            }

            @Override
            public void stopped(RankedMap played, Exception error) {
                ui(gen, () -> {
                    status = Status.IDLE;
                    progress = 0;
                    if (error != null) {
                        notifier.notify(Toast.Kind.WARNING, "No preview", played.fullName() + ": " + error.getMessage());
                    }
                });
            }
        });
    }

    void stop() {
        generation++;
        player.stop();
        if (status != Status.IDLE) {
            status = Status.IDLE;
            progress = 0;
            fire();
        }
    }

    /** 0..100, remembered. */
    int volume() {
        return settings.volume();
    }

    void setVolume(int volume) {
        settings.setVolume(volume);
        player.setVolume(volume / 100.0);
        fire();
    }

    void close() {
        player.close();
    }

    private void ui(int gen, Runnable r) {
        SwingUtilities.invokeLater(() -> {
            if (gen != generation) return;
            r.run();
            fire();
        });
    }
}
