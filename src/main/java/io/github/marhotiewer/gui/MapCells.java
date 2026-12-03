package io.github.marhotiewer.gui;

import io.github.marhotiewer.MapFinder;
import io.github.marhotiewer.RankedMap;

import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.table.TableCellRenderer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.function.Function;

import static io.github.marhotiewer.gui.Theme.px;

/** Table cells shared by the map tables of Maps, Rivals and the details dialog, so all look the same. */
@SuppressWarnings("serial") // Swing components are never serialized here
final class MapCells {

    private MapCells() {
    }

    /** Base renderer: paints the selection like the LaF, with our own content on top. */
    abstract static class PaintedCell extends JComponent implements TableCellRenderer {
        protected Object value;
        protected boolean selected;
        protected JTable table;
        protected int row;

        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean isSelected, boolean focus, int row, int col) {
            table = t;
            value = v;
            selected = isSelected;
            this.row = row;
            return this;
        }

        @Override
        protected final void paintComponent(Graphics g) {
            Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
            if (selected) {
                g2.setColor(table.getSelectionBackground());
                g2.fillRect(0, 0, getWidth(), getHeight());
            }
            paintCell(g2);
            g2.dispose();
        }

        protected Color fg() {
            return selected ? table.getSelectionForeground() : Theme.text();
        }

        protected Color dimFg() {
            return selected ? Theme.withAlpha(table.getSelectionForeground(), 190) : Theme.dim();
        }

        /** pp gained: green wherever it shows. */
        protected Color gainFg() {
            return selected ? fg() : Charts.good();
        }

        /**
         * One value in the look every table shares: plain and dimmed for secondary values, bold
         * otherwise, and bold green for a gain ("+12.3").
         */
        protected void value(Graphics2D g, String text, boolean dim) {
            boolean gain = !dim && text.startsWith("+");
            text(g, text, px(6), Theme.font(dim ? Font.PLAIN : Font.BOLD, -1), dim ? dimFg() : gain ? gainFg() : fg());
        }

