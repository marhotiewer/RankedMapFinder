package io.github.marhotiewer.gui;

import io.github.marhotiewer.Category;
import io.github.marhotiewer.Insights;
import io.github.marhotiewer.MapFinder;
import io.github.marhotiewer.MapFinder.Pick;
import io.github.marhotiewer.PlayerApi;
import io.github.marhotiewer.PpCalculator;
import io.github.marhotiewer.SkillProfile;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.Path2D;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

import static io.github.marhotiewer.gui.Theme.SECTION;
import static io.github.marhotiewer.gui.Theme.px;

/**
 * The player in graphs: how their rank moved, their accuracy against the stars with what the
 * model expects, the map styles they are strong and weak at, where the pp to gain is, and how
 * much they played lately. Most graphs lead somewhere: click to see those maps.
 */
@SuppressWarnings("serial") // Swing components are never serialized here
final class StatsPage extends Page {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final int WEEKS = 26;

    private final JLabel topPlay = Widgets.number("–");
    private final JLabel topPlayText = Widgets.dim(" ");
    private final JLabel topTen = Widgets.number("–");
    private final JLabel topTenText = Widgets.dim(" ");
    private final JLabel recent = Widgets.number("–");
    private final JLabel recentText = Widgets.dim(" ");
    private final JLabel topAcc = Widgets.number("–");
    private final JLabel topAccText = Widgets.dim(" ");

    private final JLabel rankChange = Widgets.small(" ");
    private final RankChart rankChart = new RankChart();
    private final AccuracyChart accuracyChart = new AccuracyChart();
    private final StyleChart styleChart = new StyleChart();
    private final GainChart gainChart = new GainChart();
    private final ActivityChart activityChart = new ActivityChart();

    private final Timer refresh = new Timer(150, e -> rebuild());

    StatsPage(Ctx ctx) {
        super(ctx);
        refresh.setRepeats(false);

        ColumnsLayout columns = new ColumnsLayout(4, px(SECTION));
        JPanel grid = new Widgets.WidthTrackingPanel(columns);
        grid.setBorder(Theme.pad(4, Theme.MARGIN, Theme.MARGIN, Theme.MARGIN));
        columns.row(grid, 1, stat("Top play", topPlay, topPlayText), 1, stat("Top 10 share", topTen, topTenText),
                1, stat("Last 30 days", recent, recentText), 1, stat("Top 50 accuracy", topAcc, topAccText));
        columns.row(grid, 4, Widgets.card("Rank", rankChange, rankChart));
        columns.row(grid, 3, Widgets.card("Accuracy by star rating", Widgets.row(SECTION,
                        Charts.legend("Above expected", Theme::accent), Charts.legend("Below expected", Charts::weak),
                        Charts.legend("Expected", Theme::dim)), accuracyChart),
                1, Widgets.card("Strengths by style", null, styleChart));
        columns.row(grid, 3, Widgets.card("Where the pp is", Widgets.row(SECTION,
                        Charts.legend("Best map", Theme::accent), Charts.legend("Your range", () -> Theme.withAlpha(Theme.accent(),
                                Theme.isDark() ? 40 : 28))), gainChart),
                1, Widgets.card("Scores per week", null, activityChart));

        add(Widgets.scroll(grid), BorderLayout.CENTER);
        ctx.state().addListener(change -> {
            if (change != AppState.Change.JOB && change != AppState.Change.QUEUE && !refresh.isRunning()) refresh.start();
        });
        rebuild();
    }

    @Override
    String title() {
        return "Stats";
    }

    @Override
    String subtitle() {
        MapFinder.Result r = ctx.state().result();
        return r == null ? "The player in graphs" : r.player().name() + "'s scores in graphs  ·  click a graph to see those maps";
    }

    private static JComponent stat(String title, JLabel value, JLabel text) {
        JPanel wrap = Widgets.transparent(new BorderLayout());
        wrap.add(Widgets.column(6, value, text), BorderLayout.NORTH);
        return Widgets.card(title, null, wrap);
    }

    // ---------------------------------------------------------------- refresh

