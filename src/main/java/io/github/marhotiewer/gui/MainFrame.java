package io.github.marhotiewer.gui;

import io.github.marhotiewer.AppPaths;
import io.github.marhotiewer.MapFinder;
import io.github.marhotiewer.Platform;
import io.github.marhotiewer.PlayerApi;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Frame;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Taskbar;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.IntSupplier;

import static io.github.marhotiewer.gui.Theme.GAP;
import static io.github.marhotiewer.gui.Theme.MARGIN;
import static io.github.marhotiewer.gui.Theme.SECTION;
import static io.github.marhotiewer.gui.Theme.px;

/**
 * The main window: a sidebar to switch pages, a header with the page title and the main
 * actions, the page itself, and a status bar showing the running job.
 */
@SuppressWarnings("serial") // Swing components are never serialized here
final class MainFrame extends JFrame {

    private final Settings settings;
    private final AppState state = new AppState();
    private final ActivityLog log = new ActivityLog();
    private final Controller controller;
    private final CoverCache covers;
    private final Previews previews;
    private final Ctx ctx;

    private final List<Page> pages = new ArrayList<>();
    private final List<NavItem> navItems = new ArrayList<>();
    private final CardLayout pageCards = new CardLayout();
    private final JPanel pageHost = Widgets.transparent(pageCards);
    private int current = -1;

    private final JLabel pageTitle = new JLabel();
    private final JLabel pageSubtitle = Widgets.dim("");
    private final JButton refreshButton;
    private final JButton mainButton;

    private final JLabel statusLeft = new JLabel();
    private final JLabel statusRight = Widgets.small("");
    private final JProgressBar progress = new JProgressBar();
    private PlayerChip playerChip; // made once the controller exists: it asks it for its text

    private final Toast.Host toasts;
    private final List<Runnable> themeListeners = new CopyOnWriteArrayList<>();
    private final Timer clock = new Timer(30_000, e -> refreshStatus()); // keeps "loaded 5 minutes ago" current

