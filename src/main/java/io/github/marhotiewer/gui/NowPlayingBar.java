package io.github.marhotiewer.gui;

import io.github.marhotiewer.MapFinder;
import io.github.marhotiewer.RankedMap;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

import static io.github.marhotiewer.gui.Theme.GAP;
import static io.github.marhotiewer.gui.Theme.MARGIN;
import static io.github.marhotiewer.gui.Theme.px;

/**
 * The song preview that is playing, above the status bar: cover, song, progress, and buttons to
 * queue or request the song, stop it and set the volume. Hidden while nothing plays.
 */
@SuppressWarnings("serial") // Swing components are never serialized here
final class NowPlayingBar extends JPanel {

    private final Ctx ctx;
    private final Track track = new Track();
    private final JButton queue;
    private final JButton copy;
    private final JButton stop;
    private final JButton mute;
    private final JSlider volume = new JSlider(0, 100);
    private int unmutedVolume = 60;
    private int phase; // the equalizer animation
    private final Timer animation = new Timer(110, e -> {
        phase++;
        track.repaint();
    });

    NowPlayingBar(Ctx ctx) {
        super(new BorderLayout(px(Theme.SECTION), 0));
        this.ctx = ctx;
        setOpaque(false);
        setBorder(Theme.pad(10, MARGIN, 10, MARGIN));

        queue = Widgets.button("Queue", Icons.of(Icons.Kind.QUEUE, 16), () -> {
            MapFinder.Pick p = pick();
            if (p != null) MapActions.queue(ctx, List.of(p));
        });
        queue.setToolTipText("Add this map to the stream queue");
        copy = Widgets.primary("Copy !bsr", Icons.of(Icons.Kind.COPY, 16, java.awt.Color.WHITE), () -> {
            RankedMap m = ctx.previews().map();
            if (m == null) return;
            MapFinder.Pick p = pick();
            if (p != null) MapActions.copyRequests(ctx, List.of(p));
            else if (!m.bsrCommand().isEmpty()) MapActions.copy(ctx, m.bsrCommand(), m.bsrCommand());
        });
        stop = Widgets.button("", Icons.of(Icons.Kind.STOP, 16), () -> ctx.previews().stop());
        stop.setToolTipText("Stop the preview (Esc)");
        mute = Widgets.flat("", Icons.of(Icons.Kind.VOLUME, 18), this::toggleMute);
        mute.setToolTipText("Mute");

        volume.setValue(ctx.previews().volume());
        volume.setOpaque(false);
        volume.setFocusable(false);
        volume.setPreferredSize(new Dimension(px(120), px(24)));
        volume.setToolTipText("Preview volume");
        volume.addChangeListener(e -> {
            ctx.previews().setVolume(volume.getValue());
            mute.setIcon(Icons.of(volume.getValue() == 0 ? Icons.Kind.MUTE : Icons.Kind.VOLUME, 18));
        });

        add(track, BorderLayout.CENTER);
        add(Widgets.centered(Widgets.row(GAP, queue, copy, stop, mute, volume)), BorderLayout.EAST);

        ctx.previews().addListener(this::refresh);
        ctx.covers().addListener(track::repaint);
        ctx.state().addListener(change -> {
            if (change == AppState.Change.QUEUE || change == AppState.Change.RESULT) refresh();
        });
        refresh();
    }

    private MapFinder.Pick pick() {
        RankedMap m = ctx.previews().map();
        return m == null ? null : ctx.state().pick(m.mapKey());
    }

    private void toggleMute() {
        if (volume.getValue() > 0) {
            unmutedVolume = volume.getValue();
            volume.setValue(0);
        } else {
            volume.setValue(Math.max(10, unmutedVolume));
        }
    }

