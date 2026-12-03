package io.github.marhotiewer.gui;

import io.github.marhotiewer.AppPaths;
import io.github.marhotiewer.Platform;
import io.github.marhotiewer.PlayerApi;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static io.github.marhotiewer.gui.Theme.GAP;
import static io.github.marhotiewer.gui.Theme.MARGIN;
import static io.github.marhotiewer.gui.Theme.SECTION;
import static io.github.marhotiewer.gui.Theme.px;

/** The player and ranking, rivals, startup, appearance and the app's own data. Changes save at once. */
@SuppressWarnings("serial") // Swing components are never serialized here
final class SettingsPage extends Page {

    private final JLabel coverUsage = Widgets.small(" ");
    private final List<PlayerRow> playerRows = new ArrayList<>();
    private Widgets.Segmented ranking;
    private final JLabel playerHint = Widgets.small(" ");
    private final JSpinner globalRivals;
    private final JSpinner countryRivals;
    private final JLabel hiddenText = Widgets.small(" ");
    private JButton unhide;
    private JButton refreshList;

    SettingsPage(Ctx ctx) {
        super(ctx);
        Settings s = ctx.settings();
        globalRivals = new JSpinner(new SpinnerNumberModel(s.globalRivals(), 0, Settings.MAX_RIVALS, 1));
        countryRivals = new JSpinner(new SpinnerNumberModel(s.countryRivals(), 0, Settings.MAX_RIVALS, 1));

        JPanel column = new Widgets.WidthTrackingPanel(new GridBagLayout());
        column.setBorder(Theme.pad(4, MARGIN, MARGIN, MARGIN));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.NORTH;
        c.insets = new Insets(0, 0, px(SECTION), 0);
        column.add(playerCard(s), c);
        column.add(rivalsCard(s), c);
        column.add(listsCard(s), c);
        column.add(previewsCard(s), c);
        column.add(appearanceCard(s), c);
        column.add(dataCard(), c);
        c.weighty = 1;
        c.insets = new Insets(0, 0, 0, 0);
        column.add(aboutCard(), c);

        add(Widgets.scroll(column), BorderLayout.CENTER);

        ctx.state().addListener(change -> {
            switch (change) {
                case RESULT, JOB -> refreshPlayers();
                case HIDDEN -> refreshHidden();
                default -> { }
            }
        });
        refreshPlayers();
        refreshHidden();
    }

    @Override
    String title() {
        return "Settings";
    }

    @Override
    String subtitle() {
        return "Saved automatically";
    }

    @Override
    void shown() {
        coverUsage.setText("Cover cache: " + Format.bytes(ctx.covers().diskUsage()));
        refreshPlayers();
    }

    // ---------------------------------------------------------------- the player

    /** One platform's row: the chosen player (read-only field) and Choose / Change and Remove buttons. */
    private final class PlayerRow {
        final Platform platform;
        final JTextField field = new JTextField(10);
        final JButton change;
        final JButton remove;

        PlayerRow(Platform platform) {
            this.platform = platform;
            field.setEditable(false);
            field.putClientProperty("JTextField.placeholderText", "No player chosen");
            change = Widgets.button("Choose…", Icons.of(Icons.Kind.SEARCH, 16), () -> {
                PlayerApi.Player p = AccountDialog.pick(ctx.frame(), platform,
                        ctx.settings().playerId(platform) != null ? ctx.settings().playerName(platform) : "");
                if (p != null) {
                    ctx.controller().choosePlayer(p);
                    refreshPlayers();
                }
            });
            remove = Widgets.button("Remove", null, () -> {
                ctx.settings().setPlayer(platform, null, null);
                if (platform == ctx.settings().platform()) ctx.state().setResult(null);
                ctx.log().info("Removed the " + platform.displayName() + " player");
                refreshPlayers();
                ctx.frame().repaint();
            });
        }

