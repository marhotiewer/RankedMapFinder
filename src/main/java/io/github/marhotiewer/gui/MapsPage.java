package io.github.marhotiewer.gui;

import io.github.marhotiewer.Category;
import io.github.marhotiewer.MapFinder;
import io.github.marhotiewer.MapFinder.Pick;
import io.github.marhotiewer.RankedMap;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static io.github.marhotiewer.gui.Theme.GAP;
import static io.github.marhotiewer.gui.Theme.MARGIN;
import static io.github.marhotiewer.gui.Theme.SECTION;
import static io.github.marhotiewer.gui.Theme.px;

/**
 * The suggestions, one list per {@link Category}: pick a list, narrow it down by stars or text,
 * and double-click a map to copy its {@code !bsr} request for the stream chat.
 */
@SuppressWarnings("serial") // Swing components are never serialized here
final class MapsPage extends Page {

    private static final String[] COLUMNS = {"", "Map", "Difficulty", "★", "Tech", "You", "Expected", "+pp", "Rivals",
            "Why", "!bsr"};
    /** Header tooltips, by column; null for none. */
    private static final String[] COLUMN_TIPS = {null, null, null,
            "Star rating on the ranking you climb",
            "BeatLeader's tech rating: how technical the map is (higher is more technical)",
            "The player's accuracy on the map, if played",
            "The accuracy the player can be expected to get: a line through their top plays' accuracy against stars",
            "How much the player's total pp grows with the expected score (each next score counts 0.965×)",
            "How many of the players ranked just above beat the player's score on this map",
            "Why the map is in this list",
            "The BeatSaver key: double-click a row to copy the !bsr request"};
    private static final String[] STYLES = {"Any style", "Acc", "Tech", "Midspeed", "Speed"};
    private static final int[] STYLE_FLAGS = {0, RankedMap.STYLE_ACC, RankedMap.STYLE_TECH, RankedMap.STYLE_MIDSPEED, RankedMap.STYLE_SPEED};
    private static final int COVER = 0, MAP = 1, DIFF = 2, STARS = 3, TECH = 4, YOU = 5, EXPECTED = 6, GAIN = 7,
            RIVALS = 8, WHY = 9, KEY = 10;

