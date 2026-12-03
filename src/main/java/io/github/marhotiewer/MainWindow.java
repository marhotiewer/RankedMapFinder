package io.github.marhotiewer;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatSystemProperties;
import com.formdev.flatlaf.themes.FlatMacDarkLaf;
import io.github.marhotiewer.Category.Filter;
import io.github.marhotiewer.MapFinder.Pick;
import io.github.marhotiewer.MapFinder.Result;
import io.github.marhotiewer.MapFinder.RivalScore;
import io.github.marhotiewer.PlayerApi.Player;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.DimensionUIResource;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.prefs.Preferences;

import static io.github.marhotiewer.Ui.*;

/**
 * The graphical front end: enter a player, press Find maps, and browse the suggestions per
 * category. Double-click a map to copy its "!bsr" request for the stream chat; right-click for
 * more (BeatSaver, leaderboard, the rivals' scores, hide).
 *
 * <p>All loading runs on one background thread; every UI change goes through {@link #ui(Runnable)}.
 * Filters (stars, unplayed, search) only re-sort what was loaded, so they apply instantly.
 *
 * <p>Layout follows the spacing grid in {@link Ui}. Controls on one row share one height.
 */
@SuppressWarnings("serial") // Swing components are never serialized here
public final class MainWindow extends JFrame {

    private static final String APP_NAME = "Ranked Map Finder";
    private static final String FIND_TEXT = "Find maps";
    private static final String REFRESH_TEXT = "Refresh";
    private static final String CANCEL_TEXT = "Cancel";

    private static final String PREF_PLAYER = "player";
    private static final String PREF_PLAYER_ID = "playerId";
    private static final String PREF_PLAYER_NAME = "playerName";
    private static final String PREF_PLATFORM = "platform";
    private static final String PREF_GLOBAL_RIVALS = "globalRivals";
    private static final String PREF_COUNTRY_RIVALS = "countryRivals";
    private static final String PREF_UNPLAYED = "unplayedOnly";
    private static final String PREF_HIDDEN = "hidden.";
    private static final int MAX_HIDDEN = 2000; // keeps the preference well below its size limit

    private static final DateTimeFormatter DAY =
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(ZoneId.systemDefault());

    private final Preferences prefs = Preferences.userNodeForPackage(MainWindow.class);
    private final MapFinder finder = new MapFinder();

    // player row
    private final JTextField playerField = new JTextField();
    private final JButton searchButton = new JButton("Search…");
    private final JComboBox<Platform> platformBox = new JComboBox<>(Platform.values());
    private final JButton findButton = new JButton(FIND_TEXT);
    private final JLabel profileLabel = new JLabel(" ");

