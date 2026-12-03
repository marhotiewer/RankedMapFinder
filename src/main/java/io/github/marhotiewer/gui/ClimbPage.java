package io.github.marhotiewer.gui;

import io.github.marhotiewer.Category;
import io.github.marhotiewer.ClimbPlanner;
import io.github.marhotiewer.MapFinder;
import io.github.marhotiewer.MapFinder.Pick;
import io.github.marhotiewer.PlayerApi.Player;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static io.github.marhotiewer.gui.Theme.GAP;
import static io.github.marhotiewer.gui.Theme.MARGIN;
import static io.github.marhotiewer.gui.Theme.SECTION;
import static io.github.marhotiewer.gui.Theme.px;

/**
 * The way up: choose whom to pass (or how much pp to gain) and get the fewest maps that do it at
 * the expected accuracy, in the order to play them, with a graph of the climb past every rival.
 */
@SuppressWarnings("serial") // Swing components are never serialized here
final class ClimbPage extends Page {

    private static final int MAX_STEPS = 25;
    private static final int MAX_TARGETS = 12;

    /** A goal: pass this rival (null for a custom amount of pp). */
    private record Goal(Player rival, double gap) {
        @Override
        public String toString() {
            return rival == null ? "A custom amount of pp"
                    : "Pass " + rival.name() + " (#" + Format.count(rival.rank()) + ")  ·  +" + String.format(Locale.ROOT, "%.1f", gap) + " pp";
        }
    }

    private final JComboBox<Goal> goal = new JComboBox<>();
    private final JSpinner custom = new JSpinner(new SpinnerNumberModel(10.0, 0.5, 2000.0, 0.5));
    private final JCheckBox unplayedOnly = new JCheckBox("New maps only");
    private final JCheckBox inRange = new JCheckBox("Within the star range", true);
    private final JLabel headline = new JLabel(" ");
    private final JLabel detail = Widgets.dim(" ");

    private final StepModel model = new StepModel();
    private final JTable table = new JTable(model);
    private final PathChart chart = new PathChart();
    private final JButton queueAll;
    private final JButton copyAll;

    private boolean updating;
    private ClimbPlanner.Plan plan;

    ClimbPage(Ctx ctx) {
        super(ctx);
        headline.setFont(Theme.font(Font.BOLD, 4));
        queueAll = Widgets.button("Queue all", Icons.of(Icons.Kind.QUEUE, 16), () -> MapActions.queue(ctx, picks()));
        queueAll.setToolTipText("Add every map of the plan to the stream queue, in this order");
        copyAll = Widgets.primary("Copy all !bsr", Icons.of(Icons.Kind.COPY, 16, Color.WHITE), () -> MapActions.copyRequests(ctx, picks()));

        goal.addActionListener(e -> {
            if (!updating) replan();
        });
        custom.addChangeListener(e -> {
            if (!updating) replan();
        });
        ((JSpinner.DefaultEditor) custom.getEditor()).getTextField().setColumns(5);
        custom.setToolTipText("How much pp to gain");
        unplayedOnly.setToolTipText("Only maps the player has not played; otherwise improving old scores counts too");
        inRange.setToolTipText("Only maps in the star range, style and hidden maps of the Maps page");
        for (JCheckBox c : new JCheckBox[]{unplayedOnly, inRange}) {
            c.setOpaque(false);
            c.addActionListener(e -> replan());
        }

        JPanel controls = Widgets.row(GAP, Widgets.dim("Goal"), goal, custom, unplayedOnly, inRange);
        JPanel head = Widgets.transparent(new BorderLayout(0, px(GAP + 2)));
        head.add(controls, BorderLayout.NORTH);
        head.add(Widgets.column(4, headline, detail), BorderLayout.SOUTH);

        setupTable();
        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(Theme.card());
        Widgets.Card tableCard = new Widgets.Card(new BorderLayout()) {
            @Override
            public void updateUI() {
                super.updateUI();
                if (scroll != null) scroll.getViewport().setBackground(Theme.card());
            }
        };
        tableCard.setBorder(Theme.pad(6, 6, 6, 6));
        tableCard.add(scroll, BorderLayout.CENTER);

        Widgets.Card chartCard = Widgets.card("The climb", null, chart);

        // the graph takes a third of the width (within limits), the table the rest
        JPanel center = Widgets.transparent(new BorderLayout(px(SECTION), 0) {
            @Override
            public void layoutContainer(java.awt.Container parent) {
                int w = Math.max(px(260), Math.min(px(440), (int) (parent.getWidth() * 0.32)));
                chartCard.setPreferredSize(new Dimension(w, px(300)));
                // in a narrow window the table needs the room more than the graph
                chartCard.setVisible(parent.getWidth() >= px(880));
                super.layoutContainer(parent);
            }
        });
        center.add(tableCard, BorderLayout.CENTER);
        center.add(chartCard, BorderLayout.EAST);

        JPanel bottom = Widgets.footer(Widgets.dim("Click a cover or press Space to hear a map  ·  double-click to copy its !bsr"),
                Widgets.row(GAP, queueAll, copyAll));

        JPanel content = Widgets.transparent(new BorderLayout(0, px(SECTION - 4)));
        content.setBorder(Theme.pad(4, MARGIN, MARGIN - 4, MARGIN));
        content.add(head, BorderLayout.NORTH);
        content.add(center, BorderLayout.CENTER);
        content.add(bottom, BorderLayout.SOUTH);
        add(content, BorderLayout.CENTER);

        ctx.state().addListener(change -> {
            switch (change) {
                case RESULT -> {
                    refreshGoals();
                    replan();
                }
                case FILTER, HIDDEN -> replan();
                case QUEUE -> table.repaint();
                default -> { }
            }
        });
        ctx.covers().addListener(table::repaint);
        refreshGoals();
        replan();
    }