        void refresh() {
            String id = ctx.settings().playerId(platform);
            boolean idle = !ctx.state().busy();
            var r = ctx.state().result();
            if (id == null) {
                field.setText("");
                field.setToolTipText(null);
            } else if (r != null && r.player().platform() == platform && r.player().id().equals(id)) {
                field.setText(AccountDialog.describe(r.player()).replaceFirst("^", r.player().name() + "  ·  "));
                field.setToolTipText(r.player().profileUrl());
            } else {
                String name = ctx.settings().playerName(platform);
                field.setText((name.isEmpty() ? id : name) + "  ·  ID " + id);
                field.setToolTipText(null);
            }
            field.setCaretPosition(0);
            change.setText(id == null ? "Choose…" : "Change…");
            change.setEnabled(idle);
            remove.setEnabled(idle && id != null);
        }
    }

    private JComponent playerCard(Settings s) {
        Platform[] platforms = Platform.values();
        ranking = new Widgets.Segmented(java.util.Arrays.stream(platforms).map(Platform::displayName).toArray(String[]::new),
                s.platform().ordinal(), 110, i -> {
                    ctx.controller().setPlatform(platforms[i]);
                    refreshPlayers();
                });
        Form f = new Form();
        f.row("Ranking to climb", Widgets.row(0, ranking),
                "Maps are suggested for this ranking, with its own star ratings, pp and players.");
        for (Platform p : platforms) {
            PlayerRow row = new PlayerRow(p);
            playerRows.add(row);
            f.row(p.displayName() + " player", Widgets.row(GAP, row.field, row.change, row.remove), null);
        }
        JCheckBox autoLoad = flush(new JCheckBox("Load the player's maps when the app starts", s.autoLoad()));
        autoLoad.setOpaque(false);
        autoLoad.addActionListener(e -> s.setAutoLoad(autoLoad.isSelected()));
        f.row("", autoLoad, null);
        f.hint(playerHint);
        return Widgets.card("Player", null, f.panel);
    }

    private void refreshPlayers() {
        if (playerRows.isEmpty()) return; // still building the page
        playerRows.forEach(PlayerRow::refresh);
        ranking.setSelected(ctx.settings().platform().ordinal());
        var r = ctx.state().result();
        playerHint.setText(r == null ? "Search the player's name. Scores are public, so no password is needed."
                : "Loaded " + Format.ago(r.loadedAt()) + ". Press Refresh after a few plays to catch up.");
        refreshList.setEnabled(!ctx.state().busy() && ctx.controller().hasPlayer());
    }

    private JComponent rivalsCard(Settings s) {
        for (JSpinner sp : new JSpinner[]{globalRivals, countryRivals}) {
            ((JSpinner.DefaultEditor) sp.getEditor()).getTextField().setColumns(3);
            sp.setMaximumSize(sp.getPreferredSize());
            sp.addChangeListener(e -> s.setRivals(((Number) globalRivals.getValue()).intValue(),
                    ((Number) countryRivals.getValue()).intValue()));
        }
        Form f = new Form();
        f.row("Players above", Widgets.row(GAP, globalRivals, Widgets.dim("globally"), countryRivals, Widgets.dim("in the country")),
                "Their top plays show which maps they beat the player on. Used from the next Refresh.");
        return Widgets.card("Rivals", null, f.panel);
    }

    private JComponent listsCard(Settings s) {
        unhide = Widgets.button("Show all hidden maps", Icons.of(Icons.Kind.SHOW, 16), () -> ctx.controller().unhideAll());
        Form f = new Form();
        f.row("Hidden maps", Widgets.row(GAP, unhide, hiddenText), null);
        return Widgets.card("Map lists", null, f.panel);
    }

