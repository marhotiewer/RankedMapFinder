package io.github.marhotiewer;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.BitstreamException;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.DecoderException;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Plays the short song previews BeatSaver keeps for every map ({@link RankedMap#previewUrl()}),
 * one at a time: playing another stops the current one.
 *
 * Previews are MP3 files, which Java Sound cannot play by itself, so they are decoded with
 * JLayer and written to the sound card as plain samples; that also makes the volume exact and
 * lets a fade-out end the preview without a click. Recently played previews stay in memory, so
 * playing one again starts at once.
 *
 * Listener callbacks run on the playback thread; hop to the UI thread inside them.
 */
public final class SongPreview implements AutoCloseable {

    /** What a preview is doing. Every method has a default, so implement only what you show. */
    public interface Listener {
        /** The preview is being downloaded. */
        default void loading(RankedMap map) { }

        /** Sound is coming out; the preview lasts this long. */
        default void started(RankedMap map, Duration length) { }

        /** How far it is, 0..1, a few times per second. */
        default void progress(RankedMap map, double fraction) { }

        /**
         * It ended, was stopped or replaced ({@code error} null), or failed: no sound device,
         * no preview for this map, no internet.
         */
        default void stopped(RankedMap map, Exception error) { }
    }

    /** Decoded audio: interleaved 16-bit samples. */
    record Pcm(int sampleRate, int channels, short[] samples) {
        int frames() {
            return samples.length / Math.max(1, channels);
        }

        Duration length() {
            return Duration.ofMillis(Math.round(frames() * 1000.0 / Math.max(1, sampleRate)));
        }
    }

    private static final int CACHED = 24;
    private static final double FADE_SECONDS = 0.35;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final Map<String, byte[]> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
            return size() > CACHED;
        }
    };

    private volatile double volume = 0.6;
    private Playback playing; // guarded by this
    private RankedMap current; // guarded by this

    /**
     * One preview being played. Stopping it does not rely on interrupting the thread alone: on
     * Windows, writing to a sound line swallows the interrupt, so the music would play on. The
     * flag is checked between chunks, and stopping the line also ends a write that is waiting.
     */
    private static final class Playback {
        final Thread thread;
        volatile boolean stopped;
        volatile SourceDataLine line;

        Playback(Runnable body) {
            thread = new Thread(body, "song-preview");
            thread.setDaemon(true);
        }

        void stop() {
            stopped = true;
            thread.interrupt(); // ends a download that is still running
            SourceDataLine l = line;
            if (l != null) {
                l.stop();
                l.flush();
            }
        }
    }

    /** Volume 0..1 (perceived loudness: it is squared before the samples are scaled). */
    public void setVolume(double volume) {
        this.volume = Math.max(0, Math.min(1, volume));
    }

    public double volume() {
        return volume;
    }

    /** The map whose preview is playing or loading, or null. */
    public synchronized RankedMap current() {
        return current;
    }

    /** Stops what is playing and plays this map's preview. */
    public synchronized void play(RankedMap map, Listener listener) {
        stop();
        Listener l = listener != null ? listener : new Listener() { };
        current = map;
        Playback[] self = new Playback[1];
        Playback p = new Playback(() -> run(map, l, self[0]));
        self[0] = p;
        playing = p;
        p.thread.start();
    }

    /** Plays the preview, or stops it when it is the one playing. */
    public synchronized void toggle(RankedMap map, Listener listener) {
        if (current != null && current.hash().equals(map.hash())) stop();
        else play(map, listener);
    }

    /** Stops the preview, if any. Its listener gets {@link Listener#stopped}. */
    public synchronized void stop() {
        if (playing != null) playing.stop();
        playing = null;
        current = null;
    }

    @Override
    public void close() {
        stop();
        http.close();
    }

    // ---------------------------------------------------------------- playback thread

    private void run(RankedMap map, Listener l, Playback self) {
        Exception error = null;
        try {
            safe(() -> l.loading(map));
            Pcm pcm = decode(download(map.previewUrl()));
            if (self.stopped) throw new InterruptedException();
            play(pcm, map, l, self);
        } catch (InterruptedException e) {
            // stopped or replaced
        } catch (IOException | LineUnavailableException | RuntimeException e) {
            if (!self.stopped) { // a stop can make the download or the line fail: that is no error
                error = e instanceof LineUnavailableException || e instanceof IllegalArgumentException
                        ? new IOException("No sound device to play the preview on", e) : e;
            }
        } finally {
            synchronized (this) {
                if (playing == self) {
                    playing = null;
                    current = null;
                }
            }
            Exception e = error;
            safe(() -> l.stopped(map, e));
        }
    }

    private byte[] download(String url) throws IOException, InterruptedException {
        synchronized (cache) {
            byte[] cached = cache.get(url);
            if (cached != null) return cached;
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", AppPaths.USER_AGENT)
                .build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() == 404) throw new IOException("BeatSaver has no preview for this map");
        if (response.statusCode() / 100 != 2) throw new IOException("BeatSaver answered " + response.statusCode());
        byte[] body = response.body();
        synchronized (cache) {
            cache.put(url, body);
        }
        return body;
    }

    /** Decodes a whole MP3 file. */
    static Pcm decode(byte[] mp3) throws IOException {
        Bitstream in = new Bitstream(new ByteArrayInputStream(mp3));
        Decoder decoder = new Decoder();
        ByteArrayOutputStream out = new ByteArrayOutputStream(mp3.length * 12);
        int rate = 0;
        int channels = 0;
        try {
            Header header;
            while ((header = in.readFrame()) != null) {
                SampleBuffer frame = (SampleBuffer) decoder.decodeFrame(header, in);
                if (rate == 0) {
                    rate = frame.getSampleFrequency();
                    channels = frame.getChannelCount();
                }
                short[] buf = frame.getBuffer();
                int n = frame.getBufferLength();
                for (int i = 0; i < n; i++) {
                    out.write(buf[i] & 0xFF);
                    out.write((buf[i] >> 8) & 0xFF);
                }
                in.closeFrame();
            }
        } catch (BitstreamException | DecoderException | ArrayIndexOutOfBoundsException e) {
            if (out.size() == 0) throw new IOException("Not a playable MP3 file", e);
            // a damaged frame near the end: play what was decoded
        } finally {
            try {
                in.close();
            } catch (BitstreamException ignored) {
                // nothing to release
            }
        }
        if (out.size() == 0) throw new IOException("Not a playable MP3 file");
        byte[] bytes = out.toByteArray();
        short[] samples = new short[bytes.length / 2];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = (short) ((bytes[2 * i] & 0xFF) | (bytes[2 * i + 1] << 8));
        }
        return new Pcm(rate, Math.max(1, channels), samples);
    }

    private void play(Pcm pcm, RankedMap map, Listener l, Playback self) throws LineUnavailableException, InterruptedException {
        AudioFormat format = new AudioFormat(pcm.sampleRate(), 16, pcm.channels(), true, false);
        SourceDataLine line = AudioSystem.getSourceDataLine(format);
        line.open(format, pcm.sampleRate() * pcm.channels() / 5 * 2); // a 100 ms buffer: Stop is instant
        self.line = line;
        try {
            if (self.stopped) throw new InterruptedException(); // stopped while the line opened
            line.start();
            safe(() -> l.started(map, pcm.length()));
            int frames = pcm.frames();
            int chunk = pcm.sampleRate() / 20; // 50 ms
            byte[] buf = new byte[chunk * pcm.channels() * 2];
            long lastReport = 0;
            for (int frame = 0; frame < frames; frame += chunk) {
                if (self.stopped) throw new InterruptedException();
                int n = Math.min(chunk, frames - frame);
                int bytes = fill(pcm, frame, n, buf, volume * volume);
                line.write(buf, 0, bytes);
                long now = System.nanoTime();
                if (now - lastReport > 100_000_000L) {
                    lastReport = now;
                    double done = Math.min(1, (double) line.getLongFramePosition() / frames);
                    safe(() -> l.progress(map, done));
                }
            }
            if (self.stopped) throw new InterruptedException();
            line.drain();
            safe(() -> l.progress(map, 1));
        } finally {
            self.line = null;
            line.stop();
            line.flush();
            line.close();
        }
    }

    /** Copies frames into the buffer as little-endian bytes, scaled by the gain and the fades. */
    static int fill(Pcm pcm, int firstFrame, int frames, byte[] into, double gain) {
        int ch = pcm.channels();
        int total = pcm.frames();
        double fade = FADE_SECONDS * pcm.sampleRate();
        int o = 0;
        for (int f = firstFrame; f < firstFrame + frames; f++) {
            double g = gain * Math.min(1, Math.min((f + 1) / (fade / 4), (total - f) / fade));
            for (int c = 0; c < ch; c++) {
                int v = (int) Math.round(pcm.samples()[f * ch + c] * g);
                v = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, v));
                into[o++] = (byte) v;
                into[o++] = (byte) (v >> 8);
            }
        }
        return o;
    }

    private static void safe(Runnable callback) {
        try {
            callback.run();
        } catch (RuntimeException ignored) {
            // a listener's mistake never stops the sound
        }
    }
}