    @Override
    String title() {
        return "Climb";
    }

    @Override
    String subtitle() {
        return "The fewest maps to pass the next players, at the accuracy the player usually gets";
    }

    // ---------------------------------------------------------------- goals and the plan

    private void refreshGoals() {
        updating = true;
        try {
            Goal before = (Goal) goal.getSelectedItem();
            goal.removeAllItems();
            MapFinder.Result r = ctx.state().result();
            if (r != null) {
                double me = r.player().pp();
                r.rivals().stream().filter(p -> p.pp() > me).sorted(Comparator.comparingDouble(Player::pp)).limit(MAX_TARGETS)
                        .forEach(p -> goal.addItem(new Goal(p, p.pp() - me + 0.01)));
            }
            goal.addItem(new Goal(null, 0));
            // keep the same rival chosen across refreshes
            for (int i = 0; before != null && before.rival() != null && i < goal.getItemCount(); i++) {
                Goal g = goal.getItemAt(i);
                if (g.rival() != null && g.rival().id().equals(before.rival().id())) goal.setSelectedIndex(i);
            }
        } finally {
            updating = false;
        }
    }

    private void replan() {
        Goal g = (Goal) goal.getSelectedItem();
        custom.setVisible(g != null && g.rival() == null);
        MapFinder.Result r = ctx.state().result();
        if (r == null || g == null) {
            plan = null;
            model.setRows(List.of());
            headline.setText(ctx.controller().hasPlayer() ? "Load the player to plan the climb" : "Choose a player to plan their climb");
            detail.setText(" ");
            chart.update(null, null);
            updateButtons();
            return;
        }
        double target = g.rival() != null ? g.gap() : ((Number) custom.getValue()).doubleValue();
        Category.Filter f = ctx.state().filter();
        List<Pick> candidates = r.picks().stream()
                .filter(p -> inRange.isSelected() ? f.accepts(p) : !ctx.state().isHidden(p.map().mapKey()))
                .filter(p -> !unplayedOnly.isSelected() || !p.played())
                .toList();
        plan = ClimbPlanner.plan(r.skill().ppList(), candidates, target, MAX_STEPS);
        model.setRows(plan.steps());

        String who = g.rival() != null ? g.rival().name() : null;
        if (plan.steps().isEmpty()) {
            headline.setText("No map in this list gains pp");
            detail.setText("Try a wider star range, or include maps already played.");
        } else if (plan.reached()) {
            headline.setText(Format.plural(plan.steps().size(), "map", "maps") + " to " + (who != null ? "pass " + who
                    : "gain " + String.format(Locale.ROOT, "%.1f pp", target)));
            long passed = Category.rivalsPassed(plan.gained(), r);
            detail.setText(String.format(Locale.ROOT, "+%.1f pp at the expected accuracy", plan.gained())
                    + (passed > 0 ? "  ·  passes " + Format.plural(passed, "rival", "rivals") + " on the way" : "")
                    + playTime(plan));
        } else {
            headline.setText("Not within " + MAX_STEPS + " maps from this list");
            detail.setText(String.format(Locale.ROOT, "The best %d maps gain +%.1f pp of the +%.1f needed. ",
                    plan.steps().size(), plan.gained(), target)
                    + "Better accuracy than usual, or a wider star range, would close the gap.");
        }
        chart.update(r, plan);
        updateButtons();
    }

