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

    /** The map's cover. The value is a {@link MapFinder.Pick} or a {@link RankedMap}. */
    static final class CoverRenderer extends PaintedCell {
        private final CoverCache covers;

        CoverRenderer(CoverCache covers) {
            this.covers = covers;
        }

        @Override
        void paintCell(Graphics2D g) {
            RankedMap m = map(value);
            int size = getHeight() - px(12);
            Widgets.paintCover(g, covers.thumbnail(m), m.hash(), px(10), px(6), size, px(10));
        }
    }

    /** Song name (and sub name) in bold, artist and mapper below; a dimmed name when the map is hidden. */
    static final class MapRenderer extends PaintedCell {
        private final Function<RankedMap, Boolean> hidden;

        MapRenderer(Function<RankedMap, Boolean> hidden) {
            this.hidden = hidden;
        }

        @Override
        void paintCell(Graphics2D g) {
            RankedMap m = map(value);
            boolean isHidden = hidden.apply(m);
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
            g.setColor(dimFg());
            String second = (isHidden ? "Hidden  ·  " : "") + (m.artist().isEmpty() ? "" : m.artist() + "  ·  ")
                    + (m.mapper().isEmpty() ? "" : "mapped by " + m.mapper());
            g.drawString(Theme.ellipsize(second.isEmpty() ? "–" : second, fm, w), x, top + lineH + fm.getAscent());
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
}
