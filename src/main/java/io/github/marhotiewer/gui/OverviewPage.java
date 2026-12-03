package io.github.marhotiewer.gui;

import io.github.marhotiewer.Category;
import io.github.marhotiewer.MapFinder;
import io.github.marhotiewer.MapFinder.Pick;
import io.github.marhotiewer.PlayerApi.Player;
import io.github.marhotiewer.SkillProfile;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Locale;

import static io.github.marhotiewer.gui.Theme.GAP;
import static io.github.marhotiewer.gui.Theme.SECTION;
import static io.github.marhotiewer.gui.Theme.px;

/**
 * The player at a glance: rank and pp, the star range they are comfortable in, how far the
 * rivals are ahead, the ranked maps by stars (played or not) and the best picks right now.
 */
@SuppressWarnings("serial") // Swing components are never serialized here
final class OverviewPage extends Page {

    private static final int STAR_BUCKETS = 15; // 0-1 ... 13-14, 14+

    // hero
    private final Widgets.Ring ring = new Widgets.Ring(168);
    private final JLabel heroTitle = Widgets.title("");
    private final JLabel heroText = Widgets.dim("");
    private final JButton heroPrimary;
    private final JButton heroSecondary;

    // comfort zone
    private final JLabel rangeValue = Widgets.number("–");
    private final JLabel rangeText = Widgets.dim(" ");
    private final JLabel rangeText2 = Widgets.dim(" ");

    // stat cards
    private final JLabel gainValue = Widgets.number("–");
    private final JLabel gainText = Widgets.dim(" ");
    private final JLabel rivalValue = Widgets.number("–");
    private final JLabel rivalText = Widgets.dim(" ");
    private final Widgets.Meter rivalMeter = new Widgets.Meter(Theme::accent);
    private final JLabel poolValue = Widgets.number("–");
    private final JLabel poolText = Widgets.dim(" ");
    private final Widgets.Meter poolMeter = new Widgets.Meter(() -> Theme.platform(platformShown()));

    private final StarChart chart = new StarChart();
    private final JPanel topPicks = Widgets.transparent(new GridLayout(1, 0, px(SECTION - 4), 0));

    private final Timer refresh = new Timer(120, e -> rebuild());

    OverviewPage(Ctx ctx) {
        super(ctx);
        refresh.setRepeats(false);
        heroPrimary = Widgets.primary("Choose player", Icons.of(Icons.Kind.USER, 16, Color.WHITE), this::primaryAction);
        heroSecondary = Widgets.button("Open profile", Icons.of(Icons.Kind.LINK, 16), () -> {
            MapFinder.Result r = ctx.state().result();
            if (r != null) MapActions.browse(ctx, r.player().profileUrl());
        });

        ColumnsLayout columns = new ColumnsLayout(3, px(SECTION));
        JPanel grid = new Widgets.WidthTrackingPanel(columns);
        grid.setBorder(Theme.pad(4, Theme.MARGIN, Theme.MARGIN, Theme.MARGIN));
        columns.row(grid, 2, hero(), 1, stat("Comfort zone", rangeValue, null, rangeText, rangeText2));
        columns.row(grid, 1, stat("Pp to gain", gainValue, null, gainText),
                1, stat("Next rival", rivalValue, rivalMeter, rivalText),
                1, stat("Ranked maps in range", poolValue, poolMeter, poolText));
        columns.row(grid, 3, Widgets.card("Ranked maps by star rating", chartLegend(), chart));
        JButton all = Widgets.flat("See all", Icons.of(Icons.Kind.TARGET, 14), () -> ctx.frame().showPage(MapsPage.class));
        columns.row(grid, 3, Widgets.card("Top picks right now", all, topPicks));

        add(Widgets.scroll(grid), BorderLayout.CENTER);

        ctx.state().addListener(change -> {
            if (!refresh.isRunning()) refresh.start();
            if (change == AppState.Change.JOB) updateHeroButtons();
        });
        ctx.covers().addListener(topPicks::repaint);
        rebuild();
    }

    @Override
    String title() {
        return "Overview";
    }