    private JComponent previewsCard(Settings s) {
        javax.swing.JSlider volume = new javax.swing.JSlider(0, 100, ctx.previews().volume());
        volume.setOpaque(false);
        volume.setPreferredSize(new Dimension(px(220), volume.getPreferredSize().height));
        JLabel percent = Widgets.dim(ctx.previews().volume() + "%");
        volume.addChangeListener(e -> {
            ctx.previews().setVolume(volume.getValue());
            percent.setText(volume.getValue() + "%");
        });
        ctx.previews().addListener(() -> {
            if (volume.getValue() != ctx.previews().volume()) volume.setValue(ctx.previews().volume());
        });
        javax.swing.JCheckBox onSelect = new javax.swing.JCheckBox("Play the preview when a map is selected", s.previewOnSelect());
        onSelect.setOpaque(false);
        onSelect.addActionListener(e -> s.setPreviewOnSelect(onSelect.isSelected()));
        JButton test = Widgets.button("Stop", Icons.of(Icons.Kind.STOP, 16), () -> ctx.previews().stop());

        Form f = new Form();
        f.row("Volume", Widgets.row(GAP, volume, percent, test), null);
        f.row("While browsing", onSelect, "Walk through a list with the arrow keys and hear every song."
                + " Otherwise click a cover or press Space. Esc stops the preview anywhere.");
        return Widgets.card("Song previews", null, f.panel);
    }

    private void refreshHidden() {
        int n = ctx.state().hidden().size();
        hiddenText.setText(n == 0 ? "No maps hidden on " + ctx.settings().platform().displayName()
                : Format.plural(n, "map", "maps") + " hidden on " + ctx.settings().platform().displayName());
        unhide.setEnabled(n > 0);
    }

    private JComponent appearanceCard(Settings s) {
        // the same Light / Dark switch style as in the sidebar, kept in sync with it
        Settings.Theme[] themes = {Settings.Theme.LIGHT, Settings.Theme.DARK};
        Widgets.Segmented theme = new Widgets.Segmented(new String[]{"Light", "Dark"},
                s.theme() == Settings.Theme.LIGHT ? 0 : 1, 72, i -> App.applyTheme(themes[i], s.accent()));
        ctx.frame().onThemeChange(() -> theme.setSelected(s.theme() == Settings.Theme.LIGHT ? 0 : 1));

        // swatches exactly as tall as the switch above, so both rows have the same height and left edge
        int size = theme.getPreferredSize().height;
        JPanel swatches = Widgets.transparent(null);
        swatches.setLayout(new javax.swing.BoxLayout(swatches, javax.swing.BoxLayout.X_AXIS));
        for (Settings.Accent a : Settings.Accent.values()) {
            if (swatches.getComponentCount() > 0) swatches.add(javax.swing.Box.createHorizontalStrut(px(GAP)));
            swatches.add(new Swatch(a, s, size, accent -> App.applyTheme(s.theme(), accent)));
        }

        Form f = new Form();
        f.row("Theme", Widgets.row(0, theme), null);
        f.row("Accent color", swatches, null);
        return Widgets.card("Appearance", null, f.panel);
    }

    private JComponent dataCard() {
        Path dir = AppPaths.dataDir();
        JTextField path = new JTextField(dir.toString(), 10);
        path.setEditable(false);
        JButton open = Widgets.button("Open", Icons.of(Icons.Kind.FOLDER, 16), () -> {
            try {
                Files.createDirectories(dir);
                MapActions.openFolder(ctx, dir);
            } catch (IOException e) {
                ctx.frame().toast(Toast.Kind.ERROR, "Could not open the folder", e.getMessage());
            }
        });
        JButton clearCovers = Widgets.button("Clear cover cache", null, () -> {
            try {
                ctx.covers().clear();
                shown();
                ctx.frame().toast(Toast.Kind.SUCCESS, "Cover cache cleared", "Covers download again when needed.");
            } catch (IOException e) {
                ctx.frame().toast(Toast.Kind.ERROR, "Could not clear the cover cache", e.getMessage());
            }
        });
        refreshList = Widgets.button("Fetch the ranked list now", Icons.of(Icons.Kind.SYNC, 16), () -> ctx.controller().load(true));
        refreshList.setToolTipText("The ranked list is kept for 6 hours; fetch it now, e.g. right after new maps were ranked");

        Form f = new Form();
        f.row("Data folder", Widgets.row(GAP, path, open), "Your settings, the saved ranked lists and caches. Delete it to reset the app.");
        f.row("", Widgets.row(GAP, refreshList, clearCovers, coverUsage), null);
        return Widgets.card("App data", null, f.panel);
    }