    MainFrame(Settings settings) {
        super("RankedMapFinder");
        this.settings = settings;
        toasts = new Toast.Host(getLayeredPane());
        controller = new Controller(state, settings, log, this::toast);
        covers = new CoverCache();
        previews = new Previews(settings, this::toast);
        ctx = new Ctx(state, settings, controller, covers, previews, log, this);
        playerChip = new PlayerChip();

        setIconImages(List.of(appIcon(16), appIcon(32), appIcon(64), appIcon(128)));
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                close();
            }
        });

        refreshButton = Widgets.button("Refresh", Icons.of(Icons.Kind.SYNC, 16), () -> controller.load(false));
        refreshButton.setToolTipText("Read the player's scores and the rivals again, e.g. after a few plays");
        mainButton = Widgets.primary("Choose player", Icons.of(Icons.Kind.USER, 16, Color.WHITE), this::mainAction);

        pages.add(new OverviewPage(ctx));
        pages.add(new MapsPage(ctx));
        pages.add(new QueuePage(ctx));
        pages.add(new ClimbPage(ctx));
        pages.add(new RivalsPage(ctx));
        pages.add(new StatsPage(ctx));
        pages.add(new ActivityPage(ctx));
        pages.add(new SettingsPage(ctx));
        for (int i = 0; i < pages.size(); i++) pageHost.add(pages.get(i), String.valueOf(i));

        setContentPane(buildContent());
        // nothing has keyboard focus at start, so no button shows a focus ring until you press Tab
        getContentPane().setFocusable(true);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                getContentPane().requestFocusInWindow();
            }
        });

        state.addListener(change -> {
            refreshStatus();
            if (change == AppState.Change.JOB) updateTaskbar();
            if (change == AppState.Change.RESULT && current >= 0) pageSubtitle.setText(pages.get(current).subtitle());
        });

        setMinimumSize(new Dimension(px(1120), px(700)));
        restoreBounds();
        showPage(controller.hasPlayer() ? 1 : 0);
        refreshStatus();
        clock.start();
    }

    /** Loads the chosen player's maps. Call once the window is visible. */
    void start() {
        controller.start();
        if (!controller.hasPlayer()) {
            toast(Toast.Kind.INFO, "Welcome!", "Choose the player to find maps for: search their name.");
        }
    }

    // ---------------------------------------------------------------- layout

    private JPanel buildContent() {
        JPanel sidebar = new Sidebar();

        pageTitle.setFont(Theme.font(Font.BOLD, 11));
        JPanel titles = Widgets.column(2, pageTitle, pageSubtitle);
        JPanel header = Widgets.transparent(new BorderLayout(px(SECTION), 0));
        header.setBorder(Theme.pad(MARGIN, MARGIN, SECTION, MARGIN));
        header.add(titles, BorderLayout.CENTER);
        header.add(Widgets.centered(Widgets.row(GAP, refreshButton, mainButton)), BorderLayout.EAST);

        JPanel main = Widgets.transparent(new BorderLayout());
        main.add(header, BorderLayout.NORTH);
        main.add(pageHost, BorderLayout.CENTER);
        JPanel south = Widgets.transparent(new BorderLayout());
        south.add(new NowPlayingBar(ctx), BorderLayout.NORTH);
        south.add(statusBar(), BorderLayout.SOUTH);
        main.add(south, BorderLayout.SOUTH);

        JPanel root = new JPanel(new BorderLayout());
        // Esc stops the preview wherever the focus is (dialogs have their own Esc)
        root.registerKeyboardAction(e -> previews.stop(), javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        root.add(sidebar, BorderLayout.WEST);
        root.add(main, BorderLayout.CENTER);
        return root;
    }

    private JComponent statusBar() {
        progress.setPreferredSize(new Dimension(px(220), px(6)));
        progress.setVisible(false);
        statusLeft.setFont(Theme.font(Font.PLAIN, -1));
        JPanel left = Widgets.row(SECTION, statusLeft, progress);
        JPanel bar = new JPanel(new BorderLayout(px(SECTION), 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(Theme.sidebar());
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setColor(Theme.border());
                g.drawLine(0, 0, getWidth(), 0);
            }
        };
        bar.setBorder(Theme.pad(7, MARGIN, 7, MARGIN));
        bar.add(left, BorderLayout.WEST);
        bar.add(statusRight, BorderLayout.EAST);
        return bar;
    }

    // ---------------------------------------------------------------- pages

    void showPage(int index) {
        if (index < 0 || index >= pages.size()) return;
        current = index;
        Page page = pages.get(index);
        pageCards.show(pageHost, String.valueOf(index));
        pageTitle.setText(page.title());
        pageSubtitle.setText(page.subtitle());
        for (NavItem n : navItems) n.repaint();
        page.shown();
    }

    /** Shows the page's subtitle again, for a page whose subtitle changed. */
    void refreshSubtitle(Page page) {
        if (current >= 0 && pages.get(current) == page) pageSubtitle.setText(page.subtitle());
    }

    /** Shows the page of this type. */
    void showPage(Class<? extends Page> type) {
        for (int i = 0; i < pages.size(); i++) if (type.isInstance(pages.get(i))) showPage(i);
    }

    void showDetails(MapFinder.Pick pick) {
        new MapDetailsDialog(ctx, pick).setVisible(true);
    }

    /** An unexpected error somewhere in the app: shown in the Activity log instead of only on a console. */
    void reportUnexpected(Throwable e) {
        log.error("Unexpected error: " + Controller.describe(e));
    }

    void toast(Toast.Kind kind, String title, String message) {
        toasts.show(kind, title, message);
    }

    void onThemeChange(Runnable r) {
        themeListeners.add(r);
    }

    /** Called by {@link App} after the theme or accent changed. */
    void themeChanged() {
        Widgets.restylePrimary(mainButton);
        themeListeners.forEach(Runnable::run);
        refreshStatus();
        repaint();
    }

    /** Lets the user search a player on this ranking; chosen, their maps are loaded. */
    void choosePlayer(Platform platform) {
        String current = settings.playerId(platform) != null ? settings.playerName(platform) : "";
        PlayerApi.Player chosen = AccountDialog.pick(this, platform, current);
        if (chosen != null) {
            controller.choosePlayer(chosen);
            showPage(MapsPage.class);
        }
    }

    // ---------------------------------------------------------------- actions

    private void mainAction() {
        if (controller.busy()) {
            controller.cancel();
        } else {
            choosePlayer(settings.platform());
        }
    }

    private void close() {
        saveBounds();
        previews.close();
        controller.shutdown();
        dispose();
        System.exit(0);
    }

    // ---------------------------------------------------------------- status

    private void refreshStatus() {
        AppState.Job job = state.job();
        boolean busy = job != null;

        mainButton.setText(busy ? "Cancel" : controller.hasPlayer() ? "Change player" : "Choose player");
        mainButton.setIcon(Icons.of(busy ? Icons.Kind.CANCEL : Icons.Kind.USER, 16, Color.WHITE));
        mainButton.setToolTipText(busy ? "Stop the running job"
                : "Search the player to find maps for, on " + settings.platform().displayName());
        Widgets.restylePrimary(mainButton);
        refreshButton.setEnabled(!busy && controller.hasPlayer());

        if (busy) {
            statusLeft.setIcon(null);
            statusLeft.setText(job.title() + (job.detail().isEmpty() ? "" : "  ·  " + job.detail()));
            progress.setVisible(true);
            progress.setIndeterminate(job.indeterminate());
            if (!job.indeterminate()) {
                progress.setMaximum(Math.max(1, job.total()));
                progress.setValue(Math.min(job.done(), job.total()));
            }
        } else {
            progress.setVisible(false);
            progress.setIndeterminate(false);
            statusLeft.setIcon(Icons.of(Icons.Kind.CHECK, 14, Theme.SUCCESS));
            statusLeft.setText("Ready");
        }
        MapFinder.Result r = state.result();
        statusRight.setText(r == null ? settings.platform().displayName() + " ranking  ·  nothing loaded yet"
                : r.request().platform().displayName() + " ranking  ·  "
                + Format.plural(r.picks().size(), "ranked map", "ranked maps") + "  ·  loaded " + Format.ago(r.loadedAt()));
        playerChip.repaint();
        for (NavItem n : navItems) n.repaint();
    }

    /** Shows progress on the Windows taskbar button / macOS dock icon where supported. */
    private void updateTaskbar() {
        try {
            if (!Taskbar.isTaskbarSupported()) return;
            Taskbar tb = Taskbar.getTaskbar();
            AppState.Job job = state.job();
            if (tb.isSupported(Taskbar.Feature.PROGRESS_STATE_WINDOW)) {
                tb.setWindowProgressState(this, job == null ? Taskbar.State.OFF
                        : job.indeterminate() ? Taskbar.State.INDETERMINATE : Taskbar.State.NORMAL);
            }
            if (job != null && !job.indeterminate() && tb.isSupported(Taskbar.Feature.PROGRESS_VALUE_WINDOW)) {
                tb.setWindowProgressValue(this, (int) (100L * job.done() / Math.max(1, job.total())));
            }
        } catch (RuntimeException ignored) {
            // purely cosmetic
        }
    }

    // ---------------------------------------------------------------- window bounds

    private void restoreBounds() {
        Rectangle saved = settings.windowBounds();
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        if (saved != null && mostlyOnScreen(saved)) {
            setBounds(saved);
        } else {
            setSize(Math.min(px(1280), screen.width), Math.min(px(820), screen.height));
            setLocationRelativeTo(null);
        }
        if (settings.maximized()) setExtendedState(getExtendedState() | Frame.MAXIMIZED_BOTH);
    }

    /** True if a good part of the window (at least 400 × 200) is on one of the screens. */
    private static boolean mostlyOnScreen(Rectangle r) {
        for (java.awt.GraphicsDevice d : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            Rectangle visible = r.intersection(d.getDefaultConfiguration().getBounds());
            if (visible.width >= px(400) && visible.height >= px(200)) return true;
        }
        return false;
    }

    private void saveBounds() {
        boolean maximized = (getExtendedState() & Frame.MAXIMIZED_BOTH) != 0;
        if (!maximized) settings.setWindowBounds(getBounds(), false);
        else settings.setWindowBounds(settings.windowBounds() != null ? settings.windowBounds() : getBounds(), true);
    }

    // ---------------------------------------------------------------- app icon

    /** The app icon: a gradient tile with a star, drawn at the given size. */
    static BufferedImage appIcon(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = Theme.smooth(img.createGraphics());
        paintLogo(g, 0, 0, size, new Color(0x8B5CF6));
        g.dispose();
        return img;
    }

    static void paintLogo(Graphics2D g, int x, int y, int size, Color accent) {
        g.setPaint(new GradientPaint(x, y, accent, x + size, y + size, Theme.mix(accent, new Color(0x0E7490), 0.75)));
        g.fillRoundRect(x, y, size, size, size * 9 / 20, size * 9 / 20);
        g.setColor(new Color(0xFFD45C));
        g.fill(Icons.star(x + size / 2.0, y + size * 0.53, size * 0.33, size * 0.145));
    }

    // ---------------------------------------------------------------- sidebar

    private final class Sidebar extends JPanel {
        Sidebar() {
            super(new BorderLayout());
            setPreferredSize(new Dimension(px(244), 10));
            setBorder(Theme.pad(MARGIN, 14, SECTION, 14));

            JPanel brand = new JPanel() {
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
                    int s = px(36);
                    paintLogo(g2, px(6), (getHeight() - s) / 2, s, Theme.accent());
                    int tx = px(6) + s + px(12);
                    g2.setFont(Theme.font(Font.BOLD, 3));
                    FontMetrics fm = g2.getFontMetrics();
                    g2.setColor(Theme.text());
                    int top = (getHeight() - fm.getHeight() - px(14)) / 2;
                    g2.drawString("RankedMapFinder", tx, top + fm.getAscent());
                    g2.setFont(Theme.font(Font.PLAIN, -2));
                    g2.setColor(Theme.dim());
                    g2.drawString("Version " + AppPaths.version(), tx, top + fm.getHeight() + g2.getFontMetrics().getAscent());
                    g2.dispose();
                }
            };
            brand.setOpaque(false);
            brand.setPreferredSize(new Dimension(10, px(48)));

            JPanel nav = Widgets.transparent(null);
            nav.setLayout(new javax.swing.BoxLayout(nav, javax.swing.BoxLayout.Y_AXIS));
            nav.setBorder(Theme.pad(MARGIN, 0, 0, 0));
            addNav(nav, 0, Icons.Kind.OVERVIEW, () -> 0);
            addNav(nav, 1, Icons.Kind.TARGET, () -> 0);
            addNav(nav, 2, Icons.Kind.QUEUE, () -> state.queue().size());
            addNav(nav, 3, Icons.Kind.CLIMB, () -> 0);
            addNav(nav, 4, Icons.Kind.RIVALS, () -> state.hasResult() ? state.result().rivals().size() : 0);
            addNav(nav, 5, Icons.Kind.CHART, () -> 0);
            addNav(nav, 6, Icons.Kind.ACTIVITY, () -> 0);
            addNav(nav, 7, Icons.Kind.SETTINGS, () -> 0);

            // player card and theme switch share the sidebar's width, so their edges line up
            JPanel bottom = Widgets.transparent(new BorderLayout(0, px(GAP)));
            bottom.add(playerChip, BorderLayout.CENTER);
            bottom.add(new ThemeSwitch(), BorderLayout.SOUTH);

            add(brand, BorderLayout.NORTH);
            add(nav, BorderLayout.CENTER);
            add(bottom, BorderLayout.SOUTH);
        }

        private void addNav(JPanel nav, int index, Icons.Kind icon, IntSupplier badge) {
            NavItem item = new NavItem(index, icon, badge);
            navItems.add(item);
            item.setAlignmentX(LEFT_ALIGNMENT);
            nav.add(item);
            nav.add(javax.swing.Box.createVerticalStrut(px(4)));
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(Theme.sidebar());
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(Theme.border());
            g.drawLine(getWidth() - 1, 0, getWidth() - 1, getHeight());
        }
    }

    /** A sidebar entry: icon, page name and an optional count badge. */
    private final class NavItem extends JComponent {
        private final int index;
        private final Icons.Kind icon;
        private final IntSupplier badge;
        private boolean hover;

        NavItem(int index, Icons.Kind icon, IntSupplier badge) {
            this.index = index;
            this.icon = icon;
            this.badge = badge;
            Dimension d = new Dimension(Integer.MAX_VALUE, px(40));
            setMaximumSize(d);
            setPreferredSize(new Dimension(px(200), px(40)));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    showPage(index);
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
            boolean selected = current == index;
            int w = getWidth();
            int h = getHeight();
            int arc = px(12);
            if (selected) {
                g2.setColor(Theme.withAlpha(Theme.accent(), Theme.isDark() ? 52 : 36));
                g2.fillRoundRect(0, 0, w, h, arc, arc);
                g2.setColor(Theme.accent());
                g2.fillRoundRect(0, px(10), px(4), h - px(20), px(4), px(4));
            } else if (hover) {
                g2.setColor(Theme.cardHover());
                g2.fillRoundRect(0, 0, w, h, arc, arc);
            }
            Color fg = selected ? (Theme.isDark() ? Color.WHITE : Theme.mix(Theme.accent(), Color.BLACK, 0.35)) : Theme.text();
            Icons.of(icon, 18, selected ? Theme.accent() : Theme.dim()).paintIcon(this, g2, px(14), (h - px(18)) / 2);
            g2.setFont(Theme.font(selected ? Font.BOLD : Font.PLAIN, 1));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(fg);
            g2.drawString(pages.get(index).title(), px(14 + 18 + 12), (h - fm.getHeight()) / 2 + fm.getAscent());

            int count = badge.getAsInt();
            if (count > 0) {
                String text = count > 999 ? "999+" : String.valueOf(count);
                g2.setFont(Theme.font(Font.BOLD, -3));
                FontMetrics bfm = g2.getFontMetrics();
                int bw = Math.max(px(20), bfm.stringWidth(text) + px(12));
                int bh = px(20);
                int bx = w - bw - px(10);
                int by = (h - bh) / 2;
                g2.setColor(Theme.accent());
                g2.fillRoundRect(bx, by, bw, bh, bh, bh);
                g2.setColor(Color.WHITE);
                Theme.drawCentered(g2, text, bx, by, bw, bh);
            }
            g2.dispose();
        }
    }

    /**
     * A two-part Light / Dark switch in the style of the player card above it: same width,
     * corners and border, with the current theme highlighted like the selected page.
     */
    private final class ThemeSwitch extends JComponent {
        private int hover = -1; // 0 light, 1 dark

        ThemeSwitch() {
            setToolTipText(""); // registers for tooltips; the text comes from getToolTipText()
            setPreferredSize(new Dimension(px(200), px(38)));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    Settings.Theme pick = half(e) == 0 ? Settings.Theme.LIGHT : Settings.Theme.DARK;
                    if (pick != settings.theme()) App.applyTheme(pick, settings.accent());
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    if (half(e) != hover) {
                        hover = half(e);
                        repaint();
                    }
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = -1;
                    repaint();
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private int half(MouseEvent e) {
            return e.getX() < getWidth() / 2 ? 0 : 1;
        }

        @Override
        public String getToolTipText() {
            return "Light or dark theme";
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
            int w = getWidth();
            int h = getHeight();
            int arc = px(12);
            g2.setColor(Theme.card());
            g2.fillRoundRect(0, 0, w, h, arc, arc);
            g2.setColor(Theme.border());
            g2.drawRoundRect(0, 0, w - 1, h - 1, arc, arc);

            int selected = settings.theme() == Settings.Theme.LIGHT ? 0 : 1;
            int inset = px(3);
            int half = (w - 2 * inset) / 2;
            String[] labels = {"Light", "Dark"};
            Icons.Kind[] icons = {Icons.Kind.SUN, Icons.Kind.MOON};
            g2.setFont(Theme.font(Font.BOLD, -1));
            FontMetrics fm = g2.getFontMetrics();
            int icon = px(16);
            int gap = px(6);
            for (int i = 0; i < 2; i++) {
                int x = inset + i * half;
                int segW = i == 0 ? half : w - 2 * inset - half;
                if (i == selected) {
                    g2.setColor(Theme.withAlpha(Theme.accent(), Theme.isDark() ? 52 : 36));
                    g2.fillRoundRect(x, inset, segW, h - 2 * inset, arc - inset, arc - inset);
                } else if (i == hover) {
                    g2.setColor(Theme.cardHover());
                    g2.fillRoundRect(x, inset, segW, h - 2 * inset, arc - inset, arc - inset);
                }
                Color fg = i == selected ? Theme.accent() : Theme.dim();
                int contentW = icon + gap + fm.stringWidth(labels[i]);
                int cx = x + (segW - contentW) / 2; // icon and label centered as one unit
                Icons.of(icons[i], 16, fg).paintIcon(this, g2, cx, (h - icon) / 2);
                g2.setColor(i == selected ? (Theme.isDark() ? Color.WHITE : Theme.mix(Theme.accent(), Color.BLACK, 0.35)) : Theme.dim());
                g2.drawString(labels[i], cx + icon + gap, (h - fm.getHeight()) / 2 + fm.getAscent());
            }
            g2.dispose();
        }
    }

    /** The chosen player at the bottom of the sidebar; click to choose another. */
    private final class PlayerChip extends JComponent {
        private boolean hover;

        PlayerChip() {
            setToolTipText(""); // registers for tooltips; the text comes from getToolTipText()
            setPreferredSize(new Dimension(px(200), px(56)));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (controller.busy()) toast(Toast.Kind.INFO, "One moment", "Wait for the running job to finish, or cancel it.");
                    else choosePlayer(settings.platform());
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
        public String getToolTipText() {
            return controller.hasPlayer() ? "Click to find maps for someone else" : "Choose the player to find maps for";
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
            int arc = px(12);
            g2.setColor(hover ? Theme.cardHover() : Theme.card());
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
            g2.setColor(Theme.border());
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            Platform platform = settings.platform();
            Icons.of(Icons.Kind.USER, 18, Theme.platform(platform)).paintIcon(this, g2, px(12), (getHeight() - px(18)) / 2);

            MapFinder.Result r = state.result();
            int x = px(12 + 18 + 10);
            int w = getWidth() - x - px(10);
            g2.setFont(Theme.font(Font.BOLD, -1));
            FontMetrics fm = g2.getFontMetrics();
            g2.setFont(Theme.font(Font.PLAIN, -2));
            FontMetrics fm2 = g2.getFontMetrics();
            int top = (getHeight() - fm.getHeight() - fm2.getHeight()) / 2;
            String name = !controller.hasPlayer() ? "No player chosen"
                    : r != null ? r.player().name() : settings.playerName(platform);
            String sub = !controller.hasPlayer() ? "Click to choose"
                    : r != null && r.player().rank() > 0 ? platform.displayName() + "  ·  #" + Format.count(r.player().rank())
                    : state.busy() ? "Loading…" : platform.displayName();
            g2.setFont(Theme.font(Font.BOLD, -1));
            g2.setColor(Theme.text());
            g2.drawString(Theme.ellipsize(name, fm, w), x, top + fm.getAscent());
            g2.setFont(Theme.font(Font.PLAIN, -2));
            g2.setColor(Theme.dim());
            g2.drawString(Theme.ellipsize(sub, fm2, w), x, top + fm.getHeight() + fm2.getAscent());
            g2.dispose();
        }
    }
}