    private void refresh() {
        if (volume.getValue() != ctx.previews().volume()) volume.setValue(ctx.previews().volume());
        RankedMap m = ctx.previews().map();
        boolean show = m != null;
        if (show != isVisible()) {
            setVisible(show);
            revalidate();
        }
        boolean playing = ctx.previews().status() == Previews.Status.PLAYING;
        if (playing && !animation.isRunning()) animation.start();
        if (!playing) animation.stop();
        if (show) {
            MapFinder.Pick p = pick();
            queue.setEnabled(p != null && !ctx.state().isQueued(m.mapKey()));
            queue.setText(p != null && ctx.state().isQueued(m.mapKey()) ? "Queued" : "Queue");
            copy.setEnabled(!m.bsrCommand().isEmpty());
        }
        track.repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g;
        g2.setColor(Theme.mix(Theme.sidebar(), Theme.accent(), Theme.isDark() ? 0.08 : 0.05));
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.setColor(Theme.border());
        g2.drawLine(0, 0, getWidth(), 0);
    }

    /** Cover, song and progress; click the cover to stop. */
    private final class Track extends JComponent {
        Track() {
            setPreferredSize(new Dimension(px(400), px(48)));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("Click for the map's details");
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    MapFinder.Pick p = pick();
                    if (p != null) ctx.frame().showDetails(p);
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            RankedMap m = ctx.previews().map();
            if (m == null) return;
            Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
            int size = getHeight();
            Widgets.paintCover(g2, ctx.covers().thumbnail(m), m.hash(), 0, 0, size, px(10));

            int x = size + px(14);
            int eq = px(16);
            paintEqualizer(g2, x, (getHeight() - eq) / 2 - px(8), eq);
            int tx = x + eq + px(8);
            int w = getWidth() - tx;

            g2.setFont(Theme.font(Font.BOLD, 0));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(Theme.text());
            int top = px(2);
            g2.drawString(Theme.ellipsize(m.fullName(), fm, w), tx, top + fm.getAscent());
            g2.setFont(Theme.font(Font.PLAIN, -2));
            FontMetrics fm2 = g2.getFontMetrics();
            g2.setColor(Theme.dim());
            String sub = ctx.previews().status() == Previews.Status.LOADING ? "Loading the preview…"
                    : (m.artist().isEmpty() ? "" : m.artist() + "  ·  ") + m.difficultyLabel() + "  ·  " + Format.stars(m.stars()) + " ★"
                    + (m.bsrCommand().isEmpty() ? "" : "  ·  " + m.bsrCommand());
            g2.drawString(Theme.ellipsize(sub, fm2, w), tx, top + fm.getHeight() + fm2.getAscent());

            // progress, with the time on the right
            long total = ctx.previews().length().toMillis();
            String time = total <= 0 ? "" : Format.length((int) Math.round(ctx.previews().progress() * total / 1000.0))
                    + " / " + Format.length((int) Math.round(total / 1000.0));
            int timeW = fm2.stringWidth("0:00 / 0:00");
            int barY = getHeight() - px(6);
            int barW = Math.max(px(40), w - timeW - px(10));
            g2.setColor(Theme.track());
            g2.fillRoundRect(tx, barY, barW, px(4), px(4), px(4));
            g2.setColor(Theme.accent());
            g2.fillRoundRect(tx, barY, (int) Math.round(barW * ctx.previews().progress()), px(4), px(4), px(4));
            g2.setColor(Theme.dim());
            g2.drawString(time, tx + barW + px(10), barY + px(4));
            g2.dispose();
        }

        /** Four bars bouncing while the preview plays; still while it loads. */
        private void paintEqualizer(Graphics2D g, int x, int y, int size) {
            boolean playing = ctx.previews().status() == Previews.Status.PLAYING;
            int bars = 4;
            int bw = Math.max(2, size / 6);
            int gap = (size - bars * bw) / (bars - 1);
            g.setColor(Theme.accent());
            for (int i = 0; i < bars; i++) {
                double f = playing ? 0.3 + 0.7 * Math.abs(Math.sin((phase + i * 1.7) * 0.9 + i)) : 0.3;
                int h = (int) Math.max(px(3), size * f);
                g.fillRoundRect(x + i * (bw + gap), y + size - h, bw, h, bw, bw);
            }
        }
    }
}