    private JComponent aboutCard() {
        JLabel version = Widgets.dim("RankedMapFinder " + AppPaths.version() + " · Java " + Runtime.version().feature());
        JButton github = Widgets.flat("Project on GitHub", Icons.of(Icons.Kind.LINK, 14),
                () -> MapActions.browse(ctx, "https://github.com/marhotiewer/RankedMapFinder"));
        return Widgets.card("About", github, Widgets.column(GAP, version));
    }

    // ---------------------------------------------------------------- helpers

    /** No margin around a check box, so its box lines up with the text above it. */
    private static <T extends javax.swing.AbstractButton> T flush(T b) {
        b.setMargin(new java.awt.Insets(0, 0, 0, 0));
        return b;
    }

    // ---------------------------------------------------------------- form layout

    /** Label column on the left, control and optional hint on the right. */
    private static final class Form {
        final JPanel panel = Widgets.transparent(new GridBagLayout());
        private int row;

        void row(String label, JComponent control, String hint) {
            GridBagConstraints c = new GridBagConstraints();
            c.gridy = row++;
            c.gridx = 0;
            c.anchor = GridBagConstraints.WEST;
            c.insets = new Insets(px(6), 0, px(6), px(SECTION + 8));
            JLabel l = new JLabel(label);
            Dimension size = new Dimension(px(170), l.getPreferredSize().height); // same label column in every card
            l.setPreferredSize(size);
            l.setMinimumSize(size);
            panel.add(l, c);
            c.gridx = 1;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.insets = new Insets(px(6), 0, px(6), 0);
            panel.add(control, c);
            if (hint != null) hint(Widgets.small(hint));
        }

        void hint(JLabel hint) {
            GridBagConstraints c = new GridBagConstraints();
            c.gridy = row++;
            c.gridx = 1;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.insets = new Insets(0, 0, px(4), 0);
            panel.add(hint, c);
        }
    }

    /**
     * A round accent color button that fills its whole square, so every swatch has the same size and
     * edges. The current one shows a ring cut into the circle, never a bigger outline that would
     * change its size or push its neighbours.
     */
    private static final class Swatch extends JComponent {
        private final Settings.Accent accent;
        private final Settings settings;
        private boolean hover;

        Swatch(Settings.Accent accent, Settings settings, int size, Consumer<Settings.Accent> onPick) {
            this.accent = accent;
            this.settings = settings;
            Dimension d = new Dimension(size, size);
            setPreferredSize(d);
            setMaximumSize(d);
            setMinimumSize(d);
            setToolTipText(accent.label);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    onPick.accept(accent);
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
            float d = Math.min(getWidth(), getHeight());
            Color color = new Color(accent.rgb);
            g2.setColor(hover && settings.accent() != accent ? Theme.mix(color, Color.WHITE, 0.15) : color);
            g2.fill(new java.awt.geom.Ellipse2D.Float(0, 0, d, d));
            if (settings.accent() == accent) { // a ring in the card's color, cut into the circle
                float stroke = px(2f);
                float inset = px(3f) + stroke / 2;
                g2.setColor(Theme.card());
                g2.setStroke(new java.awt.BasicStroke(stroke));
                g2.draw(new java.awt.geom.Ellipse2D.Float(inset, inset, d - 2 * inset, d - 2 * inset));
            }
            g2.dispose();
        }
    }
}
