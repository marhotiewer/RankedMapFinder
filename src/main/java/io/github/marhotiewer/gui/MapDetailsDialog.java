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
        content.add(rivals(), BorderLayout.CENTER);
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
            if (gain >= 0.05) g.setForeground(Theme.isDark() ? Theme.SUCCESS : Theme.mix(Theme.SUCCESS, Color.BLACK, 0.3));
            grid.add(g, c);
            c.gridx = 5;
            c.weightx = 1;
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
        bar.add(Widgets.row(GAP, hide, copy, close), BorderLayout.EAST);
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

    /** The cover as a large rounded tile; a placeholder until it has loaded. */
    private final class CoverView extends JComponent {
        BufferedImage image;

        CoverView() {
            Dimension d = new Dimension(px(COVER), px(COVER));
            setPreferredSize(d);
            setMinimumSize(d);
        }

        @Override
        protected void paintComponent(Graphics g) {
            int size = Math.min(getWidth(), getHeight());
            Widgets.paintCover((Graphics2D) g, image, map.hash(), 0, 0, size, px(18));
        }
    }
}
