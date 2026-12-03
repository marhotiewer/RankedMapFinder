package io.github.marhotiewer;

import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;

class SongPreviewTest {

    private static byte[] sine() throws Exception {
        try (InputStream in = SongPreviewTest.class.getResourceAsStream("/sine-440hz.mp3")) {
            assertNotNull(in);
            return in.readAllBytes();
        }
    }

    @Test
    void decodesAnMp3ToSamples() throws Exception {
        SongPreview.Pcm pcm = SongPreview.decode(sine());
        assertEquals(44100, pcm.sampleRate());
        assertEquals(2, pcm.channels());
        // half a second (the encoder adds a little padding)
        assertEquals(500, pcm.length().toMillis(), 80);

        // a 440 Hz tone crosses zero 880 times a second
        int crossings = 0;
        int from = pcm.frames() / 5;
        int to = pcm.frames() * 4 / 5;
        for (int f = from + 1; f < to; f++) {
            if ((pcm.samples()[(f - 1) * 2] < 0) != (pcm.samples()[f * 2] < 0)) crossings++;
        }
        double seconds = (to - from) / 44100.0;
        assertEquals(880, crossings / seconds, 20);
    }

    @Test
    void refusesWhatIsNotAnMp3() {
        assertThrows(java.io.IOException.class, () -> SongPreview.decode("<html>not found</html>".getBytes()));
    }

    @Test
    void scalesTheVolumeAndFadesInAndOut() {
        short[] samples = new short[44100];
        java.util.Arrays.fill(samples, (short) 10000);
        SongPreview.Pcm pcm = new SongPreview.Pcm(44100, 1, samples);
        byte[] buf = new byte[samples.length * 2];
        SongPreview.fill(pcm, 0, samples.length, buf, 0.5);
        java.util.function.IntUnaryOperator at = i -> (short) ((buf[2 * i] & 0xFF) | (buf[2 * i + 1] << 8));
        assertEquals(5000, at.applyAsInt(22050), 1, "half volume in the middle");
        assertTrue(at.applyAsInt(0) < 100, "fades in");
        assertTrue(at.applyAsInt(samples.length - 1) < 100, "fades out");
    }

    @Test
    void previewsComeFromBeatSaver() {
        RankedMap m = RankedListCacheTest.map(Platform.SCORESABER, "ABC123", 9, Double.NaN);
        assertEquals("https://cdn.beatsaver.com/abc123.mp3", m.previewUrl());
    }
}
