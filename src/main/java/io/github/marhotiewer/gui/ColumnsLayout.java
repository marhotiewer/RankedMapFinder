package io.github.marhotiewer.gui;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.Dimension;
import java.awt.Insets;

import static io.github.marhotiewer.gui.Theme.px;

/**
 * Rows of cards on an exact column grid: every column is equally wide (the last takes the
 * leftover pixel), cards spanning several columns include the gaps between them, and each row
 * is as tall as its tallest card. Unlike GridBagLayout it never shifts the grid to centre
 * rounding leftovers, so the edges line up with the rest of the window to the pixel.
 */
final class ColumnsLayout implements java.awt.LayoutManager {
    private final int columns;
    private final int gap;
    private final java.util.List<java.util.List<Object[]>> rows = new java.util.ArrayList<>(); // {component, span}

    ColumnsLayout(int columns, int gap) {
        this.columns = columns;
        this.gap = gap;
    }

    /** Adds a row: span, component, span, component, ... (spans add up to the column count). */
    void row(JPanel parent, Object... spanAndComponent) {
        java.util.List<Object[]> row = new java.util.ArrayList<>();
        for (int i = 0; i < spanAndComponent.length; i += 2) {
            JComponent c = (JComponent) spanAndComponent[i + 1];
            row.add(new Object[]{c, spanAndComponent[i]});
            parent.add(c);
        }
        rows.add(row);
    }

    @Override
    public void addLayoutComponent(String name, java.awt.Component comp) {
    }

    @Override
    public void removeLayoutComponent(java.awt.Component comp) {
    }

    @Override
    public Dimension preferredLayoutSize(java.awt.Container parent) {
        Insets in = parent.getInsets();
        int h = 0;
        int w = 0;
        for (java.util.List<Object[]> row : rows) {
            int rowH = 0;
            int rowW = 0;
            for (Object[] cell : row) {
                Dimension d = ((JComponent) cell[0]).getPreferredSize();
                rowH = Math.max(rowH, d.height);
                rowW += d.width;
            }
            h += rowH;
            w = Math.max(w, rowW + gap * (row.size() - 1));
        }
        h += gap * Math.max(0, rows.size() - 1);
        return new Dimension(Math.min(w, px(600)) + in.left + in.right, h + in.top + in.bottom);
    }

    @Override
    public Dimension minimumLayoutSize(java.awt.Container parent) {
        return preferredLayoutSize(parent);
    }

    @Override
    public void layoutContainer(java.awt.Container parent) {
        Insets in = parent.getInsets();
        int width = parent.getWidth() - in.left - in.right;
        int colW = (width - gap * (columns - 1)) / columns;
        int y = in.top;
        for (java.util.List<Object[]> row : rows) {
            int rowH = 0;
            for (Object[] cell : row) rowH = Math.max(rowH, ((JComponent) cell[0]).getPreferredSize().height);
            int col = 0;
            for (Object[] cell : row) {
                int span = (Integer) cell[1];
                int x = in.left + col * (colW + gap);
                col += span;
                // the cell ending at the last column takes any leftover pixels, so the right edge is exact
                int right = col == columns ? in.left + width : in.left + col * (colW + gap) - gap;
                ((JComponent) cell[0]).setBounds(x, y, right - x, rowH);
            }
            y += rowH + gap;
        }
    }
}