    // category tabs and filters
    private final Map<Category, JToggleButton> tabs = new EnumMap<>(Category.class);
    private final JLabel descriptionLabel = new JLabel(" ");
    private final JLabel countLabel = new JLabel();
    private final JSpinner minStars = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 20.0, 0.1));
    private final JSpinner maxStars = new JSpinner(new SpinnerNumberModel(20.0, 0.0, 20.0, 0.1));
    private final JSpinner globalRivals = new JSpinner(new SpinnerNumberModel(5, 0, 50, 1));
    private final JSpinner countryRivals = new JSpinner(new SpinnerNumberModel(5, 0, 50, 1));
    private final JCheckBox unplayedOnly = new JCheckBox("Unplayed only");
    private final JCheckBox showHidden = new JCheckBox("Show hidden");
    private final JTextField searchField = new JTextField();

    // table
    private final PickTableModel tableModel = new PickTableModel();
    private final JTable table = new JTable(tableModel) {
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getRowCount() == 0) paintCentered(this, g, emptyText());
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            int row = rowAtPoint(e.getPoint());
            return row < 0 ? null : tooltip(tableModel.pick(convertRowIndexToModel(row)));
        }
    };
    private final JScrollPane tableScroll = new JScrollPane(table);

    // footer
    private final JLabel stepLabel = new JLabel();
    private final JLabel counterLabel = new JLabel();
    private final JProgressBar progressBar = new JProgressBar();

    private String pickedName; // the player last picked in the search, shown in the player field
    private String pickedId;   // ... and their id, used while the field still shows that name
    private Category category = Category.TOP_PICKS;
    private Result result;            // the last loaded result, null before the first load (EDT only)
    private Set<String> hidden = new HashSet<>(); // map keys hidden for the loaded player (EDT only)
    private boolean updatingFilters;  // true while filters are set by code, not by the user
    private Thread worker;            // non-null while loading (EDT only)
    private Timer messageTimer;       // restores the status line after a short message

    /** Sets up the dark theme and shows the window. Safe to call from any thread. */
    public static void open() {
        System.setProperty("apple.awt.application.appearance", "NSAppearanceNameDarkAqua"); // dark macOS title bar
        if (!nativeAccessEnabled()) {
            // Without native access, FlatLaf loading its native library makes Java print a warning.
            // Skip it instead: everything still works, only the dark Windows title bar is lost.
            System.setProperty(FlatSystemProperties.USE_NATIVE_LIBRARY, "false");
        }
        SwingUtilities.invokeLater(() -> {
            setupLookAndFeel();
            new MainWindow().setVisible(true);
        });
    }

    /**
     * Whether this code may call native code without a warning: true when started with
     * --enable-native-access=ALL-UNNAMED or from the jar (its manifest enables it).
     * Uses reflection because Module.isNativeAccessEnabled() only exists on Java 22+;
     * older versions have no such restriction.
     */
    private static boolean nativeAccessEnabled() {
        try {
            return (boolean) Module.class.getMethod("isNativeAccessEnabled").invoke(MainWindow.class.getModule());
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    private static void setupLookAndFeel() {
        if (!FlatMacDarkLaf.setup()) {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (ReflectiveOperationException | UnsupportedLookAndFeelException ignored) {
                // keep the default look and feel
            }
            return;
        }
        // a slim, fully rounded progress bar
        UIManager.put("ProgressBar.horizontalSize", new DimensionUIResource(px(146), px(6)));
        UIManager.put("ProgressBar.arc", px(6));
        UIManager.put("ScrollBar.width", px(10));
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.thumbInsets", new Insets(2, 2, 2, 2));
        UIManager.put("TitlePane.unifiedBackground", true);
        UIManager.put("Table.showHorizontalLines", false);
        UIManager.put("Table.showVerticalLines", false);
        UIManager.put("Table.intercellSpacing", new Dimension(0, 0));
    }

    private MainWindow() {
        super(APP_NAME);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                close();
            }
        });

        playerField.setText(prefs.get(PREF_PLAYER, ""));
        playerField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Player name, id or ScoreSaber / BeatLeader profile link");
        playerField.setToolTipText("Type a player name and press Find maps to pick them from a list, or paste an id or profile link");
        pickedName = prefs.get(PREF_PLAYER_NAME, "");
        pickedId = prefs.get(PREF_PLAYER_ID, "");
        searchButton.setToolTipText("Find a player by name");
        searchButton.addActionListener(e -> {
            if (searchPlayer(PlayerApi.isIdOrLink(playerField.getText()) ? "" : playerField.getText()) != null) findOrCancel();
        });
        Platform platform = Platform.parse(prefs.get(PREF_PLATFORM, "ss"));
        platformBox.setSelectedItem(platform != null ? platform : Platform.SCORESABER);
        platformBox.addActionListener(e -> updateFindButton());
        playerField.getDocument().addDocumentListener(onChange(this::updateFindButton));
        findButton.addActionListener(e -> findOrCancel());
        fixWidth(findButton, FIND_TEXT, REFRESH_TEXT, CANCEL_TEXT); // no jumping when the text changes

        globalRivals.setValue(prefs.getInt(PREF_GLOBAL_RIVALS, 5));
        countryRivals.setValue(prefs.getInt(PREF_COUNTRY_RIVALS, 5));
        unplayedOnly.setSelected(prefs.getBoolean(PREF_UNPLAYED, false));
        for (JSpinner s : List.of(minStars, maxStars)) {
            s.setEditor(new JSpinner.NumberEditor(s, "0.0"));
            s.addChangeListener(e -> filtersChanged());
        }
        unplayedOnly.addActionListener(e -> {
            prefs.putBoolean(PREF_UNPLAYED, unplayedOnly.isSelected());
            filtersChanged();
        });
        showHidden.addActionListener(e -> filtersChanged());
        searchField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Search song, artist or mapper");
        searchField.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        searchField.getDocument().addDocumentListener(onChange(this::filtersChanged));

        minStars.setToolTipText("Lowest stars to suggest. Starts at your comfort floor: a quarter of your top 50 plays are below it.");
        maxStars.setToolTipText("Highest stars to suggest. Starts one star above your hardest top play.");
        globalRivals.setToolTipText("How many players ranked directly above you (globally) to compare with. Applies on the next refresh.");
        countryRivals.setToolTipText("How many players ranked directly above you in your country to compare with. Applies on the next refresh.");

        dim(profileLabel);
        dim(descriptionLabel);
        dim(countLabel);
        dim(counterLabel);
        showIdle("Enter a player and press " + FIND_TEXT + ".");

        setupTable();
        setContentPane(buildContent());
        getRootPane().setDefaultButton(findButton); // accent color, and Enter in the player field starts
        setMinimumSize(px(new Dimension(900, 560)));
        setSize(px(new Dimension(1280, 800)));
        setLocationRelativeTo(null);
        selectCategory(Category.TOP_PICKS);
        updateFindButton();
    }

    // ---------------------------------------------------------------- layout

    private JPanel buildContent() {
        // player row: [ player field ............ ][ Search… ][ ScoreSaber v ][ Find maps ]  (one shared height)
        JPanel buttons = new JPanel(new BorderLayout(px(GAP), 0));
        JPanel choose = new JPanel(new BorderLayout(px(GAP), 0));
        choose.add(searchButton, BorderLayout.WEST);
        choose.add(platformBox, BorderLayout.EAST);
        buttons.add(choose, BorderLayout.WEST);
        buttons.add(findButton, BorderLayout.CENTER);
        JPanel playerRow = new JPanel(new BorderLayout(px(GAP), 0));
        playerRow.add(playerField, BorderLayout.CENTER);
        playerRow.add(buttons, BorderLayout.EAST);
        JPanel profileRow = new JPanel(new BorderLayout());
        profileRow.setBorder(alignWithControls());
        profileRow.add(profileLabel, BorderLayout.CENTER);
        JPanel playerBody = new JPanel(new BorderLayout(0, px(GAP)));
        playerBody.add(playerRow, BorderLayout.NORTH);
        playerBody.add(profileRow, BorderLayout.CENTER);

        // tabs: [ Top picks  Rival maps  Tech  ... ]                       [ 75 maps ]
        JPanel tabRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        ButtonGroup group = new ButtonGroup();
        for (Category c : Category.values()) {
            JToggleButton tab = new JToggleButton(c.getDisplayName());
            tab.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TAB);
            tab.setToolTipText(c.getDescription());
            tab.setFocusable(false);
            tab.addActionListener(e -> selectCategory(c));
            group.add(tab);
            tabRow.add(tab);
            tabs.put(c, tab);
        }
        JPanel tabHeader = new JPanel(new BorderLayout());
        tabHeader.add(tabRow, BorderLayout.WEST);
        JPanel countBox = new JPanel(new GridBagLayout()); // centers the count vertically
        countBox.setBorder(alignWithControls());
        countBox.add(countLabel);
        tabHeader.add(countBox, BorderLayout.EAST);

        // filters: Stars [10.7] to [14.4]   Rivals above you [5] global [5] in country   [x] ...   [search]
        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, px(GAP), 0));
        filters.setBorder(BorderFactory.createEmptyBorder(0, -px(GAP), 0, 0)); // FlowLayout's leading gap
        filters.add(new JLabel("Stars"));
        filters.add(minStars);
        filters.add(new JLabel("to"));
        filters.add(maxStars);
        filters.add(Box.createHorizontalStrut(px(SECTION)));
        filters.add(new JLabel("Rivals above you"));
        filters.add(globalRivals);
        filters.add(new JLabel("global"));
        filters.add(countryRivals);
        filters.add(new JLabel("in country"));
        filters.add(Box.createHorizontalStrut(px(SECTION)));
        filters.add(unplayedOnly);
        filters.add(showHidden);
        searchField.setColumns(20);
        JPanel filterRow = new JPanel(new BorderLayout(px(GAP), 0));
        filterRow.add(filters, BorderLayout.CENTER);
        filterRow.add(searchField, BorderLayout.EAST);

        JPanel descriptionRow = new JPanel(new BorderLayout());
        descriptionRow.setBorder(alignWithControls());
        descriptionRow.add(descriptionLabel, BorderLayout.CENTER);

        JPanel mapsHeader = new JPanel(new BorderLayout(0, px(GAP)));
        mapsHeader.add(tabHeader, BorderLayout.NORTH);
        mapsHeader.add(descriptionRow, BorderLayout.CENTER);
        mapsHeader.add(filterRow, BorderLayout.SOUTH);

        tableScroll.putClientProperty("JScrollPane.smoothScrolling", true);
        JPanel maps = new JPanel(new BorderLayout(0, px(GAP + 4)));
        maps.add(mapsHeader, BorderLayout.NORTH);
        maps.add(tableScroll, BorderLayout.CENTER);

        // footer: [ Step 1 of 3 · Loading ...         3 / 12 ]
        //         [ ================------------------------- ]
        JPanel statusRow = new JPanel(new BorderLayout(px(SECTION), 0));
        statusRow.add(stepLabel, BorderLayout.CENTER);
        statusRow.add(counterLabel, BorderLayout.EAST);
        JPanel footer = new JPanel(new BorderLayout(0, px(GAP)));
        footer.setBorder(alignWithControls());
        footer.add(statusRow, BorderLayout.NORTH);
        footer.add(progressBar, BorderLayout.CENTER);

        JPanel top = section(header("Player"), playerBody);

        JPanel root = new JPanel(new BorderLayout(0, px(SECTION + 4)));
        root.setBorder(scaledBorder(MARGIN, MARGIN, MARGIN, MARGIN));
        root.add(top, BorderLayout.NORTH);
        root.add(maps, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);
        return root;
    }

    private static JPanel header(String title) {
        JLabel label = new JLabel(title);
        label.putClientProperty("FlatLaf.styleClass", "h4");
        JPanel header = new JPanel(new BorderLayout());
        header.setBorder(alignWithControls());
        header.add(label, BorderLayout.WEST);
        return header;
    }

    private static JPanel section(JComponent header, JComponent body) {
        JPanel section = new JPanel(new BorderLayout(0, px(GAP)));
        section.add(header, BorderLayout.NORTH);
        section.add(body, BorderLayout.CENTER);
        return section;
    }

    private void setupTable() {
        table.setRowHeight(px(46));
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        table.addMouseListener(new TableMouseHandler());
        ToolTipManager.sharedInstance().registerComponent(table);

        // Ctrl+C (Cmd+C) copies the !bsr request of the selected map
        KeyStroke copy = KeyStroke.getKeyStroke(KeyEvent.VK_C, Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx());
        table.getInputMap(JComponent.WHEN_FOCUSED).put(copy, "copyBsr");
        table.getActionMap().put("copyBsr", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                Pick pick = selectedPick();
                if (pick != null) copyBsr(pick);
            }
        });

        TableRowSorter<PickTableModel> sorter = new TableRowSorter<>(tableModel);
        for (Column c : Column.values()) {
            if (c.comparator != null) sorter.setComparator(c.ordinal(), c.comparator);
            sorter.setSortable(c.ordinal(), c.comparator != null);
        }
        table.setRowSorter(sorter);

        for (Column c : Column.values()) {
            TableColumn column = table.getColumnModel().getColumn(c.ordinal());
            column.setPreferredWidth(px(c.width));
            if (c != Column.SONG && c != Column.WHY) {
                column.setMinWidth(px(c.width));
                column.setMaxWidth(px(c.width + 40));
            }
            column.setCellRenderer(switch (c) {
                case SONG -> new SongRenderer();
                case DIFFICULTY -> new DifficultyRenderer();
                case WHY -> new TextRenderer(SwingConstants.LEFT);
                default -> new TextRenderer(SwingConstants.RIGHT);
            });
        }
    }

    // ---------------------------------------------------------------- actions

    private void findOrCancel() {
        if (worker != null) {
            worker.interrupt();
            findButton.setEnabled(false); // re-enabled when the worker has stopped
            stepLabel.setText("Cancelling…");
            return;
        }

        String id = playerIdFor(playerField.getText());
        if (id == null) { // a name: let the user pick the player from the search results
            if (searchPlayer(playerField.getText()) == null) return;
            id = pickedId;
        }
        Platform platform = (Platform) platformBox.getSelectedItem();
        prefs.put(PREF_PLAYER, playerField.getText().trim());
        prefs.put(PREF_PLATFORM, platform.getShortName().toLowerCase(Locale.ROOT));
        prefs.putInt(PREF_GLOBAL_RIVALS, (Integer) globalRivals.getValue());
        prefs.putInt(PREF_COUNTRY_RIVALS, (Integer) countryRivals.getValue());

        MapFinder.Settings settings = new MapFinder.Settings(platform, id,
                (Integer) globalRivals.getValue(), (Integer) countryRivals.getValue());
        setRunning(true);
        worker = new Thread(() -> load(settings), "map-finder");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * The player id the text means: from a link or id directly, or the id of the player last
     * picked in the search while the field still shows their name. Null when a search is needed.
     */
    private String playerIdFor(String text) {
        if (PlayerApi.isIdOrLink(text)) return PlayerApi.parsePlayerId(text);
        String name = text == null ? "" : text.trim();
        if (!name.isEmpty() && !pickedId.isEmpty() && name.equalsIgnoreCase(pickedName)) return pickedId;
        return null;
    }

    /**
     * Opens the player search (searching right away if a name is given). The chosen player's
     * name goes in the player field and is remembered with their id. Returns null if cancelled.
     */
    private Player searchPlayer(String initial) {
        Platform platform = (Platform) platformBox.getSelectedItem();
        Player p = PlayerSearchDialog.pick(this, finder, platform, initial);
        if (p == null) return null;
        pickedName = p.name();
        pickedId = p.id();
        prefs.put(PREF_PLAYER_NAME, pickedName);
        prefs.put(PREF_PLAYER_ID, pickedId);
        playerField.setText(p.name());
        return p;
    }

    /** Closes the window; a load in progress is cancelled first. */
    private void close() {
        Thread running = worker;
        if (running != null) {
            running.interrupt();
            try {
                running.join(2000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        finder.close();
        dispose();
    }

    private void setRunning(boolean running) {
        playerField.setEnabled(!running);
        searchButton.setEnabled(!running);
        platformBox.setEnabled(!running);
        globalRivals.setEnabled(!running);
        countryRivals.setEnabled(!running);
        findButton.setEnabled(true);
        if (running) {
            findButton.setText(CANCEL_TEXT);
        } else {
            updateFindButton();
        }
        getRootPane().setDefaultButton(running ? null : findButton); // Cancel is not the accented action
        table.repaint(); // the empty table says "Loading…" while loading
    }

    /** "Refresh" when the loaded player is still the one entered, else "Find maps". */
    private void updateFindButton() {
        if (worker != null) return;
        boolean same = result != null
                && result.settings().platform() == platformBox.getSelectedItem()
                && result.settings().playerId().equalsIgnoreCase(String.valueOf(playerIdFor(playerField.getText())));
        findButton.setText(same ? REFRESH_TEXT : FIND_TEXT);
        findButton.setToolTipText(same ? "Reload the scores (the ranked map list is kept for a few hours)" : null);
    }

    private void selectCategory(Category c) {
        category = c;
        tabs.get(c).setSelected(true);
        descriptionLabel.setText(c.getDescription());
        refreshTable();
    }

    private void filtersChanged() {
        if (!updatingFilters) refreshTable();
    }

    // ---------------------------------------------------------------- background work (worker thread)

    private void load(MapFinder.Settings settings) {
        try {
            Result loaded = finder.find(settings, new MapFinder.ProgressListener() {
                @Override
                public void onStep(int number, String description) {
                    step(number, description);
                }

                @Override
                public void onProgress(int done, int total) {
                    progress(done, total, done + " / " + total);
                }

                @Override
                public void onRateLimited(String host, int secondsLeft) {
                    String text = host + " asked to slow down, continuing in " + secondsLeft + " s";
                    ui(() -> counterLabel.setText(text));
                }
            });
            ui(() -> show(loaded));
        } catch (InterruptedException e) {
            ui(() -> showIdle("Cancelled."));
        } catch (ApiClient.NotFoundException e) {
            ui(() -> {
                showIdle("Player not found.");
                showError(settings.platform().getDisplayName() + " has no player \"" + settings.playerId() + "\".\n"
                        + "Use Search… to find the player by name on " + settings.platform().getDisplayName() + ".");
            });
        } catch (IOException | RuntimeException e) {
            ui(() -> {
                showIdle("Something went wrong.");
                showError(Main.describe(e));
            });
        } finally {
            ui(() -> {
                worker = null;
                setRunning(false);
            });

        }
    }

    // ---------------------------------------------------------------- progress (any thread)

    /** Starts a new step: the bar resets and shows "working" until the first progress arrives. */
    private void step(int number, String description) {
        ui(() -> {
            stepLabel.setText("Step " + number + " of " + MapFinder.STEPS + "  ·  " + description);
            counterLabel.setText("");
            progressBar.setIndeterminate(true);
        });
    }

    private void progress(int done, int total, String counter) {
        ui(() -> {
            progressBar.setIndeterminate(false);
            progressBar.setMaximum(Math.max(1, total));
            progressBar.setValue(Math.min(done, Math.max(1, total)));
            counterLabel.setText(counter);
        });
    }

    private void showIdle(String message) {
        stepLabel.setText(message);
        counterLabel.setText("");
        progressBar.setIndeterminate(false);
        progressBar.setValue(0);
    }

    private static void ui(Runnable action) {
        SwingUtilities.invokeLater(action);
    }

    // ---------------------------------------------------------------- showing results (EDT)

    private void show(Result loaded) {
        Result previous = result;
        result = loaded;
        hidden = loadHidden(loaded);

        // a new player gets the star range of their own skill; a refresh keeps what was chosen
        boolean samePlayer = previous != null
                && previous.player().id().equals(loaded.player().id())
                && previous.settings().platform() == loaded.settings().platform();
        if (!samePlayer) {
            updatingFilters = true;
            minStars.setValue(Filter.defaultMinStars(loaded.skill()));
            maxStars.setValue(Filter.defaultMaxStars(loaded.skill()));
            updatingFilters = false;
        }

        Player p = loaded.player();
        SkillProfile skill = loaded.skill();
        profileLabel.setText(String.format(Locale.ROOT,
                "%s  ·  #%,d global  ·  #%,d %s  ·  %,.0f pp on %s  ·  top plays %.1f–%.1f★ (usually %.1f★)  ·  %d rivals loaded",
                p.name(), p.rank(), p.countryRank(), p.country(), p.pp(), p.platform().getDisplayName(),
                skill.comfortFloor(), skill.peakStars(), skill.typicalStars(), loaded.rivals().size()));
        progressBar.setValue(progressBar.getMaximum());
        stepLabel.setText("Loaded " + p.name() + "'s " + p.platform().getDisplayName()
                + " profile. Double-click a map to copy its !bsr request.");
        counterLabel.setText("");
        refreshTable();
        updateFindButton();
    }

    /** Re-selects the picks for the current category and filters, keeping the selected map selected. */
    private void refreshTable() {
        Pick selected = selectedPick();
        if (result == null) {
            tableModel.setPicks(List.of());
            countLabel.setText("");
            updateTabCounts(null);
            return;
        }
        Filter filter = currentFilter();
        List<Pick> picks = category.select(result, filter);
        tableModel.setPicks(picks);
        countLabel.setText(picks.size() == 1 ? "1 map" : picks.size() + " maps");
        updateTabCounts(filter);

        if (selected != null) {
            for (int i = 0; i < picks.size(); i++) {
                if (picks.get(i).map().leaderboardId().equals(selected.map().leaderboardId())) {
                    int view = table.convertRowIndexToView(i);
                    if (view >= 0) table.setRowSelectionInterval(view, view);
                    break;
                }
            }
        }
    }

    private void updateTabCounts(Filter filter) {
        for (Map.Entry<Category, JToggleButton> e : tabs.entrySet()) {
            String name = e.getKey().getDisplayName();
            if (filter == null) {
                e.getValue().setText(name);
            } else {
                e.getValue().setText(name + "  " + e.getKey().select(result, filter).size());
            }
        }
    }

    private Filter currentFilter() {
        double min = ((Number) minStars.getValue()).doubleValue();
        double max = ((Number) maxStars.getValue()).doubleValue();
        return new Filter(min, Math.max(min, max), unplayedOnly.isSelected(), showHidden.isSelected(),
                Set.copyOf(hidden), searchField.getText());
    }

    private String emptyText() {
        if (worker != null) return "Loading…";
        if (result == null) return "Enter a player and press " + FIND_TEXT;
        return "No maps match. Try a wider star range or another tab.";
    }

    // ---------------------------------------------------------------- map actions (EDT)

    private Pick selectedPick() {
        int row = table.getSelectedRow();
        return row < 0 ? null : tableModel.pick(table.convertRowIndexToModel(row));
    }

    private void copyBsr(Pick pick) {
        RankedMap map = pick.map();
        String text = map.key().isEmpty() ? map.hash() : map.bsrCommand();
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
        flash(map.key().isEmpty()
                ? "No BeatSaver key known for " + map.fullName() + ", copied its hash instead."
                : "Copied \"" + text + "\" (" + map.fullName() + ", " + map.difficultyLabel() + "). Paste it in the stream chat.");
    }

    private void copy(String text, String what) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
        flash("Copied " + what + ".");
    }

    private void toggleHidden(Pick pick) {
        String key = pick.map().mapKey();
        if (!hidden.remove(key)) hidden.add(key);
        saveHidden();
        refreshTable();
    }

    private void openLink(String url) {
        new Thread(() -> { // Desktop.browse can block for a while on some systems
            try {
                LinkOpener.open(url);
            } catch (IOException e) {
                ui(() -> showError("Could not open " + url + "\n" + e.getMessage()));
            }
        }, "open-link").start();
    }

    /** Shows a short message in the status line for a few seconds. */
    private void flash(String message) {
        if (worker != null) return; // the status line shows the progress
        String previous = result == null ? stepLabel.getText()
                : "Double-click a map to copy its !bsr request, right-click for more.";
        stepLabel.setText(message);
        if (messageTimer != null) messageTimer.stop();
        messageTimer = new Timer(4000, e -> {
            if (worker == null) stepLabel.setText(previous);
        });
        messageTimer.setRepeats(false);
        messageTimer.start();
    }

    private void showError(String message) {
        JOptionPane.showMessageDialog(this, message, APP_NAME, JOptionPane.ERROR_MESSAGE);
    }

    /** A small table of the rivals that beat the player on this map. */
    private void showRivals(Pick pick) {
        String[] columns = {"Player", "Rank", "Accuracy", "pp", "Set on"};
        Object[][] rows = new Object[pick.rivals().size()][];
        for (int i = 0; i < rows.length; i++) {
            RivalScore r = pick.rivals().get(i);
            rows[i] = new Object[]{
                    r.rival().name(),
                    String.format(Locale.ROOT, "#%,d  (#%,d %s)", r.rival().rank(), r.rival().countryRank(), r.rival().country()),
                    Category.percent(r.score().accuracy()) + (r.score().modifiers().isEmpty() ? "" : "  " + r.score().modifiers()),
                    String.format(Locale.ROOT, "%.1f", r.score().pp()),
                    r.score().timeSet() == null ? "" : DAY.format(r.score().timeSet()),
            };
        }
        JTable rivalsTable = new JTable(rows, columns) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        rivalsTable.setRowHeight(px(28));
        rivalsTable.setFocusable(false);
        JScrollPane scroll = new JScrollPane(rivalsTable);
        scroll.setPreferredSize(px(new Dimension(620, Math.min(320, 60 + rows.length * 28))));

        String mine = pick.played()
                ? "You: " + Category.percent(pick.myScore().accuracy()) + String.format(Locale.ROOT, ", %.1f pp", pick.myScore().pp())
                : "You have not played it yet.";
        JPanel panel = new JPanel(new BorderLayout(0, px(GAP)));
        panel.add(new JLabel(pick.map().fullName() + "  ·  " + pick.map().difficultyLabel() + "  ·  " + mine), BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        JOptionPane.showMessageDialog(this, panel, "Rivals on this map", JOptionPane.PLAIN_MESSAGE);
    }

    // ---------------------------------------------------------------- hidden maps (per player and platform)

    private String hiddenPref(Result r) {
        // preference keys are limited to 80 characters
        String key = PREF_HIDDEN + r.player().platform().getShortName() + "." + r.player().id();
        return key.length() > Preferences.MAX_KEY_LENGTH ? key.substring(0, Preferences.MAX_KEY_LENGTH) : key;
    }

    private Set<String> loadHidden(Result r) {
        String value = prefs.get(hiddenPref(r), "");
        Set<String> set = new LinkedHashSet<>();
        if (!value.isEmpty()) set.addAll(Arrays.asList(value.split(",")));
        return set;
    }

    private void saveHidden() {
        if (result == null) return;
        List<String> keys = new ArrayList<>(hidden);
        if (keys.size() > MAX_HIDDEN) keys = keys.subList(keys.size() - MAX_HIDDEN, keys.size());
        String value = String.join(",", keys);
        // a preference value is limited to 8 KB: keep the most recently hidden maps
        while (value.length() > Preferences.MAX_VALUE_LENGTH && !keys.isEmpty()) {
            keys = keys.subList(1, keys.size());
            value = String.join(",", keys);
        }
        prefs.put(hiddenPref(result), value);
    }

    // ---------------------------------------------------------------- small helpers

    private String tooltip(Pick p) {
        RankedMap m = p.map();
        StringBuilder sb = new StringBuilder("<html><b>").append(escape(m.fullName())).append("</b><br>")
                .append(escape(m.artist())).append("  ·  mapped by ").append(escape(m.mapper())).append("<br><br>");
        sb.append(String.format(Locale.ROOT, "%s  ·  %.2f★", escape(m.difficultyLabel()), m.stars()));
        if (m.hasRatings()) {
            sb.append(String.format(Locale.ROOT, "  ·  pass %.1f  ·  acc %.1f  ·  tech %.1f", m.passRating(), m.accRating(), m.techRating()));
        }
        sb.append("<br>");
        List<String> facts = new ArrayList<>();
        if (!Double.isNaN(m.bpm())) facts.add(String.format(Locale.ROOT, "%.0f BPM", m.bpm()));
        if (!Double.isNaN(m.njs())) facts.add(String.format(Locale.ROOT, "%.0f NJS", m.njs()));
        if (!Double.isNaN(m.nps())) facts.add(String.format(Locale.ROOT, "%.1f notes/s", m.nps()));
        if (m.durationSeconds() > 0) facts.add(String.format(Locale.ROOT, "%d:%02d", m.durationSeconds() / 60, m.durationSeconds() % 60));
        if (!m.styleLabel().isEmpty()) facts.add(m.styleLabel());
        if (m.upVotes() + m.downVotes() > 0) facts.add(m.upVotes() + " up / " + m.downVotes() + " down");
        sb.append(escape(String.join("  ·  ", facts))).append("<br><br>");
        if (p.played()) {
            sb.append("Your score: ").append(Category.percent(p.myScore().accuracy()))
              .append(String.format(Locale.ROOT, ", %.1f pp", p.myScore().pp()));
            if (p.myScore().timeSet() != null) sb.append(", ").append(DAY.format(p.myScore().timeSet()));
            sb.append("<br>");
        }
        sb.append("Expected: ").append(Category.percent(p.expectedAcc()));
        if (!Double.isNaN(p.expectedPp())) sb.append(String.format(Locale.ROOT, ", %.1f pp", p.expectedPp()));
        sb.append(String.format(Locale.ROOT, "  →  +%.1f pp to your total", p.gain()));
        if (!p.rivals().isEmpty()) {
            sb.append("<br>").append(p.rivals().size()).append(p.rivals().size() == 1 ? " rival beats you here" : " rivals beat you here")
              .append(String.format(Locale.ROOT, "; matching the best: +%.1f pp", p.rivalGain()));
        }
        if (hidden.contains(m.mapKey())) sb.append("<br><i>Hidden</i>");
        return sb.append("</html>").toString();
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static DocumentListener onChange(Runnable action) {
        return new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) { action.run(); }

            @Override
            public void removeUpdate(DocumentEvent e) { action.run(); }

            @Override
            public void changedUpdate(DocumentEvent e) { action.run(); }
        };
    }

    /** Makes the button wide enough for every given text, so it keeps one width. */
    private static void fixWidth(JButton button, String... texts) {
        String original = button.getText();
        int width = 0;
        for (String text : texts) {
            button.setText(text);
            width = Math.max(width, button.getPreferredSize().width);
        }
        button.setText(original);
        button.setPreferredSize(new Dimension(width + px(2 * SECTION), button.getPreferredSize().height));
    }

    /** Draws dim text exactly centered in the visible part of the component. */
    private static void paintCentered(JComponent c, Graphics g, String text) {
        Rectangle visible = c.getVisibleRect();
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setFont(c.getFont());
        g2.setColor(dimColor());
        g2.translate(visible.x, visible.y);
        drawCentered(g2, text, visible.width, visible.height);
        g2.dispose();
    }

    private static String number(double value, String format) {
        return Double.isNaN(value) ? "–" : String.format(Locale.ROOT, format, value);
    }

    // ---------------------------------------------------------------- table model

    /** The table's columns; each knows its width and how to sort it (null: not sortable). */
    private enum Column {
        SONG("Song", 300, Comparator.comparing((Pick p) -> p.map().fullName().toLowerCase(Locale.ROOT))),
        DIFFICULTY("Diff", 78, Comparator.comparingInt((Pick p) -> p.map().difficulty())),
        STARS("Stars", 58, Comparator.comparingDouble((Pick p) -> p.map().stars())),
        TECH("Tech", 52, nanLast((Pick p) -> p.map().techRating())),
        NJS("NJS", 46, nanLast((Pick p) -> p.map().njs())),
        YOURS("You", 70, nanLast((Pick p) -> p.played() ? p.myScore().accuracy() : Double.NaN)),
        EXPECTED("Expected", 76, Comparator.comparingDouble(Pick::expectedAcc)),
        GAIN("+pp", 58, Comparator.comparingDouble(Pick::gain)),
        RIVALS("Rivals", 58, Comparator.comparingInt((Pick p) -> p.rivals().size())),
        WHY("Why", 360, null);

        final String title;
        final int width;
        final Comparator<Pick> comparator;

        Column(String title, int width, Comparator<Pick> comparator) {
            this.title = title;
            this.width = width;
            this.comparator = comparator;
        }

        /** Sorts by the value, missing values (NaN) always as lowest. */
        private static Comparator<Pick> nanLast(java.util.function.ToDoubleFunction<Pick> value) {
            return Comparator.comparingDouble(p -> {
                double v = value.applyAsDouble(p);
                return Double.isNaN(v) ? Double.NEGATIVE_INFINITY : v;
            });
        }
    }

    private final class PickTableModel extends AbstractTableModel {
        private List<Pick> picks = List.of();

        void setPicks(List<Pick> picks) {
            this.picks = picks;
            fireTableDataChanged();
        }

        Pick pick(int row) {
            return picks.get(row);
        }

        @Override
        public int getRowCount() {
            return picks.size();
        }

        @Override
        public int getColumnCount() {
            return Column.values().length;
        }

        @Override
        public String getColumnName(int column) {
            return Column.values()[column].title;
        }

        @Override
        public Object getValueAt(int row, int column) {
            return picks.get(row); // the renderers show the right part; the comparators sort on it
        }
    }

    // ---------------------------------------------------------------- rendering

    /** Common base: hidden maps are drawn dim; numbers use the table's font. */
    private abstract class PickRenderer implements TableCellRenderer {
        boolean isHidden(Pick p) {
            return hidden.contains(p.map().mapKey());
        }

        Color foreground(JTable t, boolean selected, Pick p, Color normal) {
            if (selected) return t.getSelectionForeground();
            return isHidden(p) ? dimColor() : normal;
        }

        Color background(JTable t, boolean selected) {
            return selected ? t.getSelectionBackground() : t.getBackground();
        }
    }

    /** Two lines: song name (bold), then artist and mapper (dim). */
    private final class SongRenderer extends PickRenderer {
        private final JPanel panel = new JPanel(new GridLayout(2, 1, 0, px(2)));
        private final JLabel title = new JLabel();
        private final JLabel subtitle = new JLabel();

        SongRenderer() {
            title.setFont(title.getFont().deriveFont(Font.BOLD));
            panel.setBorder(scaledBorder(GAP - 2, SECTION - 4, GAP - 2, GAP));
            panel.add(title);
            panel.add(subtitle);
        }

        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int col) {
            Pick p = (Pick) value;
            RankedMap m = p.map();
            title.setText(m.fullName());
            subtitle.setText(m.artist() + "  ·  " + m.mapper() + (m.key().isEmpty() ? "" : "  ·  " + m.key()));
            title.setForeground(foreground(t, selected, p, t.getForeground()));
            subtitle.setForeground(selected ? t.getSelectionForeground() : dimColor());
            panel.setBackground(background(t, selected));
            return panel;
        }
    }

    /** The difficulty as a colored pill. */
    private final class DifficultyRenderer extends PickRenderer {
        private final JPanel panel = new JPanel(new GridBagLayout()); // centers the pill
        private final Pill pill = new Pill("Expert+", difficultyColor("Expert+"), 66);

        DifficultyRenderer() {
            panel.add(pill);
        }

        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int col) {
            RankedMap m = ((Pick) value).map();
            String name = m.difficultyName();
            pill.set("Standard".equals(m.mode()) ? name : name + "*", difficultyColor(name));
            panel.setBackground(background(t, selected));
            return panel;
        }
    }

    /** One line of text: the numbers and the reason. */
    private final class TextRenderer extends PickRenderer {
        private final DefaultTableCellRenderer label = new DefaultTableCellRenderer();

        TextRenderer(int alignment) {
            label.setHorizontalAlignment(alignment);
        }

        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int col) {
            Pick p = (Pick) value;
            Column column = Column.values()[t.convertColumnIndexToModel(col)];
            label.getTableCellRendererComponent(t, "", selected, false, row, col);
            Color color = t.getForeground();
            String text = switch (column) {
                case STARS -> number(p.map().stars(), "%.2f");
                case TECH -> number(p.map().techRating(), "%.1f");
                case NJS -> number(p.map().njs(), "%.0f");
                case YOURS -> p.played() ? Category.percent(p.myScore().accuracy()) : "–";
                case EXPECTED -> Category.percent(p.expectedAcc());
                case GAIN -> {
                    if (p.gain() >= 0.05) color = GAIN_COLOR;
                    yield p.gain() >= 0.05 ? number(p.gain(), "+%.1f") : "–";
                }
                case RIVALS -> {
                    if (!p.rivals().isEmpty()) color = RIVAL_COLOR;
                    yield p.rivals().isEmpty() ? "–" : String.valueOf(p.rivals().size());
                }
                case WHY -> category.reason(p, result);
                default -> "";
            };
            if (text.equals("–")) color = dimColor();
            label.setText(text);
            label.setForeground(foreground(t, selected, p, color));
            label.setBorder(column == Column.WHY ? scaledBorder(0, SECTION, 0, GAP) : scaledBorder(0, GAP, 0, GAP));
            return label;
        }
    }

    // ---------------------------------------------------------------- context menu

    /** Right click: context menu; double click: copy the !bsr request. */
    private final class TableMouseHandler extends MouseAdapter {
        @Override
        public void mousePressed(MouseEvent e) { maybeShowMenu(e); }

        @Override
        public void mouseReleased(MouseEvent e) { maybeShowMenu(e); } // popup trigger differs per OS

        @Override
        public void mouseClicked(MouseEvent e) {
            if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                Pick pick = pickAt(e);
                if (pick != null) copyBsr(pick);
            }
        }

        private void maybeShowMenu(MouseEvent e) {
            if (!e.isPopupTrigger()) return;
            Pick pick = pickAt(e);
            if (pick == null) return;
            int row = table.rowAtPoint(e.getPoint());
            table.setRowSelectionInterval(row, row);
            RankedMap map = pick.map();

            JPopupMenu menu = new JPopupMenu();
            JMenuItem bsr = menuItem(map.key().isEmpty() ? "Copy hash (no BeatSaver key known)" : "Copy \"" + map.bsrCommand() + "\"",
                    () -> copyBsr(pick));
            bsr.setFont(bsr.getFont().deriveFont(Font.BOLD));
            menu.add(bsr);
            menu.add(menuItem("Open on BeatSaver", () -> openLink(map.beatSaverUrl())));
            menu.add(menuItem("Open " + map.platform().getDisplayName() + " leaderboard", () -> openLink(map.leaderboardUrl())));
            if (!pick.rivals().isEmpty()) {
                menu.add(menuItem("Rivals' scores (" + pick.rivals().size() + ")…", () -> showRivals(pick)));
            }
            menu.addSeparator();
            menu.add(menuItem(hidden.contains(map.mapKey()) ? "Unhide" : "Hide (played it already)", () -> toggleHidden(pick)));
            menu.add(menuItem("Copy hash", () -> copy(map.hash(), "the hash")));
            menu.show(table, e.getX(), e.getY());
        }

        /** The pick under the mouse, or null below the last row. */
        private Pick pickAt(MouseEvent e) {
            int row = table.rowAtPoint(e.getPoint());
            return row < 0 ? null : tableModel.pick(table.convertRowIndexToModel(row));
        }

        private JMenuItem menuItem(String text, Runnable action) {
            JMenuItem item = new JMenuItem(text);
            item.addActionListener(ev -> action.run());
            return item;
        }
    }
}