    @Override
    String subtitle() {
        MapFinder.Result r = ctx.state().result();
        return r == null ? "The player you find maps for" : r.player().name() + " on " + r.request().platform().displayName();
    }

    @Override
    void shown() {
        rebuild(); // "loaded 5 minutes ago" stays current
    }

    private io.github.marhotiewer.Platform platformShown() {
        MapFinder.Result r = ctx.state().result();
        return r != null ? r.request().platform() : ctx.settings().platform();
    }

    // ---------------------------------------------------------------- sections

    private JComponent hero() {
        JPanel text = Widgets.column(GAP, heroTitle, heroText, Widgets.row(GAP, heroPrimary, heroSecondary));
        heroText.setFont(Theme.font(Font.PLAIN, 1));
        JPanel textColumn = Widgets.transparent(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.WEST;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        textColumn.add(text, c);

        Widgets.Card card = new Widgets.Card(new BorderLayout(px(28), 0));
        card.setBorder(Theme.pad(22, 22, 22, 22));
        card.add(ring, BorderLayout.WEST);
        card.add(textColumn, BorderLayout.CENTER);
        return card;
    }

    private static JComponent stat(String title, JLabel value, JComponent meter, JLabel... lines) {
        JPanel body = Widgets.transparent(null);
        body.setLayout(new javax.swing.BoxLayout(body, javax.swing.BoxLayout.Y_AXIS));
        java.util.List<JComponent> items = new java.util.ArrayList<>();
        items.add(value);
        if (meter != null) items.add(meter);
        items.addAll(java.util.Arrays.asList(lines));
        JPanel column = Widgets.column(6, items.toArray(JComponent[]::new));
        JPanel wrap = Widgets.transparent(new BorderLayout());
        wrap.add(column, BorderLayout.NORTH);
        return Widgets.card(title, null, wrap);
    }

    private JComponent chartLegend() {
        return Widgets.row(SECTION, legend("Played", Theme::accent), legend("Not played", Theme::track),
                legend("Comfort zone", () -> Theme.withAlpha(Theme.accent(), Theme.isDark() ? 40 : 28)));
    }

    private static JComponent legend(String text, java.util.function.Supplier<Color> color) {
        JLabel l = Widgets.small(text);
        l.setIcon(new javax.swing.Icon() {
            @Override
            public void paintIcon(java.awt.Component c, Graphics g, int x, int y) {
                Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
                g2.setColor(color.get());
                g2.fillRoundRect(x, y, px(10), px(10), px(4), px(4));
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return px(10);
            }

            @Override
            public int getIconHeight() {
                return px(10);
            }
        });
        l.setIconTextGap(px(6));
        return l;
    }

    // ---------------------------------------------------------------- refresh

    private void rebuild() {
        AppState s = ctx.state();
        MapFinder.Result r = s.result();
        if (r == null) {
            boolean hasPlayer = ctx.controller().hasPlayer();
            ring.set(0, "–", hasPlayer && s.busy() ? "loading" : "no player");
            heroTitle.setText(hasPlayer ? ctx.settings().playerName(ctx.settings().platform()) : "Welcome to RankedMapFinder");
            heroText.setText("<html>" + (!hasPlayer
                    ? "Choose the player to find ranked maps for: maps to gain pp on, maps the players just above them beat"
                    + " them on, tech maps, challenges and fan favourites."
                    : s.busy() ? "Loading their scores, the ranked list and the players ranked just above them…"
                    : "Press Refresh to load their maps.") + "</html>");
            for (JLabel l : new JLabel[]{rangeValue, gainValue, rivalValue, poolValue}) l.setText("–");
            for (JLabel l : new JLabel[]{rangeText, rangeText2, gainText, rivalText, poolText}) l.setText(" ");
            rivalMeter.setFraction(0);
            poolMeter.setFraction(0);
            chart.update(null, null);
            rebuildTopPicks(List.of());
            updateHeroButtons();
            revalidate();
            repaint();
            return;
        }

        Player p = r.player();
        SkillProfile skill = r.skill();
        ring.set(p.averageAccuracy(), p.averageAccuracy() > 0 ? Format.accuracy(p.averageAccuracy()) : "–", "avg accuracy");
        heroTitle.setText(p.name());
        heroText.setText("<html>#" + Format.count(p.rank()) + " global"
                + (p.countryRank() > 0 && !p.country().isEmpty() ? "  ·  #" + Format.count(p.countryRank()) + " in " + p.country() : "")
                + "  ·  " + Format.count(Math.round(p.pp())) + " pp<br>"
                + Format.plural(skill.scoreCount(), "ranked score", "ranked scores") + " on " + r.request().platform().displayName()
                + "  ·  loaded " + Format.ago(r.loadedAt()) + "</html>");
        updateHeroButtons();

        // comfort zone
        Category.Filter f = s.filter();
        rangeValue.setText(Format.stars(skill.comfortFloor()) + " – " + Format.stars(skill.peakStars()) + " ★");
        rangeText.setText("Usually " + Format.stars(skill.typicalStars()) + " ★  ·  expects "
                + Format.accuracy(skill.expectedAccuracy(skill.typicalStars())) + " there");
        rangeText2.setText("Suggesting " + Format.stars(f.minStars()) + " to " + Format.stars(f.maxStars()) + " ★"
                + (Double.isNaN(s.minStarsSetting()) && Double.isNaN(s.maxStarsSetting()) ? "" : " (your choice)"));

        // pp to gain: the top 10 picks' gains, as if each were the only new score
        List<Pick> inRange = r.picks().stream().filter(x -> x.map().stars() >= f.minStars() && x.map().stars() <= f.maxStars())
                .filter(x -> !s.isHidden(x.map().mapKey())).toList();
        List<Pick> gains = inRange.stream().filter(x -> x.gain() >= 0.05)
                .sorted(java.util.Comparator.comparingDouble(Pick::gain).reversed()).toList();
        if (gains.isEmpty()) {
            gainValue.setText("–");
            gainText.setText("No expected gains in this range");
        } else {
            gainValue.setText("+" + String.format(Locale.ROOT, "%.1f", gains.getFirst().gain()) + " pp");
            gainText.setText("Best single map  ·  " + Format.plural(gains.size(), "map", "maps") + " with pp to gain");
        }

        // next rival
        Player next = r.rivals().stream().filter(x -> x.pp() > p.pp()).min(java.util.Comparator.comparingDouble(Player::pp)).orElse(null);
        if (next == null) {
            rivalValue.setText("–");
            rivalText.setText(r.rivals().isEmpty() ? "No rivals loaded" : "Nobody loaded is ahead");
            rivalMeter.setFraction(0);
        } else {
            double gap = next.pp() - p.pp();
            rivalValue.setText("+" + String.format(Locale.ROOT, "%.1f", gap) + " pp");
            rivalText.setText("to pass " + next.name() + " (#" + Format.count(next.rank()) + ")");
            double best = gains.isEmpty() ? 0 : gains.getFirst().gain();
            rivalMeter.setFraction(gap <= 0 ? 1 : best / gap); // how much of the gap the best map closes
            rivalMeter.setToolTipText("How much of the gap the best map closes");
        }

        // the ranked pool in range
        long played = inRange.stream().filter(Pick::played).count();
        poolValue.setText(Format.count(played) + " / " + Format.count(inRange.size()));
        poolMeter.setFraction(inRange.isEmpty() ? 0 : (double) played / inRange.size());
        poolText.setText("played  ·  ranked list from " + Format.ago(r.rankedListAt()));

        chart.update(r, s);
        rebuildTopPicks(Category.TOP_PICKS.select(r, f));
        revalidate();
        repaint();
    }

    private void updateHeroButtons() {
        boolean busy = ctx.state().busy();
        boolean loaded = ctx.state().hasResult();
        heroPrimary.setText(loaded ? "Find maps" : ctx.controller().hasPlayer() ? "Load maps" : "Choose player");
        heroPrimary.setIcon(Icons.of(loaded ? Icons.Kind.TARGET : ctx.controller().hasPlayer() ? Icons.Kind.SYNC : Icons.Kind.USER,
                16, Color.WHITE));
        heroPrimary.setEnabled(loaded || !busy);
        heroSecondary.setVisible(loaded);
        Widgets.restylePrimary(heroPrimary);
    }

    private void primaryAction() {
        if (ctx.state().hasResult()) ctx.frame().showPage(MapsPage.class);
        else if (ctx.controller().hasPlayer()) ctx.controller().load(false);
        else ctx.frame().choosePlayer(ctx.settings().platform());
    }

    private void rebuildTopPicks(List<Pick> picks) {
        topPicks.removeAll();
        List<Pick> best = picks.stream().limit(6).toList();
        if (best.isEmpty()) {
            topPicks.setLayout(new BorderLayout());
            topPicks.add(Widgets.dim(ctx.state().hasResult() ? "No top picks in this star range." : "Load a player to see their top picks."),
                    BorderLayout.CENTER);
        } else {
            topPicks.setLayout(new GridLayout(1, 6, px(SECTION - 4), 0));
            for (Pick p : best) topPicks.add(new PickTile(p));
            for (int i = best.size(); i < 6; i++) topPicks.add(Widgets.transparent(null));
        }
    }

    // ---------------------------------------------------------------- layout

    /**
     * Rows of cards on an exact column grid: every column is equally wide (the last takes the
     * leftover pixel), cards spanning several columns include the gaps between them, and each row
     * is as tall as its tallest card. Unlike GridBagLayout it never shifts the grid to centre
     * rounding leftovers, so the edges line up with the rest of the window to the pixel.
     */
    private static final class ColumnsLayout implements java.awt.LayoutManager {
        private final int columns;
        private final int gap;
        private final java.util.List<java.util.List<Object[]>> rows = new java.util.ArrayList<>(); // {component, span}

        ColumnsLayout(int columns, int gap) {
            this.columns = columns;
            this.gap = gap;
        }

        /** Adds a row: span, component, span, component, ... (spans add up to the column count). */
        void row(JPanel parent, Object... spanAndComponent) {
            java.util.List<Object[]> row = new java.util.ArrayList<>();
            for (int i = 0; i < spanAndComponent.length; i += 2) {
                JComponent c = (JComponent) spanAndComponent[i + 1];
                row.add(new Object[]{c, spanAndComponent[i]});
                parent.add(c);
            }
            rows.add(row);
        }

        @Override
        public void addLayoutComponent(String name, java.awt.Component comp) {
        }

        @Override
        public void removeLayoutComponent(java.awt.Component comp) {
        }

        @Override
        public Dimension preferredLayoutSize(java.awt.Container parent) {
            Insets in = parent.getInsets();
            int h = 0;
            int w = 0;
            for (java.util.List<Object[]> row : rows) {
                int rowH = 0;
                int rowW = 0;
                for (Object[] cell : row) {
                    Dimension d = ((JComponent) cell[0]).getPreferredSize();
                    rowH = Math.max(rowH, d.height);
                    rowW += d.width;
                }
                h += rowH;
                w = Math.max(w, rowW + gap * (row.size() - 1));
            }
            h += gap * Math.max(0, rows.size() - 1);
            return new Dimension(Math.min(w, px(600)) + in.left + in.right, h + in.top + in.bottom);
        }

        @Override
        public Dimension minimumLayoutSize(java.awt.Container parent) {
            return preferredLayoutSize(parent);
        }

        @Override
        public void layoutContainer(java.awt.Container parent) {
            Insets in = parent.getInsets();
            int width = parent.getWidth() - in.left - in.right;
            int colW = (width - gap * (columns - 1)) / columns;
            int y = in.top;
            for (java.util.List<Object[]> row : rows) {
                int rowH = 0;
                for (Object[] cell : row) rowH = Math.max(rowH, ((JComponent) cell[0]).getPreferredSize().height);
                int col = 0;
                for (Object[] cell : row) {
                    int span = (Integer) cell[1];
                    int x = in.left + col * (colW + gap);
                    col += span;
                    // the cell ending at the last column takes any leftover pixels, so the right edge is exact
                    int right = col == columns ? in.left + width : in.left + col * (colW + gap) - gap;
                    ((JComponent) cell[0]).setBounds(x, y, right - x, rowH);
                }
                y += rowH + gap;
            }
        }
    }

    // ---------------------------------------------------------------- components

    /**
     * Bars per star bucket: the ranked maps the player has played (accent) and not played (track),
     * with the comfort zone shaded behind them. Hover shows the numbers.
     */
    private static final class StarChart extends javax.swing.JComponent {
        private final int[] played = new int[STAR_BUCKETS];
        private final int[] unplayed = new int[STAR_BUCKETS];
        private double zoneFrom = Double.NaN;
        private double zoneTo = Double.NaN;

        StarChart() {
            setPreferredSize(new Dimension(px(600), px(190)));
            setToolTipText("");
        }

        void update(MapFinder.Result r, AppState s) {
            java.util.Arrays.fill(played, 0);
            java.util.Arrays.fill(unplayed, 0);
            zoneFrom = Double.NaN;
            zoneTo = Double.NaN;
            if (r != null) {
                for (Pick p : r.picks()) {
                    int b = Math.min(STAR_BUCKETS - 1, (int) Math.floor(p.map().stars()));
                    if (p.played()) played[b]++; else unplayed[b]++;
                }
                Category.Filter f = s.filter();
                zoneFrom = f.minStars();
                zoneTo = f.maxStars();
            }
            repaint();
        }

        private static String label(int bucket) {
            return bucket == STAR_BUCKETS - 1 ? bucket + "+" : String.valueOf(bucket);
        }

        /** Left of the plot, as last painted: room for the widest axis label. */
        private int plotX = px(40);

        private int bucketAt(int x) {
            int w = getWidth() - plotX;
            if (x < plotX || w <= 0) return -1;
            return Math.min(STAR_BUCKETS - 1, (x - plotX) * STAR_BUCKETS / w);
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            int b = bucketAt(e.getX());
            if (b < 0) return null;
            String range = b == STAR_BUCKETS - 1 ? b + "★ and up" : b + "–" + (b + 1) + "★";
            return "<html><b>" + range + "</b><br>" + Format.count(played[b]) + " played · "
                    + Format.count(unplayed[b]) + " not played</html>";
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
            int max = 1;
            for (int i = 0; i < STAR_BUCKETS; i++) max = Math.max(max, played[i] + unplayed[i]);
            max = niceCeiling(max);

            g2.setFont(Theme.font(Font.PLAIN, -2));
            FontMetrics fm = g2.getFontMetrics();
            int labelW = 0;
            for (int i = 0; i <= 4; i++) labelW = Math.max(labelW, fm.stringWidth(Format.count((long) max * i / 4)));
            plotX = labelW + px(14);
            int plotTop = Math.max(px(6), fm.getAscent() / 2 + px(2));
            int plotBottom = getHeight() - fm.getHeight() - px(6);
            int plotH = plotBottom - plotTop;
            int plotW = getWidth() - plotX;
            double slot = (double) plotW / STAR_BUCKETS;

            // the star range being suggested, behind the bars
            if (!Double.isNaN(zoneFrom) && zoneTo > zoneFrom) {
                double from = Math.clamp(zoneFrom, 0, STAR_BUCKETS);
                double to = Math.clamp(zoneTo, 0, STAR_BUCKETS);
                int x0 = (int) Math.round(plotX + slot * from);
                int x1 = (int) Math.round(plotX + slot * to);
                g2.setColor(Theme.withAlpha(Theme.accent(), Theme.isDark() ? 40 : 28));
                g2.fillRoundRect(x0, plotTop - px(4), Math.max(px(4), x1 - x0), plotH + px(4), px(10), px(10));
            }

            // gridlines with labels
            for (int i = 0; i <= 4; i++) {
                int y = plotBottom - plotH * i / 4;
                g2.setColor(Theme.withAlpha(Theme.border(), 160));
                g2.drawLine(plotX, y, getWidth(), y);
                g2.setColor(Theme.dim());
                String t = Format.count((long) max * i / 4);
                g2.drawString(t, plotX - px(8) - fm.stringWidth(t), y + fm.getAscent() / 2 - 1);
            }

            int barW = (int) Math.max(px(4), slot * 0.62);
            int radius = Math.min(px(6), barW / 2);
            for (int i = 0; i < STAR_BUCKETS; i++) {
                int x = (int) (plotX + slot * i + (slot - barW) / 2);
                int totalH = (int) Math.round((double) (played[i] + unplayed[i]) * plotH / max);
                int haveH = (int) Math.round((double) played[i] * plotH / max);
                if (totalH > 0) {
                    g2.setColor(Theme.track());
                    g2.fillRoundRect(x, plotBottom - totalH, barW, totalH, radius * 2, radius * 2);
                }
                if (haveH > 0) {
                    g2.setColor(Theme.accent());
                    g2.fillRoundRect(x, plotBottom - haveH, barW, haveH, radius * 2, radius * 2);
                    if (haveH < totalH && haveH > radius) g2.fillRect(x, plotBottom - haveH, barW, radius); // flat join
                }
                g2.setColor(Theme.dim());
                String l = label(i);
                g2.drawString(l, x + (barW - fm.stringWidth(l)) / 2, getHeight() - px(2) - fm.getDescent());
            }
            g2.dispose();
        }

        private static int niceCeiling(int v) {
            int[] steps = {4, 8, 20, 40, 80, 100, 200, 400, 800, 1000, 2000, 4000};
            for (int s : steps) if (v <= s) return s;
            return (v + 999) / 1000 * 1000;
        }
    }

    /** A top pick: cover, name, difficulty and pp gain; click to copy its request, right-click for details. */
    private final class PickTile extends javax.swing.JComponent {
        private final Pick pick;
        private boolean hover;

        PickTile(Pick pick) {
            this.pick = pick;
            setPreferredSize(new Dimension(px(120), px(190)));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("<html><b>" + pick.map().fullName().replace("&", "&amp;").replace("<", "&lt;") + "</b><br>"
                    + Category.TOP_PICKS.reason(pick, ctx.state().result()) + "<br><i>Click to copy "
                    + (pick.map().key().isEmpty() ? "the request" : pick.map().bsrCommand()) + ", right-click for details</i></html>");
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (javax.swing.SwingUtilities.isRightMouseButton(e)) ctx.frame().showDetails(pick);
                    else MapActions.copyRequests(ctx, List.of(pick));
                }

                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
            int w = getWidth();
            int size = Math.min(w, px(120));
            int x = (w - size) / 2;
            if (hover) {
                g2.setColor(Theme.cardHover());
                g2.fillRoundRect(0, 0, w, getHeight(), px(14), px(14));
            }
            int inset = px(6);
            int cover = size - 2 * inset;
            Widgets.paintCover(g2, ctx.covers().thumbnail(pick.map()), pick.map().hash(), x + inset, inset, cover, px(12));

            // the difficulty on the cover
            Font pillFont = Theme.font(Font.BOLD, -4);
            String diff = pick.map().difficultyName();
            int pw = Widgets.Pill.width(diff, g2.getFontMetrics(pillFont));
            int ph = px(18);
            g2.setColor(Theme.withAlpha(Color.BLACK, 150));
            g2.fillRoundRect(x + inset + px(6), inset + px(6), pw, ph, ph, ph);
            g2.setFont(pillFont);
            g2.setColor(MapCells.difficultyColor(pick.map()));
            Theme.drawCentered(g2, diff, x + inset + px(6), inset + px(6), pw, ph);

            int ty = inset + cover + px(8);
            g2.setFont(Theme.font(Font.BOLD, -1));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(Theme.text());
            g2.drawString(Theme.ellipsize(pick.map().fullName(), fm, cover), x + inset, ty + fm.getAscent());
            ty += fm.getHeight();
            g2.setFont(Theme.font(Font.PLAIN, -2));
            fm = g2.getFontMetrics();
            g2.setColor(Theme.dim());
            String line = Format.stars(pick.map().stars()) + " ★";
            double gain = Math.max(pick.gain(), pick.rivalGain());
            if (gain >= 0.05) line += "  ·  +" + String.format(Locale.ROOT, "%.1f", gain) + " pp";
            g2.drawString(Theme.ellipsize(line, fm, cover), x + inset, ty + fm.getAscent());
            g2.dispose();
        }
    }
}
