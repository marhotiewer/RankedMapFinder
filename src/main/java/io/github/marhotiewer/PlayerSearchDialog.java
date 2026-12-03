package io.github.marhotiewer;

import com.formdev.flatlaf.FlatClientProperties;
import io.github.marhotiewer.PlayerApi.Player;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Locale;

import static io.github.marhotiewer.Ui.*;

/**
 * Finds a player on one platform by name and returns the one you pick. Every result shows
 * name, country, rank, pp and average accuracy, so you can check it is the right player.
 * Double-click or Enter on a result picks it.
 */
@SuppressWarnings("serial") // Swing components are never serialized here
final class PlayerSearchDialog extends JDialog {

    private final MapFinder finder;
    private final Platform platform;
    private final JTextField query = new JTextField(28);
    private final DefaultListModel<Player> results = new DefaultListModel<>();
    private final JList<Player> list = new JList<>(results) {
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getModel().getSize() == 0) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setColor(dimColor());
                drawCentered(g2, emptyText, getWidth(), getHeight());
                g2.dispose();
            }
        }
    };
    private final JLabel status = new JLabel(" ");
    private final JButton searchButton = new JButton("Search");
    private final JButton chooseButton = new JButton("Choose");
    private String emptyText = "Type a player name and press Search";
    private Player chosen;
    private Thread running;
    private int generation; // ignores the results of an older search

    private PlayerSearchDialog(Window owner, MapFinder finder, Platform platform, String initial) {
        super(owner, "Find a " + platform.getDisplayName() + " player", ModalityType.APPLICATION_MODAL);
        this.finder = finder;
        this.platform = platform;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        query.setText(initial);
        query.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Player name");
        query.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        searchButton.addActionListener(e -> search());
        chooseButton.addActionListener(e -> choose());
        chooseButton.setEnabled(false);
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        dim(status);

        list.setCellRenderer(new PlayerRenderer());
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFixedCellHeight(px(52));
        list.addListSelectionListener(e -> chooseButton.setEnabled(list.getSelectedValue() != null));
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2 && list.getSelectedValue() != null) choose();
            }
        });
        // Enter in the list picks; Down in the search field moves into the results
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "choose");
        list.getActionMap().put("choose", action(this::choose));
        query.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "toList");
        query.getActionMap().put("toList", action(() -> {
            if (results.isEmpty()) return;
            list.requestFocusInWindow();
            if (list.getSelectedIndex() < 0) list.setSelectedIndex(0);
        }));
        JScrollPane scroll = new JScrollPane(list);
        scroll.setPreferredSize(px(new Dimension(520, 300)));

        JLabel intro = dim(new JLabel("Search the " + platform.getDisplayName()
                + " player name and pick the right player. Profiles are public, so no login is needed."));
        JPanel searchRow = new JPanel(new BorderLayout(px(GAP), 0));
        searchRow.add(query, BorderLayout.CENTER);
        searchRow.add(searchButton, BorderLayout.EAST);
        JPanel top = new JPanel(new BorderLayout(0, px(SECTION - 4)));
        top.add(intro, BorderLayout.NORTH);
        top.add(searchRow, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new GridLayout(1, 2, px(GAP), 0));
        buttons.add(cancel);
        buttons.add(chooseButton);
        JPanel bottom = new JPanel(new BorderLayout(px(SECTION), 0));
        JPanel statusBox = new JPanel(new BorderLayout());
        statusBox.setBorder(alignWithControls());
        statusBox.add(status, BorderLayout.CENTER);
        bottom.add(statusBox, BorderLayout.CENTER);
        bottom.add(buttons, BorderLayout.EAST);

        JPanel content = new JPanel(new BorderLayout(0, px(SECTION)));
        content.setBorder(scaledBorder(MARGIN, MARGIN, MARGIN, MARGIN));
        content.add(top, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(bottom, BorderLayout.SOUTH);
        setContentPane(content);

        getRootPane().setDefaultButton(searchButton); // Enter in the field searches
        // after results arrive Enter picks; typing a new name makes Enter search again
        query.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) { getRootPane().setDefaultButton(searchButton); }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) { getRootPane().setDefaultButton(searchButton); }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        });
        getRootPane().registerKeyboardAction(e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        pack();
        setMinimumSize(getSize());
        setLocationRelativeTo(owner);
        if (!initial.isBlank()) SwingUtilities.invokeLater(this::search);
    }

    /**
     * Shows the dialog and returns the chosen player, or null if cancelled.
     *
     * @param initial name to search right away, may be empty
     */
    static Player pick(Component parent, MapFinder finder, Platform platform, String initial) {
        Window owner = parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent);
        PlayerSearchDialog d = new PlayerSearchDialog(owner, finder, platform, initial == null ? "" : initial.trim());
        d.setVisible(true);
        return d.chosen;
    }

    @Override
    public void dispose() {
        if (running != null) running.interrupt();
        super.dispose();
    }

    private void choose() {
        chosen = list.getSelectedValue();
        if (chosen != null) dispose();
    }

    private void search() {
        String text = query.getText().trim();
        if (text.isEmpty()) return;
        if (running != null) running.interrupt();
        int mine = ++generation;
        results.clear();
        chooseButton.setEnabled(false);
        emptyText = "Searching…";
        list.repaint();
        status.setText("Searching " + platform.getDisplayName() + "…");
        running = Thread.ofVirtual().start(() -> {
            try {
                List<Player> found = finder.search(platform, text);
                SwingUtilities.invokeLater(() -> {
                    if (mine != generation) return;
                    found.forEach(results::addElement);
                    emptyText = "No player found. Check the spelling, or try the other platform.";
                    list.repaint();
                    status.setText(found.isEmpty() ? " "
                            : found.size() == 1 ? "1 player found. Is this the one? Choose it."
                            : found.size() + " players found");
                    if (!found.isEmpty()) {
                        list.setSelectedIndex(0);
                        getRootPane().setDefaultButton(chooseButton); // Enter now picks the selected player
                    }
                });
            } catch (InterruptedException e) {
                // a newer search started, or the dialog closed
            } catch (Exception e) {
                String message = Main.describe(e);
                SwingUtilities.invokeLater(() -> {
                    if (mine != generation) return;
                    emptyText = "Could not search";
                    list.repaint();
                    status.setText("Could not search: " + message);
                });
            }
        });
    }

    private static Action action(Runnable r) {
        return new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                r.run();
            }
        };
    }

    /** "#951 global  ·  #29 in NL  ·  12,252 pp  ·  94.64%  ·  ID 7656…" */
    static String describe(Player p) {
        StringBuilder sb = new StringBuilder();
        sb.append(p.rank() > 0 ? String.format(Locale.ROOT, "#%,d global", p.rank()) : "Unranked");
        if (p.rank() > 0 && p.countryRank() > 0 && !p.country().isEmpty()) {
            sb.append(String.format(Locale.ROOT, "  ·  #%,d in %s", p.countryRank(), p.country()));
        }
        if (p.pp() > 0) sb.append(String.format(Locale.ROOT, "  ·  %,d pp", Math.round(p.pp())));
        if (p.averageAccuracy() > 0) sb.append("  ·  ").append(Category.percent(p.averageAccuracy()));
        sb.append("  ·  ID ").append(p.id());
        return sb.toString();
    }

    /** Two lines: name and country (bold), then rank, pp, accuracy and id (dim). */
    private static final class PlayerRenderer extends JPanel implements ListCellRenderer<Player> {
        private final JLabel title = new JLabel();
        private final JLabel subtitle = new JLabel();

        PlayerRenderer() {
            super(new GridLayout(2, 1, 0, px(2)));
            setBorder(scaledBorder(GAP, SECTION - 4, GAP, SECTION - 4));
            title.setFont(title.getFont().deriveFont(Font.BOLD));
            add(title);
            add(subtitle);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends Player> l, Player p, int index,
                                                      boolean selected, boolean focus) {
            title.setText(p.name() + (p.country().isEmpty() ? "" : "  ·  " + p.country()));
            subtitle.setText(describe(p));
            setBackground(selected ? l.getSelectionBackground() : l.getBackground());
            title.setForeground(selected ? l.getSelectionForeground() : l.getForeground());
            subtitle.setForeground(selected ? l.getSelectionForeground() : dimColor());
            return this;
        }
    }
}
