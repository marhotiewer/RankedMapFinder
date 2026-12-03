package io.github.marhotiewer.gui;

import io.github.marhotiewer.ClimbPlanner;
import io.github.marhotiewer.MapFinder;
import io.github.marhotiewer.MapFinder.Pick;
import io.github.marhotiewer.PlaylistExport;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FileDialog;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static io.github.marhotiewer.gui.Theme.GAP;
import static io.github.marhotiewer.gui.Theme.MARGIN;
import static io.github.marhotiewer.gui.Theme.SECTION;
import static io.github.marhotiewer.gui.Theme.px;

/**
 * The maps to play next on stream, in order. Collect them from any list while the streamer plays,
 * then press Copy next: the first request is on the clipboard and leaves the queue. The queue is
 * remembered per ranking and can be saved as a Beat Saber playlist.
 */
@SuppressWarnings("serial") // Swing components are never serialized here
final class QueuePage extends Page {

    private static final String[] COLUMNS = {"#", "", "Map", "Difficulty", "★", "Expected", "+pp", "!bsr"};

    private final QueueModel model = new QueueModel();
    private final JTable table = new JTable(model) {
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getRowCount() > 0) return;
            Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
            g2.setFont(Theme.font(Font.PLAIN, 1));
            g2.setColor(Theme.dim());
            String text = !ctx.state().hasResult() && !ctx.state().queue().isEmpty()
                    ? "Load the player to see the " + Format.plural(ctx.state().queue().size(), "queued map", "queued maps")
                    : "Nothing queued yet: press Q on a map, or use Queue in any list";
            Theme.drawCentered(g2, text, 0, 0, getWidth(), Math.max(getHeight(), getParent().getHeight()));
            g2.dispose();
        }
    };
    private final JLabel summary = new JLabel(" ");
    private final JLabel summaryDetail = Widgets.dim(" ");
    private final JButton next;
    private final JButton copyAll;
    private final JButton up;
    private final JButton down;
    private final JButton remove;
    private final JButton clear;
    private final JButton export;

    QueuePage(Ctx ctx) {
        super(ctx);
        summary.setFont(Theme.font(Font.BOLD, 4));
        next = Widgets.primary("Copy next", Icons.of(Icons.Kind.NEXT, 16, Color.WHITE), this::copyNext);
        next.setToolTipText("Copy the first map's !bsr request and take it off the queue");
        copyAll = Widgets.button("Copy all", Icons.of(Icons.Kind.COPY, 16), () -> MapActions.copyRequests(ctx, model.rows));
        copyAll.setToolTipText("Copy every request, one per line");
        up = Widgets.button("", Icons.of(Icons.Kind.UP, 16), () -> move(-1));
        up.setToolTipText("Move up (Alt+Up)");
        down = Widgets.button("", Icons.of(Icons.Kind.DOWN, 16), () -> move(1));
        down.setToolTipText("Move down (Alt+Down)");
        remove = Widgets.button("Remove", Icons.of(Icons.Kind.CLOSE, 16), this::removeSelected);
        remove.setToolTipText("Take the selected maps off the queue (Delete)");
        clear = Widgets.button("Clear", Icons.of(Icons.Kind.TRASH, 16), () -> {
            int n = ctx.state().queue().size();
            ctx.controller().setQueue(List.of());
            ctx.log().info("Cleared the queue (" + Format.plural(n, "map", "maps") + ")");
        });
        export = Widgets.button("Save playlist…", Icons.of(Icons.Kind.EXPORT, 16), this::exportPlaylist);
        export.setToolTipText("Save the queue as a Beat Saber playlist (.bplist)");

        setupTable();
        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(Theme.card());
        Widgets.Card card = new Widgets.Card(new BorderLayout()) {
            @Override
            public void updateUI() {
                super.updateUI();
                if (scroll != null) scroll.getViewport().setBackground(Theme.card());
            }
        };
        card.setBorder(Theme.pad(6, 6, 6, 6));
        card.add(scroll, BorderLayout.CENTER);

        JPanel head = Widgets.transparent(new BorderLayout(px(SECTION), 0));
        head.add(Widgets.column(4, summary, summaryDetail), BorderLayout.CENTER);
        head.add(Widgets.centered(Widgets.row(GAP, export, clear)), BorderLayout.EAST);

        JPanel bottom = Widgets.transparent(new BorderLayout(px(GAP), 0));
        bottom.add(Widgets.row(GAP, up, down, remove), BorderLayout.WEST);
        bottom.add(Widgets.row(GAP, copyAll, next), BorderLayout.EAST);

        JPanel content = Widgets.transparent(new BorderLayout(0, px(SECTION - 4)));
        content.setBorder(Theme.pad(4, MARGIN, MARGIN - 4, MARGIN));
        content.add(head, BorderLayout.NORTH);
        content.add(card, BorderLayout.CENTER);
        content.add(bottom, BorderLayout.SOUTH);
        add(content, BorderLayout.CENTER);

        ctx.state().addListener(change -> {
            switch (change) {
                case RESULT, QUEUE -> rebuild();
                case HIDDEN -> table.repaint();
                default -> { }
            }
        });
        ctx.covers().addListener(table::repaint);
        rebuild();
    }

    @Override
    String title() {
        return "Queue";
    }

    @Override
    String subtitle() {
        return "The maps to play next on stream  ·  Copy next puts the first request on the clipboard";
    }

    @Override
    void shown() {
        table.requestFocusInWindow();
    }

    // ---------------------------------------------------------------- actions

    private void rebuild() {
        List<String> keys = selectedKeys();
        List<Pick> rows = new ArrayList<>();
        for (String k : ctx.state().queue()) {
            Pick p = ctx.state().pick(k);
            if (p != null) rows.add(p);
        }
        model.setRows(rows);
        for (int i = 0; i < rows.size(); i++) {
            if (keys.contains(rows.get(i).map().mapKey())) table.getSelectionModel().addSelectionInterval(i, i);
        }

        MapFinder.Result r = ctx.state().result();
        if (rows.isEmpty()) {
            summary.setText(ctx.state().queue().isEmpty() ? "The queue is empty" : Format.plural(ctx.state().queue().size(), "map", "maps") + " queued");
            summaryDetail.setText("Collect maps while the streamer plays: Q on any map, or the Queue buttons.");
        } else {
            int seconds = rows.stream().mapToInt(p -> p.map().durationSeconds()).sum();
            double gain = r == null ? 0 : ClimbPlanner.combinedGain(r.skill().ppList(), rows);
            summary.setText(Format.plural(rows.size(), "map", "maps") + (seconds > 0 ? "  ·  about " + Format.playTime(seconds) : ""));
            summaryDetail.setText(gain >= 0.05 ? String.format(Locale.ROOT, "+%.1f pp if all are played at the expected accuracy", gain)
                    + (r != null && io.github.marhotiewer.Category.rivalsPassed(gain, r) > 0
                    ? "  ·  passes " + Format.plural(io.github.marhotiewer.Category.rivalsPassed(gain, r), "rival", "rivals") : "")
                    : "No pp to gain from these at the expected accuracy: just for fun");
        }
        updateButtons();
    }

    private List<String> selectedKeys() {
        List<String> keys = new ArrayList<>();
        for (int row : table.getSelectedRows()) if (row < model.rows.size()) keys.add(model.rows.get(row).map().mapKey());
        return keys;
    }

    private void updateButtons() {
        boolean any = !model.rows.isEmpty();
        int[] sel = table.getSelectedRows();
        next.setEnabled(any);
        copyAll.setEnabled(any);
        export.setEnabled(any);
        clear.setEnabled(!ctx.state().queue().isEmpty());
        remove.setEnabled(sel.length > 0);
        up.setEnabled(sel.length > 0 && sel[0] > 0);
        down.setEnabled(sel.length > 0 && sel[sel.length - 1] < model.rows.size() - 1);
        Widgets.restylePrimary(next);
    }

    /** Copies the first map's request and takes it off the queue. */
    private void copyNext() {
        if (model.rows.isEmpty()) return;
        Pick first = model.rows.getFirst();
        MapActions.copyRequests(ctx, List.of(first));
        ctx.controller().dequeue(List.of(first.map().mapKey()));
        if (!model.rows.isEmpty()) {
            ctx.frame().toast(Toast.Kind.INFO, "Up next", model.rows.getFirst().map().fullName() + " · "
                    + Format.plural(model.rows.size(), "map", "maps") + " left in the queue.");
        }
    }

    private void removeSelected() {
        List<String> keys = selectedKeys();
        if (!keys.isEmpty()) ctx.controller().dequeue(keys);
    }

    /** Moves the selected maps one place up (-1) or down (+1). */
    private void move(int direction) {
        int[] sel = table.getSelectedRows();
        if (sel.length == 0) return;
        List<String> keys = new ArrayList<>(model.rows.stream().map(p -> p.map().mapKey()).toList());
        List<String> moving = selectedKeys();
        if (direction < 0 && sel[0] == 0 || direction > 0 && sel[sel.length - 1] == keys.size() - 1) return;
        if (direction < 0) {
            for (int i : sel) java.util.Collections.swap(keys, i, i - 1);
        } else {
            for (int j = sel.length - 1; j >= 0; j--) java.util.Collections.swap(keys, sel[j], sel[j] + 1);
        }
        // keys of maps not in the loaded list keep their place at the end
        List<String> rest = new ArrayList<>(ctx.state().queue());
        rest.removeAll(keys);
        keys.addAll(rest);
        ctx.controller().setQueue(keys);
        table.clearSelection();
        for (int i = 0; i < model.rows.size(); i++) {
            if (moving.contains(model.rows.get(i).map().mapKey())) table.addRowSelectionInterval(i, i);
        }
    }

    private void exportPlaylist() {
        FileDialog dialog = new FileDialog(ctx.frame(), "Save the queue as a playlist", FileDialog.SAVE);
        dialog.setFile("RankedMapFinder queue.bplist");
        dialog.setVisible(true);
        if (dialog.getFile() == null) return;
        String name = dialog.getFile().toLowerCase(Locale.ROOT).endsWith(".bplist") ? dialog.getFile() : dialog.getFile() + ".bplist";
        Path file = Path.of(dialog.getDirectory(), name);
        MapFinder.Result r = ctx.state().result();
        String author = r != null ? r.player().name() : "RankedMapFinder";
        List<io.github.marhotiewer.RankedMap> maps = model.rows.stream().map(Pick::map).toList();
        try {
            PlaylistExport.write(file, "Stream queue", author, maps);
            ctx.frame().toast(Toast.Kind.SUCCESS, "Playlist saved", file.getFileName() + " · "
                    + Format.plural(maps.size(), "map", "maps") + ". Put it in Beat Saber's Playlists folder.");
            ctx.log().success("Saved the queue as " + file);
        } catch (IOException e) {
            ctx.frame().toast(Toast.Kind.ERROR, "Could not save the playlist", e.getMessage());
        }
    }

    // ---------------------------------------------------------------- table

    private void setupTable() {
        table.setRowHeight(px(56));
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        int[] widths = {40, 64, 320, 110, 70, 90, 80, 80};
        for (int i = 0; i < widths.length; i++) {
            TableColumn col = table.getColumnModel().getColumn(i);
            col.setPreferredWidth(px(widths[i]));
            if (i <= 1) col.setMaxWidth(px(widths[i]));
        }
        TableCellRenderer leading = (t, v, sel, focus, row, col) -> {
            Component c = t.getTableHeader().getDefaultRenderer().getTableCellRendererComponent(t, v, sel, focus, row, col);
            if (c instanceof JLabel l) l.setHorizontalAlignment(SwingConstants.LEADING);
            return c;
        };
        for (int i = 0; i < COLUMNS.length; i++) table.getColumnModel().getColumn(i).setHeaderRenderer(leading);
        table.getColumnModel().getColumn(0).setCellRenderer(new Cell(p -> String.valueOf(model.rows.indexOf(p) + 1), false));
        table.getColumnModel().getColumn(1).setCellRenderer(new MapCells.CoverRenderer(ctx));
        table.getColumnModel().getColumn(2).setCellRenderer(new MapCells.MapRenderer(ctx, false));
        table.getColumnModel().getColumn(3).setCellRenderer(new MapCells.DifficultyRenderer());
        table.getColumnModel().getColumn(4).setCellRenderer(new MapCells.StarsRenderer());
        table.getColumnModel().getColumn(5).setCellRenderer(new Cell(p -> Format.accuracy(p.expectedAcc()), true));
        table.getColumnModel().getColumn(6).setCellRenderer(new Cell(p -> p.gain() >= 0.05
                ? String.format(Locale.ROOT, "+%.1f", p.gain()) : "–", false));
        table.getColumnModel().getColumn(7).setCellRenderer(new Cell(p -> p.map().key().isEmpty() ? "–" : p.map().key(), true));
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) updateButtons();
        });

        MapCells.installPreviews(ctx, table, 1, row -> model.rows.get(row).map());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                if (row < 0 || table.columnAtPoint(e.getPoint()) == 1) return;
                if (javax.swing.SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    MapActions.copyRequests(ctx, List.of(model.rows.get(row)));
                } else if (javax.swing.SwingUtilities.isRightMouseButton(e)) {
                    ctx.frame().showDetails(model.rows.get(row));
                }
            }
        });
        table.registerKeyboardAction(e -> removeSelected(), KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), JComponent.WHEN_FOCUSED);
        table.registerKeyboardAction(e -> move(-1), KeyStroke.getKeyStroke(KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK), JComponent.WHEN_FOCUSED);
        table.registerKeyboardAction(e -> move(1), KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK), JComponent.WHEN_FOCUSED);
        table.registerKeyboardAction(e -> {
            int row = table.getSelectedRow();
            if (row >= 0) ctx.frame().showDetails(model.rows.get(row));
        }, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), JComponent.WHEN_FOCUSED);
        table.setToolTipText("Double-click to copy a request without taking it off · Space to hear it · Delete to remove");
    }

    private static final class QueueModel extends AbstractTableModel {
        private List<Pick> rows = List.of();

        void setRows(List<Pick> list) {
            rows = List.copyOf(list);
            fireTableDataChanged();
        }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return COLUMNS.length; }
        @Override public String getColumnName(int c) { return COLUMNS[c]; }
        @Override public Object getValueAt(int r, int c) { return rows.get(r); }
    }

    private static final class Cell extends MapCells.PaintedCell {
        private final java.util.function.Function<Pick, String> text;
        private final boolean dim;

        Cell(java.util.function.Function<Pick, String> text, boolean dim) {
            this.text = text;
            this.dim = dim;
        }

        @Override
        void paintCell(Graphics2D g) {
            text(g, text.apply((Pick) value), px(8), Theme.font(dim ? Font.PLAIN : Font.BOLD, -1), dim ? dimFg() : fg());
        }
    }
}