    private void rebuild() {
        MapFinder.Result r = ctx.state().result();
        rankChart.update(r);
        accuracyChart.update(r);
        styleChart.update(r);
        gainChart.update(r, ctx.state());
        activityChart.update(r);
        if (r == null) {
            for (JLabel l : new JLabel[]{topPlay, topTen, recent, topAcc}) l.setText("–");
            for (JLabel l : new JLabel[]{topPlayText, topTenText, recentText, topAccText, rankChange}) l.setText(" ");
        } else {
            summary(r);
        }
        revalidate();
        repaint();
    }

    private void summary(MapFinder.Result r) {
        SkillProfile skill = r.skill();
        PlayerApi.Score best = r.scores().isEmpty() ? null : r.scores().getFirst();
        Pick bestPick = best == null ? null : ctx.state().pick(best.mapKey());
        topPlay.setText(best == null ? "–" : Format.count(Math.round(best.pp())) + " pp");
        topPlayText.setText(best == null ? " " : Format.accuracy(best.accuracy())
                + (bestPick != null ? " on " + bestPick.map().fullName() : ""));
        topPlayText.setToolTipText(bestPick == null ? null : bestPick.map().fullName());

        double[] pp = skill.ppList();
        double total = PpCalculator.weightedTotal(pp);
        double ten = PpCalculator.weightedTotal(java.util.Arrays.copyOf(pp, Math.min(10, pp.length)));
        topTen.setText(total > 0 ? Format.percent(ten / total) : "–");
        topTenText.setText("of the weighted pp");
        topTenText.setToolTipText("How much of the weighted total pp the 10 best scores give");

        java.time.Instant monthAgo = java.time.Instant.now().minus(30, ChronoUnit.DAYS);
        long recentScores = r.scores().stream().filter(s -> s.timeSet() != null && s.timeSet().isAfter(monthAgo)).count();
        recent.setText(Format.count(recentScores));
        recentText.setText(recentScores == 1 ? "score set or improved" : "scores set or improved");

        double acc = r.scores().stream().limit(50).mapToDouble(PlayerApi.Score::accuracy).filter(a -> a > 0).average().orElse(Double.NaN);
        topAcc.setText(Double.isNaN(acc) ? "–" : Format.accuracy(acc));
        topAccText.setText("average of the best 50");

        List<PlayerApi.HistoryPoint> h = r.history();
        if (h.size() >= 2) {
            int change = h.getFirst().rank() - h.getLast().rank();
            long days = ChronoUnit.DAYS.between(h.getFirst().date(), h.getLast().date());
            rankChange.setText(change == 0 ? "No change in " + days + " days"
                    : (change > 0 ? "▲ " : "▼ ") + Format.plural(Math.abs(change), "place", "places") + " in " + days + " days");
            rankChange.setForeground(change > 0 ? Charts.good() : change < 0 ? Charts.weak() : Theme.dim());
        } else {
            rankChange.setText(" ");
        }
    }

    // ---------------------------------------------------------------- rank history

    /** The global rank per day as a line (best at the top), with the area below it shaded. */
    private final class RankChart extends Charts.Chart {
        private List<PlayerApi.HistoryPoint> points = List.of();
        private int[] xs = new int[0];

        RankChart() {
            super(200);
        }

        void update(MapFinder.Result r) {
            points = r == null ? List.of() : r.history();
            repaint();
        }

        @Override
        int itemAt(int x, int y) {
            if (xs.length == 0) return -1;
            int best = -1;
            int dist = Integer.MAX_VALUE;
            for (int i = 0; i < xs.length; i++) {
                int d = Math.abs(xs[i] - x);
                if (d < dist) {
                    dist = d;
                    best = i;
                }
            }
            return dist <= px(40) ? best : -1;
        }

        @Override
        String tip(int i) {
            PlayerApi.HistoryPoint p = points.get(i);
            return "<html><b>" + DAY.format(p.date()) + "</b><br>#" + Format.count(p.rank()) + " global"
                    + (Double.isNaN(p.pp()) ? "" : "  ·  " + Format.count(Math.round(p.pp())) + " pp") + "</html>";
        }

