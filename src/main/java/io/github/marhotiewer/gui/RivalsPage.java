package io.github.marhotiewer.gui;

import io.github.marhotiewer.MapFinder;
import io.github.marhotiewer.MapFinder.Pick;
import io.github.marhotiewer.MapFinder.RivalScore;
import io.github.marhotiewer.PlayerApi.Player;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

import static io.github.marhotiewer.gui.Theme.GAP;
import static io.github.marhotiewer.gui.Theme.MARGIN;
import static io.github.marhotiewer.gui.Theme.SECTION;
import static io.github.marhotiewer.gui.Theme.px;

/**
 * The players ranked just above, globally and in the country: how far ahead they are, and for the
 * chosen rival, every map where they beat the player and what matching them is worth.
 */
@SuppressWarnings("serial") // Swing components are never serialized here
final class RivalsPage extends Page {

    /** A rival and the maps where they beat the player. */
    private record Row(Player rival, boolean sameCountry, List<Duel> duels, double bestGain) { }

    /** One map where the rival is ahead. */
    private record Duel(Pick pick, RivalScore score, double gain) { }

    private final RowModel rivals = new RowModel();
    private final JTable rivalTable = new EmptyTextTable(rivals, () -> !ctx.state().hasResult()
            ? (ctx.state().busy() ? "Loading the rivals…" : "Choose a player to see who is ranked just above them")
            : "Nobody is ranked above this player: set how many rivals to load in Settings");
    private final DuelModel duels = new DuelModel();
    private final JTable duelTable = new EmptyTextTable(duels, () -> rivalTable.getSelectedRow() < 0
            ? "Choose a rival above to see the maps they beat you on" : "No ranked maps where this rival is ahead");
    private final JLabel duelTitle = Widgets.heading("Maps they beat you on");
    private final JButton profile;
    private final JButton copy;

    RivalsPage(Ctx ctx) {
        super(ctx);
        profile = Widgets.flat("Open profile", Icons.of(Icons.Kind.LINK, 14), () -> {
            Row r = selectedRival();
            if (r != null) MapActions.browse(ctx, r.rival().profileUrl());
        });
        copy = Widgets.flat("Copy !bsr", Icons.of(Icons.Kind.COPY, 14), this::copySelectedDuels);

        setupRivalTable();
        setupDuelTable();

        JComponent top = tableCard(rivalTable, null, null);
        JPanel duelHead = Widgets.transparent(new BorderLayout(px(GAP), 0));
        duelHead.add(duelTitle, BorderLayout.WEST);
        duelHead.add(Widgets.row(GAP, copy, profile), BorderLayout.EAST);
        JComponent bottom = tableCard(duelTable, duelHead, null);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, bottom);
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setOpaque(false);
        split.setResizeWeight(0.42);
        split.setDividerSize(px(SECTION - 4));
        split.setContinuousLayout(true);

        JPanel content = Widgets.transparent(new BorderLayout());
        content.setBorder(Theme.pad(4, MARGIN, MARGIN, MARGIN));
        content.add(split, BorderLayout.CENTER);
        add(content, BorderLayout.CENTER);