    private final PickModel model = new PickModel();
    private final JTable table = new JTable(model) {
        /** Fill the width, unless even the columns' minimum widths do not fit: then scroll sideways. */
        @Override
        public boolean getScrollableTracksViewportWidth() {
            int minimum = 0;
            for (int i = 0; i < getColumnModel().getColumnCount(); i++) minimum += getColumnModel().getColumn(i).getMinWidth();
            return getParent() == null || getParent().getWidth() >= minimum;
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            int row = rowAtPoint(e.getPoint());
            return row < 0 ? null : tooltip(model.rows.get(convertRowIndexToModel(row)));
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getRowCount() > 0) return;
            Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
            g2.setFont(Theme.font(Font.PLAIN, 1));
            g2.setColor(Theme.dim());
            String text = !ctx.controller().hasPlayer() ? "Choose a player to see the maps for them"
                    : !ctx.state().hasResult() ? (ctx.state().busy() ? "Loading the player, the ranked list and the rivals…"
                    : "Press Refresh to load the maps")
                    : category == Category.RIVALS && ctx.state().result().rivals().isEmpty() ? "No rivals loaded: see Settings"
                    : "No maps match these filters";
            Theme.drawCentered(g2, text, 0, 0, getWidth(), Math.max(getHeight(), getParent().getHeight()));
            g2.dispose();
        }
    };
    private final TableRowSorter<PickModel> sorter = new TableRowSorter<>(model);

    private Category category;
    private final JLabel description = Widgets.dim(" ");
    private final JTextField search = new JTextField();
    private final JSpinner minStars = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 20.0, 0.1));
    private final JSpinner maxStars = new JSpinner(new SpinnerNumberModel(20.0, 0.0, 20.0, 0.1));
    private final JButton yourRange;
    private final JCheckBox unplayedOnly = new JCheckBox("Unplayed only");
    private final JCheckBox showHidden = new JCheckBox("Show hidden");
    private final JLabel countLabel = Widgets.dim("");
    private final JButton copyButton;
    private final JButton hideButton;
    private final JButton queueButton;
    private final JButton surpriseButton;
    private final javax.swing.JComboBox<String> style = new javax.swing.JComboBox<>(STYLES);
    private boolean updatingFilter; // true while the filter controls are set from the state

    private final Timer refilter = new Timer(150, e -> ctx.controller().setSearch(search.getText()));
    private final Timer starsChanged = new Timer(250, e -> applyStars());

    MapsPage(Ctx ctx) {
        super(ctx);
        category = ctx.settings().category();
        refilter.setRepeats(false);
        starsChanged.setRepeats(false);

        copyButton = Widgets.primary("Copy !bsr", Icons.of(Icons.Kind.COPY, 16, Color.WHITE), () -> MapActions.copyRequests(ctx, selection()));
        copyButton.setToolTipText("Copy the request of the selected map for the stream chat (or double-click it)");
        hideButton = Widgets.button("Hide", Icons.of(Icons.Kind.HIDE, 16), this::toggleHidden);
        hideButton.setToolTipText("Hide the selected maps, e.g. once they have been played");
        queueButton = Widgets.button("Queue", Icons.of(Icons.Kind.QUEUE, 16), () -> MapActions.queue(ctx, selection()));
        queueButton.setToolTipText("Add the selected maps to the stream queue (Q)");
        surpriseButton = Widgets.button("Surprise me", Icons.of(Icons.Kind.SHUFFLE, 16), this::surprise);
        surpriseButton.setToolTipText("Pick a random map from the top of this list and play its preview");
        yourRange = Widgets.button("Your range", null, () -> ctx.controller().setStars(Double.NaN, Double.NaN));
        yourRange.setToolTipText("Back to the player's own range: comfort floor to one star past their hardest top play");

        setupTable();
        JScrollPane tableScroll = new JScrollPane(table);
        tableScroll.setBorder(BorderFactory.createEmptyBorder());
        tableScroll.getViewport().setBackground(Theme.card());
        Widgets.Card tableCard = new Widgets.Card(new BorderLayout()) {
            @Override
            public void updateUI() {
                super.updateUI();
                if (tableScroll != null) tableScroll.getViewport().setBackground(Theme.card());
            }
        };
        tableCard.setBorder(Theme.pad(6, 6, 6, 6));
        tableCard.add(tableScroll, BorderLayout.CENTER);

        JPanel top = Widgets.transparent(new BorderLayout(0, px(GAP + 2)));
        top.add(categoryBar(), BorderLayout.NORTH);
        top.add(filterBar(), BorderLayout.SOUTH);

        JPanel bottom = Widgets.transparent(new BorderLayout(px(GAP), 0));
        bottom.add(countLabel, BorderLayout.WEST);
        bottom.add(Widgets.row(GAP, surpriseButton, hideButton, queueButton, copyButton), BorderLayout.EAST);

        JPanel content = Widgets.transparent(new BorderLayout(0, px(SECTION - 4)));
        content.setBorder(Theme.pad(4, MARGIN, MARGIN - 4, MARGIN));
        content.add(top, BorderLayout.NORTH);
        content.add(tableCard, BorderLayout.CENTER);
        content.add(bottom, BorderLayout.SOUTH);
        add(content, BorderLayout.CENTER);

        ctx.state().addListener(change -> {
            switch (change) {
                case RESULT, FILTER, HIDDEN -> {
                    syncFilterControls();
                    rebuild();
                }
                case JOB -> table.repaint(); // the empty-table text says whether it is loading
                case QUEUE -> {
                    table.repaint();
                    updateButtons();
                }
            }
        });
        ctx.covers().addListener(table::repaint);
        syncFilterControls();
        rebuild();
    }

    @Override
    String title() {
        return "Maps";
    }

    @Override
    String subtitle() {
        MapFinder.Result r = ctx.state().result();
        return r == null ? "Ranked maps worth playing" : "Ranked " + r.request().platform().displayName() + " maps for "
                + r.player().name() + "  ·  double-click a map to copy its !bsr";
    }

    @Override
    void shown() {
        table.requestFocusInWindow();
    }

    // ---------------------------------------------------------------- bars

    private JComponent categoryBar() {
        Category[] all = Category.values();
        String[] labels = java.util.Arrays.stream(all).map(Category::displayName).toArray(String[]::new);
        Widgets.Segmented segments = new Widgets.Segmented(labels, category.ordinal(), 0, i -> {
            category = all[i];
            ctx.controller().setCategory(category);
            sorter.setSortKeys(null); // each list has its own order
            rebuild();
        });
        JPanel bar = Widgets.transparent(new BorderLayout(px(SECTION), 0));
        bar.add(segments, BorderLayout.WEST);
        bar.add(description, BorderLayout.CENTER);
        return bar;
    }

    private JPanel filterBar() {
        search.putClientProperty("JTextField.placeholderText", "Search songs, artists, mappers, keys…");
        search.putClientProperty("JTextField.leadingIcon", Icons.of(Icons.Kind.SEARCH, 16));
        search.putClientProperty("JTextField.showClearButton", true);
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { refilter.restart(); }
            @Override public void removeUpdate(DocumentEvent e) { refilter.restart(); }
            @Override public void changedUpdate(DocumentEvent e) { refilter.restart(); }
        });
        for (JSpinner sp : new JSpinner[]{minStars, maxStars}) {
            sp.setEditor(new JSpinner.NumberEditor(sp, "0.0"));
            ((JSpinner.DefaultEditor) sp.getEditor()).getTextField().setColumns(3);
            sp.addChangeListener(e -> {
                if (!updatingFilter) starsChanged.restart();
            });
        }
        minStars.setToolTipText("The lowest stars to suggest: by default the player's comfort floor (a quarter of their top 50 plays are below it)");
        maxStars.setToolTipText("The highest stars to suggest: by default one star past the player's hardest top play");
        unplayedOnly.setToolTipText("Only maps the player has not played yet");
        showHidden.setToolTipText("Also show the maps you hid");
        unplayedOnly.addActionListener(e -> ctx.controller().setUnplayedOnly(unplayedOnly.isSelected()));
        showHidden.addActionListener(e -> ctx.controller().setShowHidden(showHidden.isSelected()));
        unplayedOnly.setOpaque(false);
        showHidden.setOpaque(false);

        JPanel stars = Widgets.row(6, Widgets.dim("★"), minStars, Widgets.dim("to"), maxStars);
        style.setToolTipText("Only maps of one style (BeatLeader's map types: acc, tech, midspeed or speed)");
        style.addActionListener(e -> {
            if (!updatingFilter) ctx.controller().setStyle(STYLE_FLAGS[Math.max(0, style.getSelectedIndex())]);
        });
        JPanel right = Widgets.row(GAP, style, stars, yourRange, unplayedOnly, showHidden);

        JPanel bar = Widgets.transparent(new BorderLayout(px(SECTION), 0));
        bar.add(search, BorderLayout.CENTER);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    /** Sets the filter controls from the state, without feeding the change back. */
    private void syncFilterControls() {
        updatingFilter = true;
        try {
            Category.Filter f = ctx.state().filter();
            minStars.setValue(Math.clamp(f.minStars(), 0, 20));
            maxStars.setValue(Math.clamp(f.maxStars(), 0, 20));
            unplayedOnly.setSelected(f.unplayedOnly());
            showHidden.setSelected(f.showHidden());
            for (int i = 0; i < STYLE_FLAGS.length; i++) if (STYLE_FLAGS[i] == f.style()) style.setSelectedIndex(i);
            boolean custom = !Double.isNaN(ctx.state().minStarsSetting()) || !Double.isNaN(ctx.state().maxStarsSetting());
            yourRange.setEnabled(custom);
        } finally {
            updatingFilter = false;
        }
    }

    private void applyStars() {
        double min = ((Number) minStars.getValue()).doubleValue();
        double max = ((Number) maxStars.getValue()).doubleValue();
        if (min > max) { // keep the range valid as you type
            max = min;
        }
        ctx.controller().setStars(min, max);
    }

    // ---------------------------------------------------------------- list

    private void rebuild() {
        description.setText(category.description());
        MapFinder.Result r = ctx.state().result();
        List<String> selected = selection().stream().map(p -> p.map().mapKey()).toList();
        model.setRows(r == null ? List.of() : category.select(r, ctx.state().filter()));
        // keep the selection across refreshes, e.g. after hiding a map
        ListSelectionModel sel = table.getSelectionModel();
        sel.setValueIsAdjusting(true);
        for (int view = 0; view < table.getRowCount(); view++) {
            if (selected.contains(model.rows.get(table.convertRowIndexToModel(view)).map().mapKey())) {
                sel.addSelectionInterval(view, view);
            }
        }
        sel.setValueIsAdjusting(false);
        updateCount();
        updateButtons();
    }

    private void updateCount() {
        MapFinder.Result r = ctx.state().result();
        if (r == null) {
            countLabel.setText("");
            return;
        }
        Category.Filter f = ctx.state().filter();
        int hidden = ctx.state().hidden().size();
        countLabel.setText(Format.plural(model.rows.size(), "map", "maps") + "  ·  " + Format.stars(f.minStars()) + " to "
                + Format.stars(f.maxStars()) + " ★" + (hidden > 0 && !f.showHidden() ? "  ·  " + Format.count(hidden) + " hidden" : ""));
    }

    /** The selected picks, in view order. */
    private List<Pick> selection() {
        List<Pick> list = new ArrayList<>();
        for (int view : table.getSelectedRows()) {
            int m = table.convertRowIndexToModel(view);
            if (m >= 0 && m < model.rows.size()) list.add(model.rows.get(m));
        }
        return list;
    }

    private void updateButtons() {
        List<Pick> sel = selection();
        copyButton.setEnabled(!sel.isEmpty());
        boolean allQueued = !sel.isEmpty() && sel.stream().allMatch(p -> ctx.state().isQueued(p.map().mapKey()));
        queueButton.setEnabled(!sel.isEmpty() && !allQueued);
        queueButton.setText(allQueued ? "Queued" : "Queue");
        surpriseButton.setEnabled(model.rows.size() > 0);
        boolean allHidden = !sel.isEmpty() && sel.stream().allMatch(p -> ctx.state().isHidden(p.map().mapKey()));
        hideButton.setText(allHidden ? "Show again" : "Hide");
        hideButton.setIcon(Icons.of(allHidden ? Icons.Kind.SHOW : Icons.Kind.HIDE, 16));
        hideButton.setEnabled(!sel.isEmpty());
        Widgets.restylePrimary(copyButton);
    }

    private void toggleHidden() {
        List<Pick> sel = selection();
        if (sel.isEmpty()) return;
        boolean hide = !sel.stream().allMatch(p -> ctx.state().isHidden(p.map().mapKey()));
        ctx.controller().hide(sel.stream().map(p -> p.map().mapKey()).toList(), hide);
        if (hide && !ctx.state().showHidden()) {
            ctx.frame().toast(Toast.Kind.INFO, sel.size() == 1 ? "Map hidden" : Format.plural(sel.size(), "map", "maps") + " hidden",
                    "Tick Show hidden to see hidden maps again.");
        }
    }

    /**
     * A random map from the top of the list as it is sorted now, the higher the likelier: selected,
     * scrolled to and its preview playing. Fun when the chat cannot decide.
     */
    private void surprise() {
        int n = Math.min(25, table.getRowCount());
        if (n == 0) return;
        double[] weights = new double[n];
        double sum = 0;
        for (int i = 0; i < n; i++) sum += weights[i] = 1.0 / (i + 4);
        double r = java.util.concurrent.ThreadLocalRandom.current().nextDouble(sum);
        int pick = 0;
        while (pick < n - 1 && (r -= weights[pick]) > 0) pick++;
        // not the same map twice in a row
        if (table.getSelectedRow() == pick && n > 1) pick = (pick + 1) % n;
        table.setRowSelectionInterval(pick, pick);
        table.scrollRectToVisible(table.getCellRect(pick, 0, true));
        table.requestFocusInWindow();
        Pick p = model.rows.get(table.convertRowIndexToModel(pick));
        ctx.previews().play(p.map());
        ctx.frame().toast(Toast.Kind.INFO, "How about this one?", p.map().fullName() + " · " + Format.stars(p.map().stars())
                + " ★" + (p.gain() >= 0.05 ? " · +" + String.format(Locale.ROOT, "%.1f", p.gain()) + " pp" : "")
                + ". Double-click to copy, Q to queue.");
    }

    // ---------------------------------------------------------------- table

    private void setupTable() {
        table.setRowSorter(sorter);
        sorter.setSortsOnUpdates(false);
        sorter.setSortable(COVER, false);
        sorter.setSortable(WHY, false);
        sorter.setComparator(MAP, Comparator.comparing((Pick p) -> p.map().fullName().toLowerCase(Locale.ROOT)));
        sorter.setComparator(DIFF, Comparator.comparingInt((Pick p) -> p.map().difficulty()));
        sorter.setComparator(STARS, Comparator.comparingDouble((Pick p) -> p.map().stars()));
        sorter.setComparator(TECH, Comparator.comparingDouble((Pick p) -> nanLow(p.map().techRating())));
        sorter.setComparator(YOU, Comparator.comparingDouble((Pick p) -> p.played() ? nanLow(p.myScore().accuracy()) : -1));
        sorter.setComparator(EXPECTED, Comparator.comparingDouble(Pick::expectedAcc));
        sorter.setComparator(GAIN, Comparator.comparingDouble((Pick p) -> Math.max(p.gain(), p.rivalGain())));
        sorter.setComparator(RIVALS, Comparator.comparingInt((Pick p) -> p.rivals().size()));
        sorter.setComparator(KEY, Comparator.comparing((Pick p) -> p.map().key()));

        table.setRowHeight(px(56));
        table.setShowGrid(false);
        table.setIntercellSpacing(new java.awt.Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.putClientProperty("JTable.showHorizontalLines", false);
        table.getTableHeader().setReorderingAllowed(false);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) updateButtons();
        });

        int[] widths = {64, 310, 110, 70, 56, 76, 80, 96, 64, 270, 70};
        int[] minimum = {64, 140, 92, 64, 48, 70, 74, 90, 58, 120, 62};
        for (int i = 0; i < widths.length; i++) {
            TableColumn col = table.getColumnModel().getColumn(i);
            col.setPreferredWidth(px(widths[i]));
            col.setMinWidth(px(minimum[i]));
            if (i == COVER) col.setMaxWidth(px(widths[i]));
        }

        // headers left aligned like the cells (asks the LaF's renderer each time, so theme switches keep working)
        TableCellRenderer leading = (t, v, sel, focus, row, col) -> {
            Component c = t.getTableHeader().getDefaultRenderer().getTableCellRendererComponent(t, v, sel, focus, row, col);
            if (c instanceof JLabel l) {
                l.setHorizontalAlignment(SwingConstants.LEADING);
                l.setToolTipText(COLUMN_TIPS[t.convertColumnIndexToModel(col)]);
            }
            return c;
        };
        for (int i = 0; i < COLUMNS.length; i++) table.getColumnModel().getColumn(i).setHeaderRenderer(leading);
        table.getColumnModel().getColumn(COVER).setCellRenderer(new MapCells.CoverRenderer(ctx));
        table.getColumnModel().getColumn(MAP).setCellRenderer(new MapCells.MapRenderer(ctx));
        table.getColumnModel().getColumn(DIFF).setCellRenderer(new MapCells.DifficultyRenderer());
        table.getColumnModel().getColumn(STARS).setCellRenderer(new MapCells.StarsRenderer());
        table.getColumnModel().getColumn(TECH).setCellRenderer(new TextCell(p -> Double.isNaN(p.map().techRating()) ? "–"
                : String.format(Locale.ROOT, "%.1f", p.map().techRating()), false));
        table.getColumnModel().getColumn(YOU).setCellRenderer(new TextCell(p -> p.played() ? Format.accuracy(p.myScore().accuracy()) : "–", false));
        table.getColumnModel().getColumn(EXPECTED).setCellRenderer(new TextCell(p -> Format.accuracy(p.expectedAcc()), true));
        table.getColumnModel().getColumn(GAIN).setCellRenderer(new GainCell());
        table.getColumnModel().getColumn(RIVALS).setCellRenderer(new RivalsCell());
        table.getColumnModel().getColumn(WHY).setCellRenderer(new TextCell(p -> category.reason(p, ctx.state().result()), true));
        table.getColumnModel().getColumn(KEY).setCellRenderer(new TextCell(p -> p.map().key().isEmpty() ? "–" : p.map().key(), true));

        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                maybeMenu(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeMenu(e);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (javax.swing.SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2 && table.rowAtPoint(e.getPoint()) >= 0
                        && table.columnAtPoint(e.getPoint()) != COVER) {
                    MapActions.copyRequests(ctx, selection());
                }
            }
        });
        int menuKey = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        table.registerKeyboardAction(e -> MapActions.copyRequests(ctx, selection()),
                KeyStroke.getKeyStroke(KeyEvent.VK_C, menuKey), JComponent.WHEN_FOCUSED);
        table.registerKeyboardAction(e -> {
            List<Pick> sel = selection();
            if (sel.size() == 1) ctx.frame().showDetails(sel.getFirst());
        }, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), JComponent.WHEN_FOCUSED);
        table.registerKeyboardAction(e -> toggleHidden(), KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), JComponent.WHEN_FOCUSED);
        table.registerKeyboardAction(e -> MapActions.queue(ctx, selection()), KeyStroke.getKeyStroke(KeyEvent.VK_Q, 0),
                JComponent.WHEN_FOCUSED);
        MapCells.installPreviews(ctx, table, COVER, row -> model.rows.get(table.convertRowIndexToModel(row)).map());
        table.registerKeyboardAction(e -> toggleHidden(), KeyStroke.getKeyStroke(KeyEvent.VK_H, InputEvent.ALT_DOWN_MASK),
                JComponent.WHEN_FOCUSED);
    }

    private static double nanLow(double v) {
        return Double.isNaN(v) ? -1 : v;
    }

    private void maybeMenu(MouseEvent e) {
        if (!e.isPopupTrigger()) return;
        int row = table.rowAtPoint(e.getPoint());
        if (row < 0) return;
        if (!table.isRowSelected(row)) table.setRowSelectionInterval(row, row);
        List<Pick> sel = selection();
        if (sel.isEmpty()) return;
        RankedMap first = sel.getFirst().map();

        JPopupMenu menu = new JPopupMenu();
        menu.add(item(sel.size() == 1 ? (first.key().isEmpty() ? "Copy !bsr" : "Copy !bsr " + first.key())
                : "Copy " + sel.size() + " requests", Icons.Kind.COPY, () -> MapActions.copyRequests(ctx, sel)));
        menu.add(item(sel.size() == 1 ? "Add to the queue" : "Add " + sel.size() + " maps to the queue", Icons.Kind.QUEUE,
                () -> MapActions.queue(ctx, sel)));
        if (sel.size() == 1) {
            boolean playing = ctx.previews().isActive(first);
            menu.add(item(playing ? "Stop the preview" : "Play the preview", playing ? Icons.Kind.STOP : Icons.Kind.PLAY,
                    () -> ctx.previews().toggle(first)));
            menu.add(item("Details and rivals' scores", Icons.Kind.INFO, () -> ctx.frame().showDetails(sel.getFirst())));
            menu.addSeparator();
            menu.add(item("Open on BeatSaver", Icons.Kind.LINK, () -> MapActions.openBeatSaver(ctx, first)));
            menu.add(item("Open the " + first.platform().displayName() + " leaderboard", Icons.Kind.LINK,
                    () -> MapActions.openLeaderboard(ctx, first)));
        }
        menu.addSeparator();
        boolean allHidden = sel.stream().allMatch(p -> ctx.state().isHidden(p.map().mapKey()));
        menu.add(item(allHidden ? "Show again" : sel.size() == 1 ? "Hide (played it already)" : "Hide " + sel.size() + " maps",
                allHidden ? Icons.Kind.SHOW : Icons.Kind.HIDE, this::toggleHidden));
        menu.show(table, e.getX(), e.getY());
    }

    private static JMenuItem item(String text, Icons.Kind icon, Runnable action) {
        JMenuItem item = new JMenuItem(text, Icons.of(icon, 16));
        item.addActionListener(e -> action.run());
        return item;
    }

    /** Everything about the map at a glance, for the row's tooltip. */
    private String tooltip(Pick p) {
        RankedMap m = p.map();
        StringBuilder sb = new StringBuilder("<html><b>").append(esc(m.fullName())).append("</b><br>")
                .append(esc(m.artist())).append(m.mapper().isEmpty() ? "" : " · mapped by " + esc(m.mapper())).append("<br><br>");
        sb.append(m.difficultyLabel()).append(" · ").append(Format.stars(m.stars())).append(" ★");
        if (!Double.isNaN(m.bpm()) && m.bpm() > 0) sb.append(" · ").append(Format.bpm(m.bpm()));
        if (m.durationSeconds() > 0) sb.append(" · ").append(Format.length(m.durationSeconds()));
        if (!Double.isNaN(m.njs())) sb.append("<br>NJS ").append(Format.number(Math.round(m.njs() * 10) / 10.0));
        if (!Double.isNaN(m.nps())) sb.append(" · ").append(String.format(Locale.ROOT, "%.1f", m.nps())).append(" notes/s");
        if (m.hasRatings()) {
            sb.append("<br>Pass ").append(String.format(Locale.ROOT, "%.1f", m.passRating()))
              .append(" · Acc ").append(String.format(Locale.ROOT, "%.1f", m.accRating()))
              .append(" · Tech ").append(String.format(Locale.ROOT, "%.1f", m.techRating()));
        }
        if (!m.styleLabel().isEmpty()) sb.append("<br>Style: ").append(m.styleLabel());
        int votes = m.upVotes() + m.downVotes();
        if (votes > 0) sb.append("<br>").append(Math.round(100.0 * m.upVotes() / votes)).append("% liked (").append(votes).append(" votes)");
        sb.append("<br><br>");
        if (p.played()) {
            sb.append("Your score: ").append(Format.accuracy(p.myScore().accuracy())).append(" · ")
              .append(Format.count(Math.round(p.myScore().pp()))).append(" pp");
            if (!p.myScore().modifiers().isEmpty()) sb.append(" · ").append(esc(p.myScore().modifiers()));
            sb.append("<br>");
        } else {
            sb.append("Not played yet<br>");
        }
        sb.append("Expected: ").append(Format.accuracy(p.expectedAcc()));
        if (p.gain() >= 0.05) sb.append(" · +").append(Format.number(Math.round(p.gain() * 10) / 10.0)).append(" pp");
        if (!p.rivals().isEmpty()) {
            sb.append("<br><br>Rivals ahead here:");
            p.rivals().stream().limit(4).forEach(r -> sb.append("<br>• ").append(esc(r.rival().name()))
                    .append(" (#").append(Format.count(r.rival().rank())).append(") ")
                    .append(Format.accuracy(r.score().accuracy())).append(" · ").append(Format.count(Math.round(r.score().pp()))).append(" pp"));
            if (p.rivals().size() > 4) sb.append("<br>and ").append(p.rivals().size() - 4).append(" more");
        }
        sb.append("<br><br><i>Double-click to copy ").append(m.key().isEmpty() ? "the request" : m.bsrCommand())
          .append(" · Space or click the cover to hear it · Q to queue</i></html>");
        return sb.toString();
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // ---------------------------------------------------------------- model and renderers

    private static final class PickModel extends AbstractTableModel {
        private List<Pick> rows = List.of();

        void setRows(List<Pick> list) {
            rows = List.copyOf(list);
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int c) {
            return COLUMNS[c];
        }

        @Override
        public Class<?> getColumnClass(int c) {
            return Pick.class;
        }

        @Override
        public Object getValueAt(int r, int c) {
            return rows.get(r);
        }
    }

    /** One line of text from the pick, normal or dimmed. */
    private static final class TextCell extends MapCells.PaintedCell {
        private final java.util.function.Function<Pick, String> text;
        private final boolean dim;

        TextCell(java.util.function.Function<Pick, String> text, boolean dim) {
            this.text = text;
            this.dim = dim;
        }

        @Override
        void paintCell(Graphics2D g) {
            Pick p = (Pick) value;
            text(g, text.apply(p), px(6), Theme.font(dim ? Font.PLAIN : Font.BOLD, -1), dim ? dimFg() : fg());
        }
    }

    /**
     * The pp gain in green; when matching the best rival is worth more than the expected score, that
     * gain shows below it.
     */
    private static final class GainCell extends MapCells.PaintedCell {
        @Override
        void paintCell(Graphics2D g) {
            Pick p = (Pick) value;
            boolean gain = p.gain() >= 0.05;
            boolean rival = p.rivalGain() >= 0.05 && p.rivalGain() > p.gain() + 0.05;
            if (!gain && !rival) {
                text(g, "–", px(6), Theme.font(Font.BOLD, -1), dimFg());
                return;
            }
            Color green = selected ? fg() : Theme.isDark() ? Theme.SUCCESS : Theme.mix(Theme.SUCCESS, Color.BLACK, 0.3);
            String main = gain ? "+" + pp(p.gain()) : "–";
            if (!rival) {
                text(g, main, px(6), Theme.font(Font.BOLD, -1), gain ? green : dimFg());
                return;
            }
            g.setFont(Theme.font(Font.BOLD, -1));
            java.awt.FontMetrics fm = g.getFontMetrics();
            g.setFont(Theme.font(Font.PLAIN, -3));
            java.awt.FontMetrics fm2 = g.getFontMetrics();
            int top = (getHeight() - fm.getHeight() - fm2.getHeight()) / 2;
            g.setFont(Theme.font(Font.BOLD, -1));
            g.setColor(gain ? green : dimFg());
            g.drawString(main, px(6), top + fm.getAscent());
            g.setFont(Theme.font(Font.PLAIN, -3));
            g.setColor(dimFg());
            g.drawString(Theme.ellipsize("rival +" + pp(p.rivalGain()), fm2, getWidth() - px(10)), px(6), top + fm.getHeight() + fm2.getAscent());
        }

        private static String pp(double v) {
            return String.format(Locale.ROOT, "%.1f", v);
        }
    }

    /** How many rivals beat the player here, as a pill in the accent color. */
    private static final class RivalsCell extends MapCells.PaintedCell {
        @Override
        void paintCell(Graphics2D g) {
            Pick p = (Pick) value;
            if (p.rivals().isEmpty()) {
                text(g, "–", px(6), Theme.font(Font.BOLD, -1), dimFg());
                return;
            }
            String label = String.valueOf(p.rivals().size());
            Font f = Theme.font(Font.BOLD, -2);
            int h = px(22);
            int w = Math.max(h + px(6), Widgets.Pill.width(label, getFontMetrics(f)));
            Widgets.Pill.paint(g, label, Theme.accent(), px(4), (getHeight() - h) / 2, w, h, f);
        }
    }
}