        /** Draws one line of text vertically centered at x, ellipsized to the cell. */
        protected void text(Graphics2D g, String text, int x, Font font, Color color) {
            g.setFont(font);
            FontMetrics fm = g.getFontMetrics();
            g.setColor(color);
            g.drawString(Theme.ellipsize(text, fm, getWidth() - x - px(6)), x,
                    (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
        }

        abstract void paintCell(Graphics2D g);
    }

    /**
     * The map's cover, with a play button on the hovered or selected row; while the song's preview
     * plays, a stop button with its progress around it. The value is a {@link MapFinder.Pick} or a
     * {@link RankedMap}. Clicks are handled by {@link #installPreviews}.
     */
    static final class CoverRenderer extends PaintedCell {
        private final Ctx ctx;

        CoverRenderer(Ctx ctx) {
            this.ctx = ctx;
        }

        @Override
        void paintCell(Graphics2D g) {
            RankedMap m = map(value);
            int size = getHeight() - px(12);
            int x = px(10);
            int y = px(6);
            Widgets.paintCover(g, ctx.covers().thumbnail(m), m.hash(), x, y, size, px(10));
            boolean active = ctx.previews().isActive(m);
            boolean hover = Integer.valueOf(row).equals(table.getClientProperty(HOVER_ROW));
            if (!active && !hover && !selected) return;
            paintPlayButton(g, x + size / 2, y + size / 2, px(15), active,
                    active ? ctx.previews().progress() : -1, ctx.previews().status() == Previews.Status.LOADING);
        }
    }

    /**
     * A round play button (or stop button with a progress ring when active), centered at cx, cy.
     *
     * @param progress 0..1 to draw the ring, below 0 for none
     */
    static void paintPlayButton(Graphics2D g, int cx, int cy, int r, boolean active, double progress, boolean loading) {
        g.setColor(active ? Theme.accent() : new Color(0, 0, 0, 150));
        g.fillOval(cx - r, cy - r, 2 * r, 2 * r);
        if (active) {
            g.setColor(new Color(255, 255, 255, 70));
            g.setStroke(new java.awt.BasicStroke(px(2.5f)));
            g.drawOval(cx - r + px(2), cy - r + px(2), 2 * r - px(4), 2 * r - px(4));
            if (progress > 0 || loading) {
                g.setColor(Color.WHITE);
                int start = loading ? (int) ((System.currentTimeMillis() / 4) % 360) : 90;
                int extent = loading ? -90 : (int) Math.round(-360 * progress);
                g.drawArc(cx - r + px(2), cy - r + px(2), 2 * r - px(4), 2 * r - px(4), start, extent);
            }
        }
        int units = Math.max(12, Math.round(r * 0.95f / px(1f)));
        int icon = px(units);
        Icons.of(active ? Icons.Kind.STOP : Icons.Kind.PLAY, units, Color.WHITE)
                .paintIcon(null, g, cx - icon / 2 + (active ? 0 : px(1)), cy - icon / 2);
    }

    static final String HOVER_ROW = "rankedmapfinder.hoverRow";

    /**
     * Song previews in a map table: clicking the cover column plays or stops the row's preview,
     * Space does the same for the selected row, and the covers repaint as the preview plays.
     *
     * @param mapAt the map of a view row, or null
     */
    static void installPreviews(Ctx ctx, JTable table, int coverColumn, java.util.function.IntFunction<RankedMap> mapAt) {
        java.awt.event.MouseAdapter mouse = new java.awt.event.MouseAdapter() {
            @Override
            public void mouseMoved(java.awt.event.MouseEvent e) {
                hover(table, table.rowAtPoint(e.getPoint()));
                boolean onCover = table.columnAtPoint(e.getPoint()) == coverColumn && table.rowAtPoint(e.getPoint()) >= 0;
                table.setCursor(onCover ? java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR) : null);
            }

            @Override
            public void mouseExited(java.awt.event.MouseEvent e) {
                hover(table, -1);
            }

            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                if (javax.swing.SwingUtilities.isLeftMouseButton(e) && row >= 0
                        && table.columnAtPoint(e.getPoint()) == coverColumn && e.getClickCount() == 1) {
                    RankedMap m = mapAt.apply(row);
                    if (m != null) ctx.previews().toggle(m);
                }
            }
        };
        table.addMouseListener(mouse);
        table.addMouseMotionListener(mouse);
        table.registerKeyboardAction(e -> {
            int row = table.getSelectionModel().getLeadSelectionIndex();
            if (row < 0 || row >= table.getRowCount()) row = table.getSelectedRow();
            RankedMap m = row >= 0 ? mapAt.apply(row) : null;
            if (m != null) ctx.previews().toggle(m);
        }, javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_SPACE, 0), JComponent.WHEN_FOCUSED);

        // the progress ring moves while a preview plays; only the cover column is repainted
        ctx.previews().addListener(() -> {
            java.awt.Rectangle col = table.getCellRect(0, coverColumn, true);
            table.repaint(col.x, 0, col.width, table.getHeight());
        });
        javax.swing.Timer spinner = new javax.swing.Timer(40, e -> {
            if (ctx.previews().status() == Previews.Status.LOADING && table.isShowing()) {
                java.awt.Rectangle col = table.getCellRect(0, coverColumn, true);
                table.repaint(col.x, 0, col.width, table.getHeight());
            }
        });
        spinner.start();

        // with "play on select", moving through the list plays each song
        javax.swing.Timer onSelect = new javax.swing.Timer(250, e -> {
            if (table.getSelectedRowCount() != 1 || !table.isShowing()) return;
            RankedMap m = mapAt.apply(table.getSelectedRow());
            if (m != null && !ctx.previews().isActive(m)) ctx.previews().play(m);
        });
        onSelect.setRepeats(false);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && ctx.settings().previewOnSelect()) onSelect.restart();
        });
    }

    private static void hover(JTable table, int row) {
        Object old = table.getClientProperty(HOVER_ROW);
        Integer now = row >= 0 ? row : null;
        if (java.util.Objects.equals(old, now)) return;
        table.putClientProperty(HOVER_ROW, now);
        for (Object r : new Object[]{old, now}) {
            if (r instanceof Integer i && i < table.getRowCount()) table.repaint(table.getCellRect(i, 0, true).union(
                    table.getCellRect(i, table.getColumnCount() - 1, true)));
        }
    }

    /**
     * Song name (and sub name) in bold, artist and mapper below; a dimmed name when the map is
     * hidden, and a mark when it is queued.
     */
    static final class MapRenderer extends PaintedCell {
        private final Ctx ctx;
        private final boolean showQueued;

        MapRenderer(Ctx ctx) {
            this(ctx, true);
        }

        /** @param showQueued whether to mark queued maps (not on the queue itself) */
        MapRenderer(Ctx ctx, boolean showQueued) {
            this.ctx = ctx;
            this.showQueued = showQueued;
        }

        @Override
        void paintCell(Graphics2D g) {
            RankedMap m = map(value);
            boolean isHidden = ctx.state().isHidden(m.mapKey());
            boolean queued = showQueued && ctx.state().isQueued(m.mapKey());
            int x = px(4);
            int w = getWidth() - x - px(8);
            g.setFont(Theme.font(Font.BOLD, 0));
            FontMetrics fm = g.getFontMetrics();
            int lineH = fm.getHeight();
            g.setFont(Theme.font(Font.PLAIN, -1));
            int line2H = g.getFontMetrics().getHeight();
            int top = (getHeight() - lineH - line2H) / 2;

            g.setFont(Theme.font(Font.BOLD, 0));
            g.setColor(isHidden ? dimFg() : fg());
            g.drawString(Theme.ellipsize(m.fullName(), fm, w), x, top + fm.getAscent());
            g.setFont(Theme.font(Font.PLAIN, -1));
            fm = g.getFontMetrics();
            String second = (isHidden ? "Hidden  ·  " : "") + (m.artist().isEmpty() ? "" : m.artist() + "  ·  ")
                    + (m.mapper().isEmpty() ? "" : "mapped by " + m.mapper());
            int sx = x;
            if (queued) {
                String q = "Queued";
                Font f = Theme.font(Font.BOLD, -3);
                int qw = Widgets.Pill.width(q, getFontMetrics(f));
                int qh = px(16);
                Widgets.Pill.paint(g, q, Theme.accent(), sx, top + lineH + (line2H - qh) / 2, qw, qh, f);
                sx += qw + px(6);
                g.setFont(Theme.font(Font.PLAIN, -1));
            }
            g.setColor(dimFg());
            g.drawString(Theme.ellipsize(second.isEmpty() ? "–" : second, fm, w - (sx - x)), sx, top + lineH + fm.getAscent());
        }
    }

    /** The difficulty as a pill in the game's color, e.g. "Expert+" or "Expert OneSaber". */
    static final class DifficultyRenderer extends PaintedCell {
        @Override
        void paintCell(Graphics2D g) {
            RankedMap m = map(value);
            Color c = difficultyColor(m);
            Font f = Theme.font(Font.BOLD, -2);
            String label = m.difficultyLabel();
            int w = Math.min(Widgets.Pill.width(label, getFontMetrics(f)), getWidth() - px(8));
            int h = px(22);
            Widgets.Pill.paint(g, label, c, px(4), (getHeight() - h) / 2, w, h, f);
        }
    }

    /** Stars with a dot in the ranking's color. The value is a {@link MapFinder.Pick}. */
    static final class StarsRenderer extends PaintedCell {
        @Override
        void paintCell(Graphics2D g) {
            RankedMap m = map(value);
            int dot = px(8);
            g.setColor(Theme.platform(m.platform()));
            g.fillOval(px(4), (getHeight() - dot) / 2, dot, dot);
            text(g, Format.stars(m.stars()), px(4) + dot + px(6), Theme.font(Font.BOLD, -1), fg());
        }
    }

    /** The game's color of the map's difficulty. */
    static Color difficultyColor(RankedMap m) {
        return Theme.difficulty(m.difficulty() == 9 ? "ExpertPlus" : m.difficultyName());
    }

    static RankedMap map(Object value) {
        return value instanceof MapFinder.Pick p ? p.map() : (RankedMap) value;
    }

    /**
     * Hides columns, in the given order, while the columns' minimum widths do not fit the table's
     * viewport, and shows them again when there is room; the rest keep their order.
     */
    static void dropColumnsWhenNarrow(JTable table, int... modelColumnsInDropOrder) {
        javax.swing.table.TableColumnModel cm = table.getColumnModel();
        java.util.List<javax.swing.table.TableColumn> all = new java.util.ArrayList<>();
        for (int i = 0; i < cm.getColumnCount(); i++) all.add(cm.getColumn(i));
        Runnable fit = new Runnable() {
            private int lastWidth = -1;

            @Override
            public void run() {
                java.awt.Container parent = table.getParent();
                if (parent == null || parent.getWidth() <= 0 || parent.getWidth() == lastWidth) return;
                lastWidth = parent.getWidth();
                java.util.Set<Integer> hidden = new java.util.HashSet<>();
                int needed = all.stream().mapToInt(javax.swing.table.TableColumn::getMinWidth).sum();
                for (int drop : modelColumnsInDropOrder) {
                    if (needed <= parent.getWidth()) break;
                    hidden.add(drop);
                    needed -= all.get(drop).getMinWidth();
                }
                java.util.List<javax.swing.table.TableColumn> want = all.stream()
                        .filter(c -> !hidden.contains(c.getModelIndex())).toList();
                java.util.List<javax.swing.table.TableColumn> have = new java.util.ArrayList<>();
                for (int i = 0; i < cm.getColumnCount(); i++) have.add(cm.getColumn(i));
                if (have.equals(want)) return;
                for (javax.swing.table.TableColumn c : have) cm.removeColumn(c);
                for (javax.swing.table.TableColumn c : want) cm.addColumn(c);
            }
        };
        table.addHierarchyBoundsListener(new java.awt.event.HierarchyBoundsAdapter() {
            @Override
            public void ancestorResized(java.awt.event.HierarchyEvent e) {
                fit.run();
            }
        });
        table.addHierarchyListener(e -> fit.run());
    }
}