        ctx.state().addListener(change -> {
            switch (change) {
                case RESULT, HIDDEN -> rebuild();
                case JOB -> rivalTable.repaint();
                case QUEUE -> duelTable.repaint();
                default -> { }
            }
        });
        ctx.covers().addListener(duelTable::repaint);
        rebuild();
    }

    @Override
    String title() {
        return "Rivals";
    }

    @Override
    String subtitle() {
        MapFinder.Result r = ctx.state().result();
        return r == null ? "The players ranked just above" : "The players ranked just above " + r.player().name()
                + ", globally and in " + (r.player().country().isEmpty() ? "their country" : r.player().country());
    }

    // ---------------------------------------------------------------- data

    private void rebuild() {
        MapFinder.Result r = ctx.state().result();
        String selectedId = selectedRival() == null ? null : selectedRival().rival().id();
        List<Row> rows = new ArrayList<>();
        if (r != null) {
            for (Player rival : r.rivals()) {
                List<Duel> list = new ArrayList<>();
                for (Pick p : r.picks()) {
                    if (ctx.state().isHidden(p.map().mapKey())) continue;
                    for (RivalScore s : p.rivals()) {
                        if (!s.rival().id().equals(rival.id())) continue;
                        double myPp = p.played() ? p.myScore().pp() : 0;
                        list.add(new Duel(p, s, r.skill().gain(myPp, s.score().pp())));
                    }
                }
                list.sort(Comparator.comparingDouble(Duel::gain).reversed());
                boolean sameCountry = !r.player().country().isEmpty() && r.player().country().equals(rival.country());
                rows.add(new Row(rival, sameCountry, List.copyOf(list), list.isEmpty() ? 0 : list.getFirst().gain()));
            }
            rows.sort(Comparator.comparingDouble((Row x) -> x.rival().pp()));
        }
        rivals.setRows(rows);
        int select = 0;
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).rival().id().equals(selectedId)) select = i;
        if (!rows.isEmpty()) {
            int view = rivalTable.convertRowIndexToView(select);
            rivalTable.setRowSelectionInterval(view, view);
        }
        showDuels();
    }

    private Row selectedRival() {
        int view = rivalTable.getSelectedRow();
        if (view < 0) return null;
        int m = rivalTable.convertRowIndexToModel(view);
        return m >= 0 && m < rivals.rows.size() ? rivals.rows.get(m) : null;
    }

    private void showDuels() {
        Row r = selectedRival();
        duels.setRows(r == null ? List.of() : r.duels());
        duelTitle.setText(r == null ? "Maps they beat you on" : "Maps " + r.rival().name() + " beats you on  ·  "
                + Format.count(r.duels().size()));
        profile.setEnabled(r != null);
        copy.setEnabled(r != null && duelTable.getSelectedRowCount() > 0);
    }

    private List<Pick> selectedDuels() {
        List<Pick> list = new ArrayList<>();
        for (int view : duelTable.getSelectedRows()) list.add(duels.rows.get(duelTable.convertRowIndexToModel(view)).pick());
        return list;
    }

    private void copySelectedDuels() {
        List<Pick> sel = selectedDuels();
        if (!sel.isEmpty()) MapActions.copyRequests(ctx, sel);
    }

    // ---------------------------------------------------------------- tables

    private JComponent tableCard(JTable table, JComponent head, JComponent foot) {
        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(Theme.card());
        Widgets.Card card = new Widgets.Card(new BorderLayout(0, px(GAP))) {
            @Override
            public void updateUI() {
                super.updateUI();
                if (scroll != null) scroll.getViewport().setBackground(Theme.card());
            }
        };
        card.setBorder(Theme.pad(6, 6, 6, 6));
        if (head != null) {
            head.setBorder(Theme.pad(8, 10, 2, 6));
            card.add(head, BorderLayout.NORTH);
        }
        card.add(scroll, BorderLayout.CENTER);
        if (foot != null) card.add(foot, BorderLayout.SOUTH);
        return card;
    }

    private static void style(JTable table, int rowHeight, String[] tips, int[] widths, int[] minimum) {
        table.setRowHeight(px(rowHeight));
        table.setShowGrid(false);
        table.setIntercellSpacing(new java.awt.Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.putClientProperty("JTable.showHorizontalLines", false);
        table.getTableHeader().setReorderingAllowed(false);
        TableCellRenderer leading = (t, v, sel, focus, row, col) -> {
            Component c = t.getTableHeader().getDefaultRenderer().getTableCellRendererComponent(t, v, sel, focus, row, col);
            if (c instanceof JLabel l) {
                l.setHorizontalAlignment(SwingConstants.LEADING);
                l.setToolTipText(tips[t.convertColumnIndexToModel(col)]);
            }
            return c;
        };
        for (int i = 0; i < widths.length; i++) {
            TableColumn col = table.getColumnModel().getColumn(i);
            col.setHeaderRenderer(leading);
            col.setPreferredWidth(px(widths[i]));
            col.setMinWidth(px(minimum[i]));
        }
    }

    private void setupRivalTable() {
        TableRowSorter<RowModel> sorter = new TableRowSorter<>(rivals);
        sorter.setComparator(0, Comparator.comparingInt((Row r) -> r.rival().rank()));
        sorter.setComparator(1, Comparator.comparing((Row r) -> r.rival().name().toLowerCase(Locale.ROOT)));
        sorter.setComparator(2, Comparator.comparingInt((Row r) -> r.sameCountry() ? r.rival().countryRank() : Integer.MAX_VALUE));
        sorter.setComparator(3, Comparator.comparingDouble((Row r) -> r.rival().pp()));
        sorter.setComparator(4, Comparator.comparingDouble((Row r) -> r.rival().pp()));
        sorter.setComparator(5, Comparator.comparingDouble((Row r) -> r.rival().averageAccuracy()));
        sorter.setComparator(6, Comparator.comparingInt((Row r) -> r.duels().size()));
        sorter.setComparator(7, Comparator.comparingDouble(Row::bestGain));
        sorter.setSortsOnUpdates(true);
        rivalTable.setRowSorter(sorter);
        rivalTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        style(rivalTable, 44, new String[]{"Global rank", null, "Rank in the player's country", "Total pp",
                        "How many pp the rival is ahead", "Average ranked accuracy",
                        "Ranked maps where the rival has the better score", "What matching the rival's best map is worth"},
                new int[]{80, 220, 90, 90, 90, 90, 100, 160}, new int[]{64, 120, 70, 70, 70, 70, 80, 120});
        rivalTable.getColumnModel().getColumn(0).setCellRenderer(new MapMetricCell<Row>(r -> new MapMetricCell.Text(
                "#" + Format.count(r.rival().rank()), false)));
        rivalTable.getColumnModel().getColumn(1).setCellRenderer(new NameCell());
        rivalTable.getColumnModel().getColumn(2).setCellRenderer(new MapMetricCell<Row>(r -> new MapMetricCell.Text(
                r.sameCountry() && r.rival().countryRank() > 0 ? "#" + Format.count(r.rival().countryRank()) + " " + r.rival().country()
                        : r.rival().country().isEmpty() ? "–" : r.rival().country(), true)));
        rivalTable.getColumnModel().getColumn(3).setCellRenderer(new MapMetricCell<Row>(r -> new MapMetricCell.Text(
                Format.count(Math.round(r.rival().pp())) + " pp", false)));
        rivalTable.getColumnModel().getColumn(4).setCellRenderer(new MapMetricCell<Row>(r -> {
            MapFinder.Result res = ctx.state().result();
            double gap = res == null ? 0 : r.rival().pp() - res.player().pp();
            return new MapMetricCell.Text("+" + String.format(Locale.ROOT, "%.1f", Math.max(0, gap)) + " pp", true);
        }));
        rivalTable.getColumnModel().getColumn(5).setCellRenderer(new MapMetricCell<Row>(r -> new MapMetricCell.Text(
                r.rival().averageAccuracy() > 0 ? Format.accuracy(r.rival().averageAccuracy()) : "–", true)));
        rivalTable.getColumnModel().getColumn(6).setCellRenderer(new MapMetricCell<Row>(r -> new MapMetricCell.Text(
                Format.count(r.duels().size()), false)));
        rivalTable.getColumnModel().getColumn(7).setCellRenderer(new MapMetricCell<Row>(r -> new MapMetricCell.Text(
                r.duels().isEmpty() ? "–" : "+" + String.format(Locale.ROOT, "%.1f", r.bestGain()) + " pp", false)));
        rivalTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) showDuels();
        });
        rivalTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                Row r = selectedRival();
                if (e.getClickCount() == 2 && r != null) MapActions.browse(ctx, r.rival().profileUrl());
            }
        });
        rivalTable.setToolTipText("Double-click a rival to open their profile");
    }

    private void setupDuelTable() {
        TableRowSorter<DuelModel> sorter = new TableRowSorter<>(duels);
        sorter.setSortable(0, false);
        sorter.setComparator(1, Comparator.comparing((Duel d) -> d.pick().map().fullName().toLowerCase(Locale.ROOT)));
        sorter.setComparator(2, Comparator.comparingInt((Duel d) -> d.pick().map().difficulty()));
        sorter.setComparator(3, Comparator.comparingDouble((Duel d) -> d.pick().map().stars()));
        sorter.setComparator(4, Comparator.comparingDouble((Duel d) -> d.pick().played() ? d.pick().myScore().accuracy() : -1));
        sorter.setComparator(5, Comparator.comparingDouble((Duel d) -> d.score().score().accuracy()));
        sorter.setComparator(6, Comparator.comparingDouble(Duel::gain));
        duelTable.setRowSorter(sorter);
        duelTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        style(duelTable, 52, new String[]{null, null, null, "Star rating", "The player's accuracy", "The rival's accuracy",
                        "How much the player's total pp grows by matching the rival's score"},
                new int[]{58, 300, 110, 70, 90, 90, 110}, new int[]{58, 140, 92, 60, 76, 76, 90});
        duelTable.getColumnModel().getColumn(0).setMaxWidth(px(58));
        duelTable.getColumnModel().getColumn(0).setCellRenderer(new MapCells.CoverRenderer(ctx));
        duelTable.getColumnModel().getColumn(1).setCellRenderer(new MapCells.MapRenderer(ctx));
        duelTable.getColumnModel().getColumn(2).setCellRenderer(new MapCells.DifficultyRenderer());
        duelTable.getColumnModel().getColumn(3).setCellRenderer(new MapCells.StarsRenderer());
        duelTable.getColumnModel().getColumn(4).setCellRenderer(new MapMetricCell<Duel>(d -> new MapMetricCell.Text(
                d.pick().played() ? Format.accuracy(d.pick().myScore().accuracy()) : "Not played", !d.pick().played())));
        duelTable.getColumnModel().getColumn(5).setCellRenderer(new MapMetricCell<Duel>(d -> new MapMetricCell.Text(
                Format.accuracy(d.score().score().accuracy()), false)));
        duelTable.getColumnModel().getColumn(6).setCellRenderer(new MapMetricCell<Duel>(d -> new MapMetricCell.Text(
                d.gain() >= 0.05 ? "+" + String.format(Locale.ROOT, "%.1f", d.gain()) + " pp" : "–", d.gain() < 0.05)));
        duelTable.getSelectionModel().addListSelectionListener(e -> copy.setEnabled(duelTable.getSelectedRowCount() > 0));
        duelTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (javax.swing.SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2 && duelTable.rowAtPoint(e.getPoint()) >= 0
                        && duelTable.columnAtPoint(e.getPoint()) != 0) {
                    copySelectedDuels();
                }
            }
        });
        duelTable.setToolTipText("Double-click a map to copy its !bsr request · click the cover or press Space to hear it");
        MapCells.installPreviews(ctx, duelTable, 0, row -> duels.rows.get(duelTable.convertRowIndexToModel(row)).pick().map());
    }

    // ---------------------------------------------------------------- models and cells

    private static final class RowModel extends AbstractTableModel {
        private static final String[] COLUMNS = {"Rank", "Player", "Country", "pp", "Ahead by", "Accuracy", "Maps ahead", "Best to match"};
        private List<Row> rows = List.of();

        void setRows(List<Row> list) {
            rows = List.copyOf(list);
            fireTableDataChanged();
        }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return COLUMNS.length; }
        @Override public String getColumnName(int c) { return COLUMNS[c]; }
        @Override public Class<?> getColumnClass(int c) { return Row.class; }
        @Override public Object getValueAt(int r, int c) { return rows.get(r); }
    }

    private static final class DuelModel extends AbstractTableModel {
        private static final String[] COLUMNS = {"", "Map", "Difficulty", "★", "You", "Rival", "+pp if matched"};
        private List<Duel> rows = List.of();

        void setRows(List<Duel> list) {
            rows = List.copyOf(list);
            fireTableDataChanged();
        }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return COLUMNS.length; }
        @Override public String getColumnName(int c) { return COLUMNS[c]; }
        @Override public Class<?> getColumnClass(int c) { return Duel.class; }

        @Override
        public Object getValueAt(int r, int c) {
            Duel d = rows.get(r);
            return c <= 3 ? d.pick() : d; // the shared map cells read the pick
        }
    }

    /** A rival's name, with a dot in the ranking's color when they are from the player's country. */
    private final class NameCell extends MapCells.PaintedCell {
        @Override
        void paintCell(Graphics2D g) {
            Row r = (Row) value;
            int x = px(6);
            if (r.sameCountry()) {
                int dot = px(8);
                g.setColor(Theme.accent());
                g.fillOval(x, (getHeight() - dot) / 2, dot, dot);
                x += dot + px(8);
            }
            text(g, r.rival().name(), x, Theme.font(Font.BOLD, 0), fg());
        }
    }

    /** One line of text from the row, normal or dimmed. */
    static final class MapMetricCell<T> extends MapCells.PaintedCell {
        record Text(String text, boolean dim) { }

        private final Function<T, Text> text;

        MapMetricCell(Function<T, Text> text) {
            this.text = text;
        }

        @Override
        @SuppressWarnings("unchecked")
        void paintCell(Graphics2D g) {
            Text t = text.apply((T) value);
            text(g, t.text(), px(6), Theme.font(t.dim() ? Font.PLAIN : Font.BOLD, -1), t.dim() ? dimFg() : fg());
        }
    }

    /** A table that says why it is empty. */
    private static final class EmptyTextTable extends JTable {
        private final java.util.function.Supplier<String> emptyText;

        EmptyTextTable(javax.swing.table.TableModel model, java.util.function.Supplier<String> emptyText) {
            super(model);
            this.emptyText = emptyText;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getRowCount() > 0) return;
            Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
            g2.setFont(Theme.font(Font.PLAIN, 1));
            g2.setColor(Theme.dim());
            Theme.drawCentered(g2, emptyText.get(), 0, 0, getWidth(), Math.max(getHeight(), getParent().getHeight()));
            g2.dispose();
        }
    }
}
