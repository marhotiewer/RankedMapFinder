package io.github.marhotiewer.gui;

import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleFunction;
import java.util.function.Supplier;

import static io.github.marhotiewer.gui.Theme.px;

/**
 * What the graphs share: a value axis with round ticks, the grid and labels, hover tracking with
 * tooltips, clicks, and the text shown when there is nothing to draw. All drawn with Java2D in
 * the theme's colors, so they follow light and dark mode.
 */
final class Charts {

    private Charts() {
    }

    /** An axis from min to max in steps of step, all round numbers. */
    record Axis(double min, double max, double step) {

        /** An axis covering lo..hi with about {@code ticks} round steps (1, 2, 2.5 or 5 × 10ⁿ). */
        static Axis nice(double lo, double hi, int ticks) {
            if (!(hi > lo)) hi = lo + 1;
            double raw = (hi - lo) / Math.max(1, ticks);
            double mag = Math.pow(10, Math.floor(Math.log10(raw)));
            double step = mag;
            for (double m : new double[]{1, 2, 2.5, 5, 10}) {
                if (raw <= m * mag + 1e-12) {
                    step = m * mag;
                    break;
                }
            }
            return new Axis(Math.floor(lo / step + 1e-9) * step, Math.ceil(hi / step - 1e-9) * step, step);
        }

        /** Like {@link #nice} but for counts: whole steps only. */
        static Axis whole(double lo, double hi, int ticks) {
            Axis a = nice(lo, hi, ticks);
            if (a.step >= 1) return a;
            double min = Math.floor(lo);
            return new Axis(min, Math.max(min + 1, Math.ceil(hi)), 1);
        }

        /** Whether every tick times scale is a whole number (e.g. 0.95 × 100), for the label format. */
        boolean wholeAt(double scale) {
            for (double t : ticks()) if (Math.abs(t * scale - Math.rint(t * scale)) > 1e-6) return false;
            return true;
        }

        List<Double> ticks() {
            List<Double> t = new ArrayList<>();
            for (double v = min; v <= max + step * 1e-6; v += step) t.add(Math.round(v / step) * step);
            return t;
        }

        /** 0..1 along the axis. */
        double fraction(double v) {
            return max == min ? 0 : (v - min) / (max - min);
        }
    }

    /**
     * A chart with hoverable items: subclasses say which item is under the mouse, what its
     * tooltip is and what a click does, and paint with the hovered item highlighted.
     */
    abstract static class Chart extends JComponent {
        protected int hover = -1;

        Chart(int height) {
            setPreferredSize(new Dimension(px(400), px(height)));
            setToolTipText(""); // registers for tooltips; the text comes from tip()
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    int i = itemAt(e.getX(), e.getY());
                    setCursor(i >= 0 && clickable(i) ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
                    if (i != hover) {
                        hover = i;
                        repaint();
                    }
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    if (hover != -1) {
                        hover = -1;
                        repaint();
                    }
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    int i = itemAt(e.getX(), e.getY());
                    if (i >= 0 && clickable(i)) clicked(i);
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        /** The item at this point, or -1. */
        abstract int itemAt(int x, int y);

        /** The tooltip of an item (HTML allowed), or null. */
        String tip(int item) {
            return null;
        }

        boolean clickable(int item) {
            return false;
        }

        void clicked(int item) {
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            int i = itemAt(e.getX(), e.getY());
            return i < 0 ? null : tip(i);
        }

        @Override
        public java.awt.Point getToolTipLocation(MouseEvent e) {
            return new java.awt.Point(e.getX() + px(14), e.getY() + px(14));
        }

        @Override
        protected final void paintComponent(Graphics g) {
            Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
            g2.setFont(Theme.font(Font.PLAIN, -2));
            try {
                paintChart(g2);
            } finally {
                g2.dispose();
            }
        }

        abstract void paintChart(Graphics2D g);

        /** The text in the middle when there is nothing to show. */
        protected void empty(Graphics2D g, String text) {
            g.setFont(Theme.font(Font.PLAIN, 0));
            g.setColor(Theme.dim());
            Theme.drawCentered(g, text, 0, 0, getWidth(), getHeight());
        }

        /**
         * The plot area: room on the left for the widest value label and at the bottom for one
         * line of labels.
         */
        protected Rectangle plot(Graphics2D g, Axis y, DoubleFunction<String> label) {
            FontMetrics fm = g.getFontMetrics();
            int labelW = 0;
            for (double t : y.ticks()) labelW = Math.max(labelW, fm.stringWidth(label.apply(t)));
            int left = labelW + px(12);
            int top = fm.getAscent() / 2 + px(4);
            int bottom = getHeight() - fm.getHeight() - px(6);
            return new Rectangle(left, top, Math.max(1, getWidth() - left - px(4)), Math.max(1, bottom - top));
        }

        /** Horizontal gridlines with their labels; inverted puts the axis minimum at the top. */
        protected void grid(Graphics2D g, Rectangle plot, Axis y, DoubleFunction<String> label, boolean inverted) {
            FontMetrics fm = g.getFontMetrics();
            for (double t : y.ticks()) {
                int py = yOf(plot, y, t, inverted);
                g.setColor(Theme.withAlpha(Theme.border(), 160));
                g.drawLine(plot.x, py, plot.x + plot.width, py);
                g.setColor(Theme.dim());
                String s = label.apply(t);
                g.drawString(s, plot.x - px(8) - fm.stringWidth(s), py + fm.getAscent() / 2 - 1);
            }
        }

        protected static int yOf(Rectangle plot, Axis y, double v, boolean inverted) {
            double f = Math.max(0, Math.min(1, y.fraction(v)));
            return (int) Math.round(inverted ? plot.y + f * plot.height : plot.y + plot.height - f * plot.height);
        }

        protected static void dashed(Graphics2D g, int x1, int y1, int x2, int y2) {
            java.awt.Stroke old = g.getStroke();
            g.setStroke(new BasicStroke(px(1.5f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f,
                    new float[]{px(5f), px(4f)}, 0f));
            g.drawLine(x1, y1, x2, y2);
            g.setStroke(old);
        }
    }

    /** A legend entry: a small colored square and a label, for the right side of a card's title. */
    static JComponent legend(String text, Supplier<Color> color) {
        javax.swing.JLabel l = Widgets.small(text);
        l.setIcon(new javax.swing.Icon() {
            @Override
            public void paintIcon(java.awt.Component c, Graphics g, int x, int y) {
                Graphics2D g2 = Theme.smooth((Graphics2D) g.create());
                g2.setColor(color.get());
                g2.fillRoundRect(x, y, px(10), px(10), px(4), px(4));
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return px(10);
            }

            @Override
            public int getIconHeight() {
                return px(10);
            }
        });
        l.setIconTextGap(px(6));
        return l;
    }

    /** Green that reads well on the theme's cards. */
    static Color good() {
        return Theme.isDark() ? Theme.SUCCESS : Theme.mix(Theme.SUCCESS, Color.BLACK, 0.25);
    }

    /** Amber for "below what you usually do". */
    static Color weak() {
        return Theme.isDark() ? new Color(0xF59E0B) : new Color(0xB45309);
    }

    static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
