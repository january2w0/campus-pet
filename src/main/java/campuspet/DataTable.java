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
import java.util.function.IntConsumer;

import static campuspet.Theme.*;

final class DataTable extends JTable {
    record Progress(Integer percent) {}

    private static final Border CELL_PADDING = new EmptyBorder(0, TABLE_INSET, 0, TABLE_INSET);
    private static final Border KEYBOARD_FOCUS = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, BLUE), new EmptyBorder(0, TABLE_INSET, 0, TABLE_INSET));
    private final Font titleFont = type(13, MEDIUM);
    private final int titleColumn;
    private int hoverRow = -1;
    private int linkRow = -1;

    DataTable(String[] columns, List<Object[]> rows) {
        this(columns, rows, 0, null);
    }

    DataTable(String[] columns, List<Object[]> rows, int titleColumn, IntConsumer open) {
        super(new DefaultTableModel(rows.toArray(Object[][]::new), columns) {
            @Override public boolean isCellEditable(int row, int column) { return false; }
        });
        this.titleColumn = titleColumn;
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
        JLabel heading = label("", 12, MEDIUM, MUTED);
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
                putClientProperty("html.disable", true);
                badgeCell.setBorder(CELL_PADDING);
                badgeCell.add(badge);
            }

            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                            boolean focused, int row, int column) {
                Color background = row == hoverRow ? CANVAS : SURFACE;
                if (value instanceof Progress progress) return progressCell.render(progress.percent(), background);
                if (statusColor(value) != null) {
                    badge.display(value);
                    badgeCell.setBackground(background);
                    return badgeCell;
                }
                setText(value == null ? "" : value.toString());
                setFont(column == titleColumn ? titleFont : table.getFont());
                setForeground(column == titleColumn ? row == linkRow ? BLUE : INK : MUTED);
                setBackground(background);
                setBorder(column == titleColumn && focused && keyboardNavigation() ? KEYBOARD_FOCUS : CELL_PADDING);
                return this;
            }
        });
        MouseAdapter hover = new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent event) {
                Point point = event.getPoint();
                highlight(rowAtPoint(point), open == null ? -1 : titleAt(point));
            }
            @Override public void mouseExited(MouseEvent event) { highlight(-1, -1); }
            @Override public void mouseClicked(MouseEvent event) {
                if (open != null && SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 1) {
                    int row = titleAt(event.getPoint());
                    if (row >= 0) open.accept(row);
                }
            }
        };
        addMouseListener(hover);
        addMouseMotionListener(hover);
        if (open != null) {
            getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "showDetails");
            getActionMap().put("showDetails", new AbstractAction() {
                @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                    int row = getSelectedRow();
                    if (row >= 0) open.accept(row);
                }
            });
        }
    }

    private void highlight(int row, int title) {
        if (hoverRow == row && linkRow == title) return;
        int previous = hoverRow;
        hoverRow = row;
        linkRow = title;
        setCursor(title < 0 ? Cursor.getDefaultCursor() : HAND);
        if (previous >= 0 && previous != row) repaintRow(previous);
        if (row >= 0) repaintRow(row);
    }

    private void repaintRow(int row) {
        repaint(0, getCellRect(row, 0, true).y, getWidth(), getRowHeight(row));
    }

    @Override public String getToolTipText(MouseEvent event) {
        Point point = event.getPoint();
        int row = rowAtPoint(point);
        int column = columnAtPoint(point);
        if (row < 0 || column < 0) return null;
        Object value = getValueAt(row, column);
        if (value instanceof Progress progress) return progress.percent() == null ? "진도 확인 필요" : null;
        return value == null || statusColor(value) != null ? null : value.toString();
    }

    private int titleAt(Point point) {
        int row = rowAtPoint(point);
        if (row < 0 || columnAtPoint(point) != titleColumn) return -1;
        Rectangle cell = getCellRect(row, titleColumn, false);
        FontMetrics font = getFontMetrics(titleFont);
        int width = Math.min(cell.width - TABLE_INSET * 2, font.stringWidth(getValueAt(row, titleColumn).toString()));
        int height = font.getHeight();
        Rectangle title = new Rectangle(cell.x + TABLE_INSET, cell.y + (cell.height - height) / 2, width, height);
        return title.contains(point) ? row : -1;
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