        @Override
        void paintChart(Graphics2D g) {
            if (points.size() < 2) {
                xs = new int[0];
                empty(g, ctx.state().hasResult() ? "No rank history for this player yet" : "Load a player to see their rank over time");
                return;
            }
            int lo = points.stream().mapToInt(PlayerApi.HistoryPoint::rank).min().orElse(1);
            int hi = points.stream().mapToInt(PlayerApi.HistoryPoint::rank).max().orElse(lo + 1);
            int pad = Math.max(2, (hi - lo) / 8);
            Charts.Axis y = Charts.Axis.nice(Math.max(1, lo - pad), hi + pad, 4);
            Rectangle plot = plot(g, y, v -> "#" + Format.count(Math.round(v)));
            grid(g, plot, y, v -> "#" + Format.count(Math.round(v)), true);

            LocalDate first = points.getFirst().date();
            long span = Math.max(1, ChronoUnit.DAYS.between(first, points.getLast().date()));
            xs = new int[points.size()];
            int[] ys = new int[points.size()];
            for (int i = 0; i < points.size(); i++) {
                xs[i] = plot.x + (int) Math.round(plot.width * (double) ChronoUnit.DAYS.between(first, points.get(i).date()) / span);
                ys[i] = yOf(plot, y, points.get(i).rank(), true);
            }

            // date labels: start, middle, end
            FontMetrics fm = g.getFontMetrics();
            g.setColor(Theme.dim());
            int ly = plot.y + plot.height + px(4) + fm.getAscent();
            for (int i : new int[]{0, points.size() / 2, points.size() - 1}) {
                String s = i == points.size() - 1 ? "Today" : SHORT.format(points.get(i).date());
                int x = Math.max(plot.x, Math.min(plot.x + plot.width - fm.stringWidth(s), xs[i] - fm.stringWidth(s) / 2));
                g.drawString(s, x, ly);
            }

            Path2D line = new Path2D.Double();
            Path2D area = new Path2D.Double();
            area.moveTo(xs[0], plot.y + plot.height);
            for (int i = 0; i < xs.length; i++) {
                if (i == 0) line.moveTo(xs[i], ys[i]);
                else line.lineTo(xs[i], ys[i]);
                area.lineTo(xs[i], ys[i]);
            }
            area.lineTo(xs[xs.length - 1], plot.y + plot.height);
            area.closePath();
            g.setPaint(new GradientPaint(0, plot.y, Theme.withAlpha(Theme.accent(), Theme.isDark() ? 90 : 60),
                    0, plot.y + plot.height, Theme.withAlpha(Theme.accent(), 0)));
            g.fill(area);
            g.setColor(Theme.accent());
            g.setStroke(new BasicStroke(px(2.5f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(line);

            int last = xs.length - 1;
            int focus = hover >= 0 ? hover : last;
            if (hover >= 0) {
                g.setColor(Theme.withAlpha(Theme.text(), 60));
                g.setStroke(new BasicStroke(1f));
                g.drawLine(xs[focus], plot.y, xs[focus], plot.y + plot.height);
            }
            int d = px(10);
            g.setColor(Theme.card());
            g.fillOval(xs[focus] - d / 2, ys[focus] - d / 2, d, d);
            g.setColor(Theme.accent());
            g.setStroke(new BasicStroke(px(2.5f)));
            g.drawOval(xs[focus] - d / 2, ys[focus] - d / 2, d, d);
        }
    }

    // ---------------------------------------------------------------- accuracy against stars

    /**
     * Every played ranked map as a dot: stars across, accuracy up; the dashed line is the
     * accuracy the model expects. Dots below it are maps with room to improve.
     */
    private final class AccuracyChart extends Charts.Chart {
        private List<Pick> played = List.of();
        private SkillProfile skill;
        private int[] xs = new int[0];
        private int[] ys = new int[0];

        AccuracyChart() {
            super(260);
        }

        void update(MapFinder.Result r) {
            skill = r == null ? null : r.skill();
            played = r == null ? List.of() : r.picks().stream()
                    .filter(p -> p.played() && p.myScore().accuracy() > 0.5 && p.myScore().accuracy() <= 1).toList();
            repaint();
        }

        @Override
        int itemAt(int x, int y) {
            int best = -1;
            double dist = px(9);
            for (int i = 0; i < xs.length; i++) {
                double d = Math.hypot(xs[i] - x, ys[i] - y);
                if (d <= dist) {
                    dist = d;
                    best = i;
                }
            }
            return best;
        }

        @Override
        String tip(int i) {
            Pick p = played.get(i);
            double diff = p.myScore().accuracy() - skill.expectedAccuracy(p.map().stars());
            return "<html><b>" + Charts.esc(p.map().fullName()) + "</b> · " + p.map().difficultyLabel() + "<br>"
                    + Format.stars(p.map().stars()) + " ★  ·  " + Format.accuracy(p.myScore().accuracy()) + "  ·  "
                    + Format.count(Math.round(p.myScore().pp())) + " pp<br>"
                    + String.format(Locale.ROOT, "%+.2f%%", diff * 100) + " against the expected "
                    + Format.accuracy(skill.expectedAccuracy(p.map().stars()))
                    + (p.gain() >= 0.05 ? String.format(Locale.ROOT, "<br>+%.1f pp to gain", p.gain()) : "")
                    + "<br><i>Click for details</i></html>";
        }

        @Override
        boolean clickable(int item) {
            return true;
        }

        @Override
        void clicked(int item) {
            ctx.frame().showDetails(played.get(item));
        }

        @Override
        void paintChart(Graphics2D g) {
            if (played.size() < 3) {
                xs = new int[0];
                ys = new int[0];
                empty(g, ctx.state().hasResult() ? "Not enough ranked scores yet" : "Load a player to see their accuracy");
                return;
            }
            double[] accs = played.stream().mapToDouble(p -> p.myScore().accuracy()).sorted().toArray();
            double accLo = accs[(int) (accs.length * 0.02)];
            Charts.Axis y = Charts.Axis.nice(Math.max(0.6, accLo - 0.005), Math.min(1, accs[accs.length - 1] + 0.003), 5);
            double sLo = played.stream().mapToDouble(p -> p.map().stars()).min().orElse(0);
            double sHi = played.stream().mapToDouble(p -> p.map().stars()).max().orElse(14);
            Charts.Axis x = Charts.Axis.nice(Math.floor(sLo), Math.ceil(sHi), 8);
            String tickFormat = y.wholeAt(100) ? "%.0f%%" : "%.1f%%";
            Rectangle plot = plot(g, y, v -> String.format(Locale.ROOT, tickFormat, v * 100));
            grid(g, plot, y, v -> String.format(Locale.ROOT, tickFormat, v * 100), false);
            FontMetrics fm = g.getFontMetrics();
            g.setColor(Theme.dim());
            for (double t : x.ticks()) {
                int px = xOf(plot, x, t);
                String s = Format.number(t) + " ★";
                int sx = Math.max(0, Math.min(getWidth() - fm.stringWidth(s), px - fm.stringWidth(s) / 2));
                g.drawString(s, sx, plot.y + plot.height + px(4) + fm.getAscent());
            }

            // comfort zone
            int z0 = xOf(plot, x, skill.comfortFloor());
            int z1 = xOf(plot, x, skill.peakStars());
            g.setColor(Theme.withAlpha(Theme.accent(), Theme.isDark() ? 22 : 16));
            g.fillRect(z0, plot.y, Math.max(1, z1 - z0), plot.height);

            Rectangle clip = g.getClipBounds();
            g.clip(plot);
            xs = new int[played.size()];
            ys = new int[played.size()];
            int d = px(7);
            Color above = Theme.withAlpha(Theme.accent(), 170);
            Color below = Theme.withAlpha(Charts.weak(), 170);
            for (int i = 0; i < played.size(); i++) {
                Pick p = played.get(i);
                xs[i] = xOf(plot, x, p.map().stars());
                ys[i] = yOf(plot, y, p.myScore().accuracy(), false);
                boolean good = p.myScore().accuracy() >= skill.expectedAccuracy(p.map().stars());
                g.setColor(good ? above : below);
                g.fillOval(xs[i] - d / 2, ys[i] - d / 2, d, d);
            }
            // the expected accuracy
            g.setColor(Theme.text());
            int steps = 60;
            for (int i = 0; i < steps; i++) {
                double s0 = x.min() + (x.max() - x.min()) * i / steps;
                double s1 = x.min() + (x.max() - x.min()) * (i + 1) / steps;
                if (i % 2 == 0) {
                    g.setStroke(new BasicStroke(px(2f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.drawLine(xOf(plot, x, s0), yOf(plot, y, skill.expectedAccuracy(s0), false),
                            xOf(plot, x, s1), yOf(plot, y, skill.expectedAccuracy(s1), false));
                }
            }
            if (hover >= 0 && hover < xs.length) {
                int hd = px(13);
                g.setColor(Theme.text());
                g.setStroke(new BasicStroke(px(2f)));
                g.drawOval(xs[hover] - hd / 2, ys[hover] - hd / 2, hd, hd);
            }
            g.setClip(clip);
        }

        private int xOf(Rectangle plot, Charts.Axis x, double stars) {
            return plot.x + (int) Math.round(plot.width * Math.max(0, Math.min(1, x.fraction(stars))));
        }
    }

    // ---------------------------------------------------------------- styles

    /** Per map style, how much above or below the expected accuracy the player scores, as bars from the middle. */
    private final class StyleChart extends Charts.Chart {
        private List<Insights.StyleStat> styles = List.of();
        private int rowH;
        private int top;

        StyleChart() {
            super(260);
        }

        void update(MapFinder.Result r) {
            styles = r == null ? List.of() : Insights.styles(r, 5);
            repaint();
        }

        @Override
        int itemAt(int x, int y) {
            if (rowH <= 0) return -1;
            int i = (y - top) / rowH;
            return y >= top && i < styles.size() ? i : -1;
        }

        @Override
        String tip(int i) {
            Insights.StyleStat s = styles.get(i);
            return "<html><b>" + s.label() + " maps</b><br>" + Format.plural(s.plays(), "ranked score", "ranked scores")
                    + "<br>" + String.format(Locale.ROOT, "%+.2f%%", s.difference() * 100) + " against the expected accuracy, on average"
                    + "<br><i>Click to see " + s.label().toLowerCase(Locale.ROOT) + " maps</i></html>";
        }

        @Override
        boolean clickable(int item) {
            return true;
        }

        @Override
        void clicked(int item) {
            ctx.controller().setStyle(styles.get(item).flag());
            ctx.frame().showPage(MapsPage.class);
            ctx.frame().toast(Toast.Kind.INFO, styles.get(item).label() + " maps", "Showing only " + styles.get(item).label()
                    .toLowerCase(Locale.ROOT) + " maps. Pick Any style above the list to see all again.");
        }

        @Override
        void paintChart(Graphics2D g) {
            if (styles.isEmpty()) {
                rowH = 0;
                empty(g, ctx.state().hasResult() ? "Not enough scores on styled maps" : "Load a player");
                return;
            }
            FontMetrics fm = g.getFontMetrics();
            g.setFont(Theme.font(Font.PLAIN, -1));
            FontMetrics big = g.getFontMetrics();
            top = px(4);
            rowH = Math.min(px(56), (getHeight() - top - fm.getHeight() - px(8)) / styles.size());
            double max = Math.max(0.005, styles.stream().mapToDouble(s -> Math.abs(s.difference())).max().orElse(0.01));
            int mid = getWidth() / 2;
            int half = getWidth() / 2 - px(8);
            for (int i = 0; i < styles.size(); i++) {
                Insights.StyleStat s = styles.get(i);
                int y = top + i * rowH;
                if (i == hover) {
                    g.setColor(Theme.cardHover());
                    g.fillRoundRect(0, y, getWidth(), rowH - px(4), px(10), px(10));
                }
                g.setFont(Theme.font(Font.BOLD, -1));
                g.setColor(Theme.text());
                g.drawString(s.label(), px(6), y + big.getAscent() + px(2));
                String value = String.format(Locale.ROOT, "%+.2f%%", s.difference() * 100);
                g.setColor(s.difference() >= 0 ? Charts.good() : Charts.weak());
                g.drawString(value, getWidth() - px(6) - g.getFontMetrics().stringWidth(value), y + big.getAscent() + px(2));
                int barY = y + big.getHeight() + px(6);
                int barH = Math.max(px(6), rowH - big.getHeight() - px(16));
                int w = (int) Math.round(half * Math.abs(s.difference()) / max);
                g.setColor(Theme.track());
                g.fillRoundRect(px(6), barY, getWidth() - px(12), barH, barH, barH);
                g.setColor(s.difference() >= 0 ? Theme.accent() : Charts.weak());
                if (s.difference() >= 0) g.fillRoundRect(mid, barY, Math.max(px(3), w), barH, barH, barH);
                else g.fillRoundRect(mid - w, barY, Math.max(px(3), w), barH, barH, barH);
            }
            g.setFont(Theme.font(Font.PLAIN, -2));
            g.setColor(Theme.dim());
            int lineX = mid;
            g.setColor(Theme.withAlpha(Theme.text(), 80));
            g.drawLine(lineX, top, lineX, top + rowH * styles.size() - px(4));
            g.setColor(Theme.dim());
            String note = Theme.ellipsize("against the expected accuracy", fm, getWidth());
            g.drawString(note, (getWidth() - fm.stringWidth(note)) / 2, getHeight() - fm.getDescent() - px(2));
        }
    }

    // ---------------------------------------------------------------- pp to gain by stars

    /** Per half star: the most a single map adds; the player's star range is shaded. Click a bar for those maps. */
    private final class GainChart extends Charts.Chart {
        private List<Insights.StarBand> bands = List.of();
        private double rangeFrom = Double.NaN;
        private double rangeTo = Double.NaN;
        private int[] barX = new int[0];
        private int slot;

        GainChart() {
            super(240);
        }

        void update(MapFinder.Result r, AppState s) {
            if (r == null || !r.skill().hasScores()) {
                bands = List.of();
            } else {
                Category.Filter f = s.filter();
                List<Pick> visible = r.picks().stream().filter(p -> !s.isHidden(p.map().mapKey())).toList();
                double from = Math.max(0, Math.floor(Math.min(f.minStars(), r.skill().comfortFloor()) - 1));
                double to = Math.ceil(Math.max(f.maxStars(), r.skill().peakStars() + 1));
                bands = Insights.starBands(visible, from, to, 0.5);
                rangeFrom = f.minStars();
                rangeTo = f.maxStars();
            }
            repaint();
        }

        @Override
        int itemAt(int x, int y) {
            for (int i = 0; i < barX.length; i++) if (x >= barX[i] && x < barX[i] + slot) return i;
            return -1;
        }

        @Override
        String tip(int i) {
            Insights.StarBand b = bands.get(i);
            return "<html><b>" + Format.stars(b.fromStars()) + " – " + Format.stars(b.toStars()) + " ★</b><br>"
                    + Format.plural(b.maps(), "ranked map", "ranked maps") + ", " + Format.count(b.withGain()) + " with pp to gain"
                    + (b.bestGain() > 0 ? String.format(Locale.ROOT, "<br>Best map: +%.1f pp", b.bestGain()) : "")
                    + "<br><i>Click to list these maps</i></html>";
        }

        @Override
        boolean clickable(int item) {
            return bands.get(item).maps() > 0;
        }

        @Override
        void clicked(int item) {
            Insights.StarBand b = bands.get(item);
            ctx.controller().setStars(b.fromStars(), b.toStars());
            ctx.frame().showPage(MapsPage.class);
            ctx.frame().toast(Toast.Kind.INFO, Format.stars(b.fromStars()) + " – " + Format.stars(b.toStars()) + " ★",
                    "Showing these stars. Your range brings the usual range back.");
        }

        @Override
        void paintChart(Graphics2D g) {
            if (bands.isEmpty()) {
                barX = new int[0];
                empty(g, ctx.state().hasResult() ? "No ranked scores yet" : "Load a player to see where the pp is");
                return;
            }
            double max = Math.max(0.5, bands.stream().mapToDouble(Insights.StarBand::bestGain).max().orElse(1));
            Charts.Axis y = Charts.Axis.nice(0, max, 4);
            Rectangle plot = plot(g, y, v -> "+" + Format.number(v));
            grid(g, plot, y, v -> v == 0 ? "0" : "+" + Format.number(v), false);
            int n = bands.size();
            slot = Math.max(1, plot.width / n);
            barX = new int[n];

            // the player's star range behind the bars
            double first = bands.getFirst().fromStars();
            double width = bands.getFirst().toStars() - first;
            if (!Double.isNaN(rangeFrom)) {
                int x0 = plot.x + (int) Math.round(slot * Math.max(0, (rangeFrom - first) / width));
                int x1 = plot.x + (int) Math.round(slot * Math.min(n, (rangeTo - first) / width));
                g.setColor(Theme.withAlpha(Theme.accent(), Theme.isDark() ? 40 : 28));
                g.fillRoundRect(x0, plot.y - px(4), Math.max(px(4), x1 - x0), plot.height + px(4), px(10), px(10));
            }

            FontMetrics fm = g.getFontMetrics();
            int barW = (int) Math.max(px(4), slot * 0.62);
            int label = Math.max(1, (int) Math.ceil(fm.stringWidth("14") * 2.0 / slot));
            for (int i = 0; i < n; i++) {
                Insights.StarBand b = bands.get(i);
                barX[i] = plot.x + i * slot;
                int x = barX[i] + (slot - barW) / 2;
                int h = (int) Math.round(plot.height * b.bestGain() / y.max());
                if (i == hover) {
                    g.setColor(Theme.cardHover());
                    g.fillRoundRect(barX[i], plot.y, slot, plot.height, px(8), px(8));
                }
                if (h > 0) {
                    g.setColor(i == hover ? Theme.mix(Theme.accent(), Color.WHITE, 0.2) : Theme.accent());
                    g.fillRoundRect(x, plot.y + plot.height - h, barW, h, Math.min(px(10), barW), Math.min(px(10), barW));
                } else if (b.maps() > 0) {
                    g.setColor(Theme.track());
                    g.fillRoundRect(x, plot.y + plot.height - px(3), barW, px(3), px(3), px(3));
                }
                if (i % label == 0 && b.fromStars() == Math.rint(b.fromStars())) {
                    g.setColor(Theme.dim());
                    String s = Format.number(b.fromStars());
                    g.drawString(s, barX[i] - fm.stringWidth(s) / 2, plot.y + plot.height + px(4) + fm.getAscent());
                }
            }
        }
    }

    // ---------------------------------------------------------------- activity

    /** Ranked scores set or improved per week, the last half year. */
    private final class ActivityChart extends Charts.Chart {
        private List<Insights.Week> weeks = List.of();
        private int[] barX = new int[0];
        private int slot;

        ActivityChart() {
            super(240);
        }

        void update(MapFinder.Result r) {
            weeks = r == null ? List.of() : Insights.activity(r.scores(), WEEKS, LocalDate.now(), ZoneId.systemDefault());
            repaint();
        }

        @Override
        int itemAt(int x, int y) {
            for (int i = 0; i < barX.length; i++) if (x >= barX[i] && x < barX[i] + slot) return i;
            return -1;
        }

        @Override
        String tip(int i) {
            Insights.Week w = weeks.get(i);
            return "<html><b>Week of " + SHORT.format(w.monday()) + "</b><br>"
                    + Format.plural(w.scores(), "ranked score", "ranked scores") + " that still count</html>";
        }

        @Override
        void paintChart(Graphics2D g) {
            if (weeks.isEmpty()) {
                barX = new int[0];
                empty(g, "Load a player");
                return;
            }
            if (weeks.stream().allMatch(w -> w.scores() == 0)) {
                barX = new int[0];
                empty(g, "No recent scores");
                return;
            }
            int max = Math.max(1, weeks.stream().mapToInt(Insights.Week::scores).max().orElse(1));
            Charts.Axis y = Charts.Axis.whole(0, max, 4);
            Rectangle plot = plot(g, y, v -> Format.count(Math.round(v)));
            grid(g, plot, y, v -> Format.count(Math.round(v)), false);
            int n = weeks.size();
            slot = Math.max(1, plot.width / n);
            barX = new int[n];
            int barW = (int) Math.max(px(2), slot * 0.66);
            for (int i = 0; i < n; i++) {
                barX[i] = plot.x + i * slot;
                int h = (int) Math.round(plot.height * weeks.get(i).scores() / y.max());
                g.setColor(i == hover ? Theme.mix(Theme.accent(), Color.WHITE, 0.25)
                        : i >= n - 4 ? Theme.accent() : Theme.withAlpha(Theme.accent(), Theme.isDark() ? 120 : 100));
                if (h > 0) g.fillRoundRect(barX[i] + (slot - barW) / 2, plot.y + plot.height - h, barW, h,
                        Math.min(px(6), barW), Math.min(px(6), barW));
            }
            FontMetrics fm = g.getFontMetrics();
            g.setColor(Theme.dim());
            String start = SHORT.format(weeks.getFirst().monday());
            g.drawString(start, plot.x, plot.y + plot.height + px(4) + fm.getAscent());
            String end = "This week";
            g.drawString(end, plot.x + plot.width - fm.stringWidth(end), plot.y + plot.height + px(4) + fm.getAscent());
        }
    }
}
