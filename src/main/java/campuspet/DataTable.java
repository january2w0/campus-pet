package campuspet;

import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

import static campuspet.Theme.*;

final class DataTable extends JTable {
    record Progress(Integer percent) {}

    private static final Border CELL_PADDING = new EmptyBorder(0, TABLE_INSET, 0, TABLE_INSET);
    private static final Border SELECTED_LEAD = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 2, 0, 0, BLUE), new EmptyBorder(0, TABLE_INSET - 2, 0, TABLE_INSET));
    private int hoverRow = -1;

    DataTable(String[] columns, List<Object[]> rows) {
        super(new DefaultTableModel(rows.toArray(Object[][]::new), columns) {
            @Override public boolean isCellEditable(int row, int column) { return false; }
        });
        setBackground(SURFACE);
        setForeground(INK);
        setFont(type(13, Font.PLAIN));
        setRowHeight(42);
        setFillsViewportHeight(true);
        setShowVerticalLines(false);
        setShowHorizontalLines(true);
        setGridColor(LINE);
        setIntercellSpacing(new Dimension(0, 1));
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        getTableHeader().setReorderingAllowed(false);
        getTableHeader().setPreferredSize(new Dimension(0, 36));
        JLabel heading = label("", 12, Font.BOLD, MUTED);
        heading.setOpaque(true);
        heading.setBackground(CANVAS);
        heading.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), CELL_PADDING));
        getTableHeader().setDefaultRenderer((table, value, selected, focused, row, column) -> {
            heading.setText(value.toString());
            return heading;
        });
        setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            private final ProgressCell progressCell = new ProgressCell();
            private final Badge badge = new Badge();
            private final JPanel badgeCell = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 8));

            {
                badgeCell.setBorder(CELL_PADDING);
                badgeCell.add(badge);
            }

            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                            boolean focused, int row, int column) {
                super.getTableCellRendererComponent(table, value, selected, focused, row, column);
                Color background = selected ? PALE_BLUE : row == hoverRow ? CANVAS : SURFACE;
                if (value instanceof Progress progress) return progressCell.render(progress.percent(), background);
                if (statusColor(value) != null) {
                    badge.display(value);
                    badgeCell.setBackground(background);
                    return badgeCell;
                }
                putClientProperty("html.disable", true);
                setToolTipText(value == null ? null : value.toString());
                setFont(column == 0 ? type(14, Font.BOLD) : type(13, Font.PLAIN));
                setForeground(column == 0 ? INK : MUTED);
                setBackground(background);
                setBorder(column == 0 && selected ? SELECTED_LEAD : CELL_PADDING);
                return this;
            }
        });
        MouseAdapter hover = new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent event) { highlight(rowAtPoint(event.getPoint())); }
            @Override public void mouseExited(MouseEvent event) { highlight(-1); }
        };
        addMouseListener(hover);
        addMouseMotionListener(hover);
    }

    private void highlight(int row) {
        if (hoverRow == row) return;
        hoverRow = row;
        repaint();
    }

    private static final class ProgressCell extends JPanel {
        private final JLabel amount = label("", 12, Font.PLAIN, MUTED);
        private final JPanel track;
        private Integer percent;

        ProgressCell() {
            super(new BorderLayout(8, 0));
            setBorder(CELL_PADDING);
            amount.setHorizontalAlignment(SwingConstants.RIGHT);
            amount.setPreferredSize(new Dimension(32, amount.getPreferredSize().height));
            track = new JPanel() {
                @Override
                protected void paintComponent(Graphics graphics) {
                    Graphics2D pen = (Graphics2D) graphics.create();
                    pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    int y = (getHeight() - 4) / 2;
                    pen.setColor(LINE);
                    pen.fillRoundRect(0, y, getWidth(), 4, 4, 4);
                    pen.setColor(BLUE);
                    if (percent != null) pen.fillRoundRect(0, y, getWidth() * percent / 100, 4, 4, 4);
                    pen.dispose();
                }
            };
            track.setOpaque(false);
            add(track, BorderLayout.CENTER);
            add(amount, BorderLayout.EAST);
        }

        Component render(Integer value, Color background) {
            percent = value;
            setBackground(background);
            track.setVisible(value != null);
            amount.setText(value == null ? "—" : value + "%");
            return this;
        }
    }
}