    private List<Pick> picks() {
        if (plan == null) return List.of();
        List<Integer> rows = new ArrayList<>();
        for (int v : table.getSelectedRows()) rows.add(table.convertRowIndexToModel(v));
        List<Pick> all = plan.steps().stream().map(ClimbPlanner.Step::pick).toList();
        if (rows.size() <= 1) return all; // the buttons act on the whole plan unless several rows are selected
        return rows.stream().sorted().map(all::get).toList();
    }

    private void updateButtons() {
        boolean any = plan != null && !plan.steps().isEmpty();
        queueAll.setEnabled(any);
        copyAll.setEnabled(any);
        Widgets.restylePrimary(copyAll);
    }

    // ---------------------------------------------------------------- table

    private static String playTime(ClimbPlanner.Plan plan) {
        String t = Format.playTime(plan.steps().stream().mapToInt(s -> s.pick().map().durationSeconds()).sum());
        return t.isEmpty() ? "" : "  ·  about " + t + " of play";
    }

    private static final String[] COLUMNS = {"#", "", "Map", "Difficulty", "★", "Expected", "+pp", "Total"};

    private void setupTable() {
        table.setRowHeight(px(56));
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        int[] widths = {36, 64, 300, 100, 76, 84, 70, 76};
        int[] minimums = {32, 64, 140, 92, 70, 76, 58, 66};
        for (int i = 0; i < widths.length; i++) {
            TableColumn col = table.getColumnModel().getColumn(i);
            col.setPreferredWidth(px(widths[i]));
            col.setMinWidth(px(minimums[i]));
            if (i <= 1) col.setMaxWidth(px(widths[i]));
        }
        TableCellRenderer leading = (t, v, sel, focus, row, col) -> {
            Component c = t.getTableHeader().getDefaultRenderer().getTableCellRendererComponent(t, v, sel, focus, row, col);
            if (c instanceof JLabel l) l.setHorizontalAlignment(SwingConstants.LEADING);
            return c;
        };
        for (int i = 0; i < COLUMNS.length; i++) table.getColumnModel().getColumn(i).setHeaderRenderer(leading);
        table.getColumnModel().getColumn(0).setCellRenderer(new StepCell(s -> String.valueOf(model.rows.indexOf(s) + 1), false));
        table.getColumnModel().getColumn(1).setCellRenderer(new MapCells.CoverRenderer(ctx));
        table.getColumnModel().getColumn(2).setCellRenderer(new MapCells.MapRenderer(ctx));
        table.getColumnModel().getColumn(3).setCellRenderer(new MapCells.DifficultyRenderer());
        table.getColumnModel().getColumn(4).setCellRenderer(new MapCells.StarsRenderer());
        table.getColumnModel().getColumn(5).setCellRenderer(new StepCell(s -> Format.accuracy(s.pick().expectedAcc()), true));
        table.getColumnModel().getColumn(6).setCellRenderer(new StepCell(s -> String.format(Locale.ROOT, "+%.1f", s.gain()), false));
        table.getColumnModel().getColumn(7).setCellRenderer(new StepCell(s -> String.format(Locale.ROOT, "+%.1f", s.total()), true));

        MapCells.installPreviews(ctx, table, 1, row -> model.rows.get(row).pick().map());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                if (row < 0 || table.columnAtPoint(e.getPoint()) == 1) return;
                if (javax.swing.SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    MapActions.copyRequests(ctx, List.of(model.rows.get(row).pick()));
                } else if (javax.swing.SwingUtilities.isRightMouseButton(e)) {
                    ctx.frame().showDetails(model.rows.get(row).pick());
                }
            }
        });
        table.registerKeyboardAction(e -> {
            int row = table.getSelectedRow();
            if (row >= 0) ctx.frame().showDetails(model.rows.get(row).pick());
        }, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), JComponent.WHEN_FOCUSED);
        table.registerKeyboardAction(e -> {
            List<Pick> sel = new ArrayList<>();
            for (int row : table.getSelectedRows()) sel.add(model.rows.get(row).pick());
            MapActions.queue(ctx, sel);
        }, KeyStroke.getKeyStroke(KeyEvent.VK_Q, 0), JComponent.WHEN_FOCUSED);
        table.setToolTipText("Right-click or Enter for details · Q to queue");
    }

    private static final class StepModel extends AbstractTableModel {
        private List<ClimbPlanner.Step> rows = List.of();

        void setRows(List<ClimbPlanner.Step> list) {
            rows = List.copyOf(list);
            fireTableDataChanged();
        }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return COLUMNS.length; }
        @Override public String getColumnName(int c) { return COLUMNS[c]; }

        @Override
        public Object getValueAt(int r, int c) {
            ClimbPlanner.Step s = rows.get(r);
            return c >= 1 && c <= 4 ? s.pick() : s; // the shared map cells read the pick
        }
    }

    private static final class StepCell extends MapCells.PaintedCell {
        private final java.util.function.Function<ClimbPlanner.Step, String> text;
        private final boolean dim;

        StepCell(java.util.function.Function<ClimbPlanner.Step, String> text, boolean dim) {
            this.text = text;
            this.dim = dim;
        }

        @Override
        void paintCell(Graphics2D g) {
            value(g, text.apply((ClimbPlanner.Step) value), dim);
        }
    }

    // ---------------------------------------------------------------- the climb graph

    /**
     * The pp gained after each map as steps going up, with a line for every rival in reach:
     * where the steps cross a line, that rival is passed.
     */
    private final class PathChart extends Charts.Chart {
        private List<ClimbPlanner.Step> steps = List.of();
        private List<Player> rivals = List.of();
        private double myPp;
        private int[] xs = new int[0];

        PathChart() {
            super(260);
        }

        void update(MapFinder.Result r, ClimbPlanner.Plan p) {
            steps = p == null ? List.of() : p.steps();
            myPp = r == null ? 0 : r.player().pp();
            double reach = p == null ? 0 : Math.max(p.target(), p.gained());
            rivals = r == null ? List.of() : r.rivals().stream()
                    .filter(x -> x.pp() > myPp && x.pp() - myPp <= reach * 1.25 + 0.5)
                    .sorted(Comparator.comparingDouble(Player::pp)).toList();
            repaint();
        }

        @Override
        int itemAt(int x, int y) {
            for (int i = 0; i < xs.length; i++) if (Math.abs(xs[i] - x) <= px(10)) return i;
            return -1;
        }

        @Override
        String tip(int i) {
            ClimbPlanner.Step s = steps.get(i);
            return "<html><b>" + (i + 1) + ". " + Charts.esc(s.pick().map().fullName()) + "</b><br>"
                    + String.format(Locale.ROOT, "+%.1f pp  ·  +%.1f pp in total", s.gain(), s.total()) + "</html>";
        }

        @Override
        void paintChart(Graphics2D g) {
            if (steps.isEmpty()) {
                xs = new int[0];
                empty(g, ctx.state().hasResult() ? "Nothing to climb with" : "No plan yet");
                return;
            }
            double top = Math.max(steps.getLast().total(), rivals.isEmpty() ? 0 : rivals.getLast().pp() - myPp);
            Charts.Axis y = Charts.Axis.nice(0, top * 1.05, 4);
            Rectangle plot = plot(g, y, v -> "+" + Format.number(v));
            grid(g, plot, y, v -> v == 0 ? "0" : "+" + Format.number(v), false);
            int n = steps.size();
            double slot = (double) plot.width / n;
            FontMetrics fm = g.getFontMetrics();

            // rivals as dashed lines; their names from the top down, players too close together
            // to label share one label ("Name and 2 more")
            double reached = steps.getLast().total();
            int lastLine = Integer.MIN_VALUE;
            for (Player rival : rivals) {
                int ry = yOf(plot, y, rival.pp() - myPp, false);
                if (ry == lastLine) continue;
                lastLine = ry;
                g.setColor(Theme.withAlpha(reached >= rival.pp() - myPp ? Charts.good() : Theme.dim(), 200));
                dashed(g, plot.x, ry, plot.x + plot.width, ry);
            }
            // the climb: one step per map
            Path2D path = new Path2D.Double();
            path.moveTo(plot.x, yOf(plot, y, 0, false));
            xs = new int[n];
            for (int i = 0; i < n; i++) {
                int x0 = plot.x + (int) Math.round(slot * i);
                int x1 = plot.x + (int) Math.round(slot * (i + 1));
                xs[i] = (x0 + x1) / 2;
                int yNow = yOf(plot, y, steps.get(i).total(), false);
                path.lineTo(x0, yNow);
                path.lineTo(x1, yNow);
                if (i == hover) {
                    g.setColor(Theme.cardHover());
                    g.fillRoundRect(x0, plot.y, x1 - x0, plot.height, px(6), px(6));
                }
            }
            g.setColor(Theme.accent());
            g.setStroke(new BasicStroke(px(2.5f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(path);
            int d = px(8);
            for (int i = 0; i < n; i++) {
                int yNow = yOf(plot, y, steps.get(i).total(), false);
                g.setColor(Theme.card());
                g.fillOval(xs[i] - d / 2, yNow - d / 2, d, d);
                g.setColor(Theme.accent());
                g.drawOval(xs[i] - d / 2, yNow - d / 2, d, d);
            }
            g.setStroke(new BasicStroke(1f));
            // names on top of everything, so they stay readable where the climb crosses them
            int labelH = fm.getHeight();
            List<Player> byPp = new java.util.ArrayList<>(rivals);
            java.util.Collections.reverse(byPp);
            int i0 = 0;
            while (i0 < byPp.size()) {
                Player first = byPp.get(i0);
                int ry = yOf(plot, y, first.pp() - myPp, false);
                int i1 = i0 + 1;
                while (i1 < byPp.size() && yOf(plot, y, byPp.get(i1).pp() - myPp, false) - ry < labelH + px(2)) i1++;
                boolean passed = reached >= first.pp() - myPp;
                String name = first.name() + (i1 - i0 > 1 ? " and " + (i1 - i0 - 1) + " more" : "") + (passed ? "  ✓" : "");
                String text = Theme.ellipsize(name, fm, plot.width * 2 / 3);
                int tw = fm.stringWidth(text);
                int tx = plot.x + plot.width - tw - px(6);
                int ty = Math.max(plot.y + fm.getAscent(), ry - px(4));
                g.setColor(Theme.withAlpha(Theme.card(), 220));
                g.fillRoundRect(tx - px(4), ty - fm.getAscent(), tw + px(8), fm.getAscent() + fm.getDescent(), px(6), px(6));
                g.setColor(passed ? Charts.good() : Theme.dim());
                g.drawString(text, tx, ty);
                i0 = i1;
            }

            g.setColor(Theme.dim());
            int ly = plot.y + plot.height + px(4) + fm.getAscent();
            int every = Math.max(1, (int) Math.ceil(fm.stringWidth("25") * 2.0 / slot));
            for (int i = 0; i < n; i += every) {
                String s = String.valueOf(i + 1);
                g.drawString(s, xs[i] - fm.stringWidth(s) / 2, ly);
            }
        }
    }
}
