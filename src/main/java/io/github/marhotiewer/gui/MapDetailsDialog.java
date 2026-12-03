package io.github.marhotiewer.gui;

import io.github.marhotiewer.Category;
import io.github.marhotiewer.MapFinder;
import io.github.marhotiewer.MapFinder.Pick;
import io.github.marhotiewer.MapFinder.RivalScore;
import io.github.marhotiewer.RankedMap;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static io.github.marhotiewer.gui.Theme.GAP;
import static io.github.marhotiewer.gui.Theme.MARGIN;
import static io.github.marhotiewer.gui.Theme.SECTION;
import static io.github.marhotiewer.gui.Theme.px;

/**
 * Everything about one ranked difficulty for the player: cover, facts and ratings, their score
 * and what to expect, every rival who beats them there, and actions (copy !bsr, open, hide).
 */
@SuppressWarnings("serial") // Swing components are never serialized here
final class MapDetailsDialog extends JDialog {

    private static final int COVER = 188;
    private static final String NONE = "–";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault());

    private final Ctx ctx;
    private final Pick pick;
    private final RankedMap map;
    private final CoverView cover = new CoverView();

    MapDetailsDialog(Ctx ctx, Pick pick) {
        super(ctx.frame(), pick.map().fullName(), ModalityType.APPLICATION_MODAL);
        this.ctx = ctx;
        this.pick = pick;
        this.map = pick.map();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JPanel content = new JPanel(new BorderLayout(0, px(SECTION + 4)));
        content.setBorder(Theme.pad(MARGIN));
        content.add(header(), BorderLayout.NORTH);
        JPanel middle = Widgets.transparent(new BorderLayout(0, px(SECTION)));
        middle.add(ladder(), BorderLayout.NORTH);
        middle.add(rivals(), BorderLayout.CENTER);
        content.add(middle, BorderLayout.CENTER);
        content.add(buttons(), BorderLayout.SOUTH);
        setContentPane(content);

        getRootPane().registerKeyboardAction(e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);

        cover.image = ctx.covers().thumbnail(map);
        ctx.covers().full(map, img -> {
            if (img != null) {
                cover.image = CoverCache.scale(img, px(COVER) * 2);
                cover.repaint();
            }
        });

        Runnable repaintCover = cover::repaint;
        ctx.previews().addListener(repaintCover);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                ctx.previews().removeListener(repaintCover);
            }
        });

        pack();
        setMinimumSize(new Dimension(px(640), getHeight()));
        setSize(Math.max(getWidth(), px(820)), getHeight());
        setLocationRelativeTo(ctx.frame());
    }

    // ---------------------------------------------------------------- sections

    private JComponent header() {
        JLabel title = new JLabel(map.name().isEmpty() ? map.hash() : map.name());
        title.setFont(Theme.font(Font.BOLD, 10));
        JLabel sub = Widgets.dim(map.subName());
        JLabel artist = new JLabel(map.artist().isEmpty() ? NONE : map.artist());
        artist.setFont(Theme.font(Font.PLAIN, 2));

        JPanel tags = Widgets.transparent(null);
        tags.setLayout(new javax.swing.BoxLayout(tags, javax.swing.BoxLayout.X_AXIS));
        tags.add(new Widgets.Pill(map.platform().displayName(), Theme.platform(map.platform()), 0));
        tags.add(javax.swing.Box.createHorizontalStrut(px(6)));
        tags.add(new Widgets.Pill(map.difficultyLabel(), MapCells.difficultyColor(map), 0));
        for (String style : map.styleLabel().isEmpty() ? new String[0] : map.styleLabel().split(" / ")) {
            tags.add(javax.swing.Box.createHorizontalStrut(px(6)));
            tags.add(new Widgets.Pill(style, Theme.accent(), 0));
        }
        if (ctx.state().isHidden(map.mapKey())) {
            tags.add(javax.swing.Box.createHorizontalStrut(px(6)));
            tags.add(new Widgets.Pill("Hidden", Theme.dim(), 0));
        }

        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"Mapper", map.mapper().isEmpty() ? NONE : map.mapper()});
        rows.add(new String[]{"Stars", Format.stars(map.stars()) + " ★"
                + (map.hasRatings() ? String.format(Locale.ROOT, "  ·  pass %.1f · acc %.1f · tech %.1f",
                map.passRating(), map.accRating(), map.techRating()) : "")});
        rows.add(new String[]{"Speed", join(Double.isNaN(map.bpm()) || map.bpm() <= 0 ? "" : Format.bpm(map.bpm()) + " BPM",
                Double.isNaN(map.njs()) ? "" : "NJS " + Format.number(Math.round(map.njs() * 10) / 10.0),
                Double.isNaN(map.nps()) ? "" : String.format(Locale.ROOT, "%.1f notes/s", map.nps()),
                map.durationSeconds() > 0 ? Format.length(map.durationSeconds()) : "")});
        int votes = map.upVotes() + map.downVotes();
        rows.add(new String[]{"Votes", votes == 0 ? NONE : Math.round(100.0 * map.upVotes() / votes) + "% liked  ·  "
                + Format.plural(votes, "vote", "votes")});
        rows.add(new String[]{"Your score", !pick.played() ? "Not played yet"
                : join(Format.accuracy(pick.myScore().accuracy()), Format.count(Math.round(pick.myScore().pp())) + " pp",
                pick.myScore().modifiers().isEmpty() ? "" : pick.myScore().modifiers(),
                pick.myScore().timeSet() == null ? "" : DATE.format(pick.myScore().timeSet()))});
        rows.add(new String[]{"Expected", Format.accuracy(pick.expectedAcc())
                + (pick.gain() >= 0.05 ? String.format(Locale.ROOT, "  ·  +%.1f pp to the total", pick.gain()) : "  ·  no pp to gain")});
        rows.add(new String[]{"Key", map.key().isEmpty() ? NONE : map.key() + "  ·  " + map.bsrCommand()});
        rows.add(new String[]{"Hash", map.hash()});

        JPanel facts = Widgets.transparent(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.WEST;
        for (int i = 0; i < rows.size(); i++) {
            c.gridy = i;
            c.gridx = 0;
            c.weightx = 0;
            c.fill = GridBagConstraints.NONE;
            c.insets = new Insets(px(2), 0, px(2), px(SECTION));
            facts.add(Widgets.dim(rows.get(i)[0]), c);
            c.gridx = 1;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.insets = new Insets(px(2), 0, px(2), 0);
            facts.add(selectable(rows.get(i)[1]), c);
        }

        JPanel text = Widgets.column(4, title);
        if (!map.subName().isEmpty()) text.add(sub);
        for (JComponent comp : new JComponent[]{artist, tags}) {
            text.add(javax.swing.Box.createVerticalStrut(px(GAP)));
            comp.setAlignmentX(LEFT_ALIGNMENT);
            text.add(comp);
        }
        text.add(javax.swing.Box.createVerticalStrut(px(SECTION)));
        facts.setAlignmentX(LEFT_ALIGNMENT);
        text.add(facts);

        JPanel header = Widgets.transparent(new BorderLayout(px(MARGIN), 0));
        JPanel coverColumn = Widgets.transparent(new BorderLayout());
        coverColumn.add(cover, BorderLayout.NORTH);
        header.add(coverColumn, BorderLayout.WEST);
        header.add(text, BorderLayout.CENTER);
        return header;
    }

    /** Every rival with a better score here: rank, accuracy, pp and what matching them is worth. */
    private JComponent rivals() {
        MapFinder.Result result = ctx.state().result();
        JPanel grid = Widgets.transparent(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(px(3), 0, px(3), px(SECTION));
        String[] heads = {"Rival", "Rank", "Accuracy", "pp", "+pp if matched", ""};
        for (int i = 0; i < heads.length; i++) {
            c.gridx = i;
            c.gridy = 0;
            c.weightx = i == heads.length - 1 ? 1 : 0;
            grid.add(Widgets.small(heads[i]), c);
        }
        int y = 0;
        double myPp = pick.played() ? pick.myScore().pp() : 0;
        for (RivalScore r : pick.rivals()) {
            c.gridy = ++y;
            c.weightx = 0;
            c.gridx = 0;
            c.anchor = GridBagConstraints.WEST;
            c.insets = new Insets(px(3), 0, px(3), px(SECTION));
            JLabel name = new JLabel(r.rival().name());
            name.setFont(Theme.font(Font.BOLD, 0));
            grid.add(name, c);
            c.gridx = 1;
            grid.add(Widgets.dim("#" + Format.count(r.rival().rank())
                    + (r.sameCountry() && r.rival().countryRank() > 0 ? "  ·  #" + Format.count(r.rival().countryRank()) + " " + r.rival().country() : "")), c);
            c.gridx = 2;
            grid.add(new JLabel(Format.accuracy(r.score().accuracy())), c);
            c.gridx = 3;
            grid.add(new JLabel(Format.count(Math.round(r.score().pp()))), c);
            c.gridx = 4;
            double gain = result == null ? 0 : result.skill().gain(myPp, r.score().pp());
            JLabel g = new JLabel(gain >= 0.05 ? String.format(Locale.ROOT, "+%.1f pp", gain) : NONE);
            if (gain >= 0.05) g.setForeground(Charts.good());
            grid.add(g, c);
            c.gridx = 5;
            c.weightx = 1;
            c.anchor = GridBagConstraints.EAST;
            c.insets = new Insets(px(3), 0, px(3), 0);
            grid.add(Widgets.flat("Profile", Icons.of(Icons.Kind.LINK, 14), () -> MapActions.browse(ctx, r.rival().profileUrl())), c);
        }
        if (pick.rivals().isEmpty()) {
            c.gridy = 1;
            c.gridx = 0;
            c.gridwidth = heads.length;
            grid.add(Widgets.dim("None of the loaded rivals has a better score on this map."), c);
        }
        JPanel wrap = Widgets.transparent(new BorderLayout());
        wrap.add(grid, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(wrap);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        int rows = Math.max(1, pick.rivals().size()) + 1;
        scroll.setPreferredSize(new Dimension(px(500), Math.min(px(36) * rows + px(8), px(300))));

        String why = result == null ? "" : Category.TOP_PICKS.reason(pick, result);
        return Widgets.card("Rivals ahead here", why.isEmpty() ? null : Widgets.dim(why), scroll);
    }

    /**
     * What the map adds at accuracies around the expected one, as bars, and the accuracy that
     * would pass the next rival with this map alone.
     */
    private JComponent ladder() {
        MapFinder.Result result = ctx.state().result();
        List<double[]> steps = new ArrayList<>(); // {accuracy, gain}
        String target = "";
        if (result != null) {
            // around the expected accuracy in steps of 0.5%; when the player's own score is
            // already better, from just above it in steps of 0.25%, as only those gain anything
            boolean beyond = pick.played() && pick.myScore().accuracy() >= pick.expectedAcc();
            double step = beyond ? 0.0025 : 0.005;
            double first = beyond ? Math.ceil(pick.myScore().accuracy() / step + 1e-6) * step
                    : pick.expectedAcc() - 3 * step;
            for (int k = 0; k < 9; k++) {
                double acc = Math.round((first + k * step) * 10000) / 10000.0;
                if (acc > 0.995 + 1e-9) break;
                if (acc < 0.6) continue;
                steps.add(new double[]{acc, gainAt(result, acc)});
            }
            io.github.marhotiewer.PlayerApi.Player me = result.player();
            io.github.marhotiewer.PlayerApi.Player next = result.rivals().stream().filter(r -> r.pp() > me.pp())
                    .min(java.util.Comparator.comparingDouble(io.github.marhotiewer.PlayerApi.Player::pp)).orElse(null);
            if (next != null) {
                double gap = next.pp() - me.pp();
                double need = accuracyFor(result, gap);
                target = Double.isNaN(need) ? "Not enough to pass " + next.name() + " on its own"
                        : "Pass " + next.name() + " with " + Format.accuracy(need);
            }
            if (steps.stream().allMatch(st -> st[1] < 0.05) && pick.played()) {
                target = "Your " + Format.accuracy(pick.myScore().accuracy()) + " is already better than these";
            }
        }
        return Widgets.card("What each accuracy is worth", target.isEmpty() ? null : Widgets.dim(target),
                new Ladder(steps, pick.expectedAcc()));
    }

    /** The total pp gained by a score with this accuracy here (scaled from the real score if played). */
    private double gainAt(MapFinder.Result result, double acc) {
        double myPp = pick.played() ? pick.myScore().pp() : 0;
        double pp = result.skill().ppAt(map, acc);
        if (pick.played()) {
            double atMine = result.skill().ppAt(map, pick.myScore().accuracy());
            if (atMine > 0) pp = myPp * pp / atMine;
        }
        return Double.isNaN(pp) ? 0 : result.skill().gain(myPp, pp);
    }

    /** The lowest accuracy that gains this much, or NaN if even 99.5% does not. */
    private double accuracyFor(MapFinder.Result result, double gain) {
        if (gainAt(result, 0.995) < gain) return Double.NaN;
        double lo = 0.6;
        double hi = 0.995;
        for (int i = 0; i < 30; i++) {
            double mid = (lo + hi) / 2;
            if (gainAt(result, mid) >= gain) hi = mid; else lo = mid;
        }
        return hi;
    }

    /** Bars of the pp gained per accuracy; the expected accuracy is highlighted. */
    private static final class Ladder extends JComponent {
        private final List<double[]> steps;
        private final double expected;

        Ladder(List<double[]> steps, double expected) {
            this.steps = steps;
            this.expected = expected;
            setPreferredSize(new Dimension(px(500), px(steps.isEmpty() ? 24 : 96)));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
            g2.setFont(Theme.font(Font.PLAIN, -2));
            java.awt.FontMetrics fm = g2.getFontMetrics();
            if (steps.isEmpty()) {
                g2.setColor(Theme.dim());
                g2.drawString("Load the player to see this.", 0, fm.getAscent());
                g2.dispose();
                return;
            }
            double max = Math.max(1, steps.stream().mapToDouble(s -> s[1]).max().orElse(1));
            int n = steps.size();
            int slot = getWidth() / n;
            int barW = Math.min(px(54), slot - px(10));
            int bottom = getHeight() - fm.getHeight() - px(4);
            int top = fm.getHeight() + px(2);
            Color green = Charts.good();
            for (int i = 0; i < n; i++) {
                double acc = steps.get(i)[0];
                double gain = steps.get(i)[1];
                boolean isExpected = Math.abs(acc - expected) < 1e-4;
                int x = i * slot + (slot - barW) / 2;
                int h = (int) Math.round((bottom - top) * gain / max);
                g2.setColor(isExpected ? Theme.accent() : Theme.withAlpha(Theme.accent(), Theme.isDark() ? 90 : 70));
                if (gain < 0.05) g2.setColor(Theme.track());
                g2.fillRoundRect(x, bottom - Math.max(px(3), h), barW, Math.max(px(3), h), px(6), px(6));
                String value = gain >= 0.05 ? "+" + String.format(Locale.ROOT, "%.1f", gain) : "0";
                g2.setColor(gain >= 0.05 ? green : Theme.dim());
                g2.setFont(Theme.font(Font.BOLD, -2));
                Theme.drawCentered(g2, value, i * slot, bottom - Math.max(px(3), h) - fm.getHeight() - px(2), slot, fm.getHeight());
                g2.setFont(Theme.font(isExpected ? Font.BOLD : Font.PLAIN, -2));
                g2.setColor(isExpected ? Theme.text() : Theme.dim());
                String label = Math.abs(acc * 1000 - Math.rint(acc * 1000)) < 1e-6 ? "%.1f%%" : "%.2f%%";
                Theme.drawCentered(g2, String.format(Locale.ROOT, label, acc * 100), i * slot, bottom + px(4), slot, fm.getHeight());
            }
            g2.dispose();
        }
    }

    private JComponent buttons() {
        JPanel left = Widgets.row(GAP);
        left.add(Widgets.flat("BeatSaver", Icons.of(Icons.Kind.LINK, 14), () -> MapActions.openBeatSaver(ctx, map)));
        left.add(javax.swing.Box.createHorizontalStrut(px(GAP)));
        left.add(Widgets.flat(map.platform().displayName() + " leaderboard", Icons.of(Icons.Kind.LINK, 14),
                () -> MapActions.openLeaderboard(ctx, map)));

        boolean hidden = ctx.state().isHidden(map.mapKey());
        JButton hide = Widgets.button(hidden ? "Show again" : "Hide", Icons.of(hidden ? Icons.Kind.SHOW : Icons.Kind.HIDE, 16), () -> {
            ctx.controller().hide(List.of(map.mapKey()), !hidden);
            dispose();
        });
        JButton copy = Widgets.primary("Copy !bsr", Icons.of(Icons.Kind.COPY, 16, Color.WHITE),
                () -> MapActions.copyRequests(ctx, List.of(pick)));
        boolean queued = ctx.state().isQueued(map.mapKey());
        JButton queue = Widgets.button(queued ? "Queued" : "Queue", Icons.of(Icons.Kind.QUEUE, 16), () -> {
            MapActions.queue(ctx, List.of(pick));
            dispose();
        });
        queue.setEnabled(!queued);
        JButton preview = Widgets.button("Preview", Icons.of(Icons.Kind.PLAY, 16), () -> ctx.previews().toggle(map));
        Runnable previewLabel = () -> {
            boolean on = ctx.previews().isActive(map);
            preview.setText(on ? "Stop" : "Preview");
            preview.setIcon(Icons.of(on ? Icons.Kind.STOP : Icons.Kind.PLAY, 16));
        };
        previewLabel.run();
        ctx.previews().addListener(previewLabel);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                ctx.previews().removeListener(previewLabel);
            }
        });
        copy.setEnabled(!map.key().isEmpty());
        JButton close = Widgets.button("Close", null, this::dispose);
        getRootPane().setDefaultButton(copy);
        // focus the button, not the first selectable value (which would show a text cursor)
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowOpened(java.awt.event.WindowEvent e) {
                copy.requestFocusInWindow();
            }
        });

        JPanel bar = Widgets.transparent(new BorderLayout(px(SECTION), 0));
        bar.add(left, BorderLayout.WEST);
        bar.add(Widgets.row(GAP, preview, hide, queue, copy, close), BorderLayout.EAST);
        return bar;
    }

    private static String join(String... parts) {
        List<String> list = new ArrayList<>();
        for (String p : parts) if (p != null && !p.isEmpty()) list.add(p);
        return list.isEmpty() ? NONE : String.join("  ·  ", list);
    }

    /** Read-only but selectable, so values can be copied; looks like a plain label. */
    private static JTextField selectable(String text) {
        JTextField field = new JTextField(text, 30);
        field.setEditable(false);
        field.setOpaque(false);
        field.setBorder(BorderFactory.createEmptyBorder());
        field.setCaretPosition(0);
        return field;
    }

    /** The cover as a large rounded tile with a play button; a placeholder until it has loaded. */
    private final class CoverView extends JComponent {
        BufferedImage image;

        CoverView() {
            Dimension d = new Dimension(px(COVER), px(COVER));
            setPreferredSize(d);
            setMinimumSize(d);
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            setToolTipText("Play the song's preview");
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mousePressed(java.awt.event.MouseEvent e) {
                    ctx.previews().toggle(map);
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            int size = Math.min(getWidth(), getHeight());
            Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
            Widgets.paintCover(g2, image, map.hash(), 0, 0, size, px(18));
            boolean active = ctx.previews().isActive(map);
            MapCells.paintPlayButton(g2, size / 2, size / 2, px(28), active, active ? ctx.previews().progress() : -1,
                    ctx.previews().status() == Previews.Status.LOADING);
            g2.dispose();
        }
    }
}
