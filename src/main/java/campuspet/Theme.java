package campuspet;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.ui.FlatLineBorder;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.FontUIResource;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.io.IOException;

final class Theme {
    static final int GUTTER = 16;
    static final int INSET = 16;
    static final int FRAME = 28;
    static final int CONTROL = 34;
    static final int RADIUS = 10;
    private static final int SURFACE_RADIUS = 14;
    static final int TABLE_INSET = 16;
    static final Color SURFACE = Color.WHITE;
    static final Color CANVAS = Color.decode("#F8F9FC");
    static final Color SIDEBAR = Color.decode("#F4F6FA");
    static final Color INK = Color.decode("#151D2C");
    static final Color MUTED = Color.decode("#566276");
    static final Color LINE = Color.decode("#E1E6EE");
    static final Color BLUE = Color.decode("#1758A8");
    static final Color PALE_BLUE = Color.decode("#E8F1FF");
    static final Color NAVY = Color.decode("#102544");
    static final Color GOLD = Color.decode("#975521");
    static final Color RED = Color.decode("#A13239");
    static final Color GREEN = Color.decode("#23664E");
    private static Font regular;
    private static Font semibold;

    static void setup() {
        regular = loadFont("Regular", Font.PLAIN);
        semibold = loadFont("SemiBold", Font.BOLD);
        FlatLightLaf.setup();
        FlatLaf.setUseNativeWindowDecorations(true);
        UIManager.put("defaultFont", new FontUIResource(type(13, Font.PLAIN)));
        UIManager.put("Component.arc", RADIUS);
        UIManager.put("Button.arc", RADIUS);
        UIManager.put("Button.minimumHeight", CONTROL);
        UIManager.put("Button.minimumWidth", 0);
        UIManager.put("Button.background", SURFACE);
        UIManager.put("Button.foreground", INK);
        UIManager.put("Button.hoverBackground", SIDEBAR);
        UIManager.put("Button.pressedBackground", PALE_BLUE);
        UIManager.put("Button.paintShadow", false);
        UIManager.put("Button.default.background", BLUE);
        UIManager.put("Button.default.foreground", Color.WHITE);
        UIManager.put("Button.default.borderColor", BLUE);
        UIManager.put("Button.default.focusedBackground", BLUE);
        UIManager.put("Button.default.hoverBackground", Color.decode("#124D97"));
        UIManager.put("Button.default.pressedBackground", NAVY);
        UIManager.put("Button.default.borderWidth", 1);
        UIManager.put("ToggleButton.arc", RADIUS);
        UIManager.put("Component.accentColor", BLUE);
        UIManager.put("Component.focusColor", Color.decode("#96BDEF"));
        UIManager.put("Component.focusWidth", 1);
        UIManager.put("Component.innerFocusWidth", 0.5f);
        UIManager.put("TextComponent.arc", RADIUS);
        UIManager.put("Panel.background", CANVAS);
        UIManager.put("OptionPane.background", SURFACE);
        UIManager.put("OptionPane.sameSizeButtons", false);
        UIManager.put("TextField.margin", new Insets(7, 10, 7, 10));
        UIManager.put("PasswordField.margin", new Insets(7, 10, 7, 10));
        UIManager.put("Label.foreground", INK);
        UIManager.put("Table.selectionBackground", PALE_BLUE);
        UIManager.put("Table.selectionForeground", INK);
        UIManager.put("TableHeader.background", CANVAS);
        UIManager.put("TableHeader.foreground", MUTED);
        UIManager.put("Button.borderColor", LINE);
        UIManager.put("Component.borderColor", LINE);
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("PopupMenu.border", new FlatLineBorder(new Insets(5, 5, 5, 5), LINE, 1, RADIUS));
        UIManager.put("PopupMenu.background", SURFACE);
        UIManager.put("MenuItem.margin", new Insets(8, 10, 8, 10));
        UIManager.put("MenuItem.selectionBackground", PALE_BLUE);
        UIManager.put("MenuItem.selectionForeground", BLUE);
        UIManager.put("CheckBoxMenuItem.margin", new Insets(8, 10, 8, 10));
        UIManager.put("CheckBoxMenuItem.selectionBackground", PALE_BLUE);
        UIManager.put("CheckBoxMenuItem.selectionForeground", BLUE);
        UIManager.put("FileChooser.lookInLabelText", "위치");
        UIManager.put("FileChooser.fileNameLabelText", "파일 이름");
        UIManager.put("FileChooser.filesOfTypeLabelText", "파일 형식");
        UIManager.put("OptionPane.okButtonText", "확인");
        UIManager.put("OptionPane.cancelButtonText", "취소");
        UIManager.put("OptionPane.yesButtonText", "예");
        UIManager.put("OptionPane.noButtonText", "아니요");
    }

    private static Font loadFont(String name, int fallbackStyle) {
        try (var file = Theme.class.getResourceAsStream("fonts/Pretendard-" + name + ".otf")) {
            if (file != null) return Font.createFont(Font.TRUETYPE_FONT, file);
        } catch (IOException | FontFormatException ignored) {
            // Keep Korean text readable if a font resource cannot be loaded.
        }
        return new Font("Malgun Gothic", fallbackStyle, 13);
    }

    static Font type(int size, int weight) {
        return (weight == Font.BOLD ? semibold : regular).deriveFont((float) size);
    }

    static JLabel label(String text, int size, int weight, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(type(size, weight));
        label.setForeground(color);
        return label;
    }

    static JButton button(String name, Runnable action) {
        return button(name, null, action);
    }

    static JButton button(String name, Glyph icon, Runnable action) {
        JButton button = new JButton(name);
        button.putClientProperty(FlatClientProperties.MINIMUM_HEIGHT, CONTROL);
        button.setFont(type(13, Font.BOLD));
        button.setMargin(new Insets(5, 12, 5, 12));
        button.setIcon(icon);
        button.setIconTextGap(6);
        button.addActionListener(event -> action.run());
        return button;
    }

    static JButton primary(String name, Runnable action) {
        return primary(name, null, action);
    }

    static JButton primary(String name, Glyph icon, Runnable action) {
        JButton button = button(name, icon, action);
        button.putClientProperty(FlatClientProperties.STYLE, """
                background: #1758A8; foreground: #FFFFFF; borderColor: #1758A8;
                hoverBackground: #124D97; pressedBackground: #103E7D;
                focusedBackground: #1758A8; disabledBackground: #E8EDF5
                """);
        button.setForeground(Color.WHITE);
        return button;
    }

    static JButton danger(String name, Runnable action) {
        JButton button = button(name, action);
        button.putClientProperty(FlatClientProperties.STYLE,
                "borderColor: #ECCDD1; hoverBackground: #F9E8EA; pressedBackground: #F5DADD");
        button.setForeground(RED);
        return button;
    }

    static JTextArea prose(String text, int rows, int columns) {
        JTextArea prose = new JTextArea(text, rows, columns);
        prose.setEditable(false);
        prose.setOpaque(false);
        prose.setBorder(BorderFactory.createEmptyBorder());
        prose.setFont(type(14, Font.PLAIN));
        prose.setForeground(INK);
        prose.setLineWrap(true);
        prose.setWrapStyleWord(true);
        prose.setCaretPosition(0);
        return prose;
    }

    static JButton iconButton(Glyph icon, String accessibleName, Runnable action) {
        JButton button = button("", icon, action);
        button.setMargin(new Insets(5, 8, 5, 8));
        button.setToolTipText(accessibleName);
        button.getAccessibleContext().setAccessibleName(accessibleName);
        return button;
    }

    static void toggleStyle(AbstractButton button, Color background, boolean selected) {
        button.putClientProperty(FlatClientProperties.STYLE,
                "background: " + hex(selected ? PALE_BLUE : background) + "; selectedBackground: " + hex(PALE_BLUE)
                        + "; selectedForeground: " + hex(BLUE) + "; borderColor: "
                        + hex(selected ? Color.decode("#C8DAF7") : background)
                        + "; hoverBackground: #E9EFF9; pressedBackground: #DDE8F9; minimumHeight: 36");
        button.setForeground(selected ? BLUE : MUTED);
        button.setFont(type(13, selected ? Font.BOLD : Font.PLAIN));
    }

    private static String hex(Color color) { return String.format("#%06X", color.getRGB() & 0xffffff); }

    static JPanel stack() {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        return panel;
    }

    static JPanel row(int gap, Component... entries) {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, gap, 0));
        panel.setOpaque(false);
        // FlowLayout adds a gap at both ends even when the row shares a panel edge.
        panel.setBorder(new EmptyBorder(0, -gap, 0, -gap));
        for (Component entry : entries) panel.add(entry);
        return panel;
    }

    static JPanel bar(Component leading, Component trailing) {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        GridBagConstraints column = new GridBagConstraints();
        column.anchor = GridBagConstraints.WEST;
        column.fill = GridBagConstraints.HORIZONTAL;
        column.weightx = 1;
        panel.add(leading, column);
        column.gridx = 1;
        column.anchor = GridBagConstraints.EAST;
        column.fill = GridBagConstraints.NONE;
        column.weightx = 0;
        column.insets = new Insets(0, GUTTER, 0, 0);
        panel.add(trailing, column);
        return panel;
    }

    static JPanel section(LayoutManager layout, int padding) {
        JPanel panel = new JPanel(layout);
        panel.setOpaque(false);
        panel.setBorder(new EmptyBorder(padding, padding, padding, padding));
        return panel;
    }

    static JPanel surface(LayoutManager layout, int inset) {
        JPanel panel = new JPanel(layout) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D pen = (Graphics2D) graphics.create();
                pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                pen.setColor(getBackground());
                pen.fillRoundRect(0, 0, getWidth(), getHeight(), SURFACE_RADIUS, SURFACE_RADIUS);
                pen.dispose();
                super.paintComponent(graphics);
            }

            @Override protected void paintChildren(Graphics graphics) {
                Graphics2D pen = (Graphics2D) graphics.create();
                pen.clip(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), SURFACE_RADIUS, SURFACE_RADIUS));
                super.paintChildren(pen);
                pen.dispose();
            }
        };
        panel.setOpaque(false);
        panel.setBackground(SURFACE);
        panel.setBorder(new FlatLineBorder(new Insets(inset, inset, inset, inset), LINE, 1, SURFACE_RADIUS));
        return panel;
    }

    static JPanel metricStrip(JPanel... metrics) {
        JPanel strip = surface(new GridLayout(1, metrics.length), 1);
        for (int index = 0; index < metrics.length; index++) {
            JPanel metric = metrics[index];
            metric.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 0, index < metrics.length - 1 ? 1 : 0, LINE),
                    new EmptyBorder(10, INSET, 10, INSET)));
            strip.add(metric);
        }
        return strip;
    }

    static JPanel metric(String title, String value, Color ink) {
        JPanel metric = section(new BorderLayout(0, 3), 0);
        metric.add(label(title, 12, Font.PLAIN, MUTED), BorderLayout.NORTH);
        metric.add(label(value, 24, Font.BOLD, ink), BorderLayout.CENTER);
        return metric;
    }

    static JLabel statusLabel(String text, Color ink) {
        JLabel label = label(text, 12, Font.BOLD, ink);
        label.setIcon(dot(ink));
        label.setIconTextGap(6);
        return label;
    }

    static Color statusColor(Object value) {
        if (value instanceof AcademicData.State state) {
            return switch (state) {
                case WATCHED, SUBMITTED -> GREEN;
                case WATCHING -> BLUE;
                case NOT_SUBMITTED -> GOLD;
                default -> MUTED;
            };
        }
        if (value instanceof AcademicData.Kind kind) {
            return switch (kind) {
                case EXAM -> GOLD;
                case ASSIGNMENT, VIDEO -> BLUE;
                case NOTICE -> MUTED;
            };
        }
        if (value instanceof AcademicData.Mark mark) {
            return switch (mark) {
                case PRESENT, EXCUSED -> GREEN;
                case ABSENT -> RED;
                case LATE, EARLY -> GOLD;
                case PENDING -> MUTED;
            };
        }
        return null;
    }

    static final class Badge extends JLabel {
        private Color tint;

        Badge() {
            setOpaque(false);
            setFont(type(12, Font.BOLD));
            setIconTextGap(5);
            setBorder(new EmptyBorder(4, 8, 4, 8));
        }

        void display(Object value) {
            Color ink = statusColor(value);
            setText(value.toString());
            setForeground(ink);
            setIcon(dot(ink));
            tint = new Color((ink.getRed() + 9 * 255) / 10, (ink.getGreen() + 9 * 255) / 10,
                    (ink.getBlue() + 9 * 255) / 10);
        }

        @Override protected void paintComponent(Graphics graphics) {
            if (tint != null) {
                Graphics2D pen = (Graphics2D) graphics.create();
                pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                pen.setColor(tint);
                pen.fillRoundRect(0, 0, getWidth(), getHeight(), 9, 9);
                pen.dispose();
            }
            super.paintComponent(graphics);
        }
    }

    static Icon dot(Color ink) {
        return new Icon() {
            @Override public int getIconWidth() { return 7; }
            @Override public int getIconHeight() { return 7; }
            @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
                Graphics2D pen = (Graphics2D) graphics.create();
                pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                pen.setColor(ink);
                pen.fillOval(x, y, 7, 7);
                pen.dispose();
            }
        };
    }

    enum Glyph implements Icon {
        CAMPUS, CALENDAR, ATTENDANCE, VIDEO, NOTICE, PET, EXIT, ADD, LEFT, RIGHT, NORTH_EAST, LINK;

        @Override public int getIconWidth() { return 18; }
        @Override public int getIconHeight() { return 18; }

        @Override
        public void paintIcon(Component component, Graphics graphic, int x, int y) {
            Graphics2D pen = (Graphics2D) graphic.create(x, y, 18, 18);
            pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            pen.setColor(component.getForeground());
            pen.setStroke(new BasicStroke(1.45f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            switch (this) {
                case CAMPUS -> {
                    pen.drawPolygon(new int[]{3, 3, 7, 11, 15, 15, 12, 6},
                            new int[]{11, 4, 7, 7, 4, 11, 15, 15}, 8);
                    pen.drawLine(6, 10, 6, 11);
                    pen.drawLine(12, 10, 12, 11);
                }
                case CALENDAR -> {
                    pen.drawRoundRect(2, 4, 14, 12, 3, 3);
                    pen.drawLine(2, 8, 16, 8);
                    pen.drawLine(6, 2, 6, 5);
                    pen.drawLine(12, 2, 12, 5);
                }
                case ATTENDANCE -> {
                    pen.drawRoundRect(3, 2, 12, 14, 3, 3);
                    pen.drawPolyline(new int[]{6, 8, 12}, new int[]{9, 11, 7}, 3);
                }
                case VIDEO -> {
                    pen.drawRoundRect(2, 4, 14, 10, 3, 3);
                    pen.drawPolygon(new int[]{8, 8, 12}, new int[]{7, 11, 9}, 3);
                }
                case NOTICE -> {
                    pen.drawRoundRect(3, 2, 12, 14, 3, 3);
                    pen.drawLine(6, 7, 12, 7);
                    pen.drawLine(6, 11, 10, 11);
                }
                case PET -> {
                    pen.drawRoundRect(2, 2, 14, 14, 3, 3);
                    pen.drawOval(5, 5, 2, 2);
                    pen.drawPolyline(new int[]{3, 8, 11, 13, 15}, new int[]{13, 9, 12, 10, 12}, 5);
                }
                case EXIT -> {
                    pen.drawPolyline(new int[]{9, 3, 3, 9}, new int[]{3, 3, 15, 15}, 4);
                    pen.drawLine(7, 9, 15, 9);
                    pen.drawPolyline(new int[]{12, 15, 12}, new int[]{6, 9, 12}, 3);
                }
                case ADD -> {
                    pen.drawLine(4, 9, 14, 9);
                    pen.drawLine(9, 4, 9, 14);
                }
                case LEFT -> pen.drawPolyline(new int[]{11, 7, 11}, new int[]{4, 9, 14}, 3);
                case RIGHT -> pen.drawPolyline(new int[]{7, 11, 7}, new int[]{4, 9, 14}, 3);
                case NORTH_EAST -> {
                    pen.drawLine(5, 13, 13, 5);
                    pen.drawPolyline(new int[]{7, 13, 13}, new int[]{5, 5, 11}, 3);
                }
                case LINK -> {
                    pen.drawRoundRect(2, 6, 8, 6, 5, 5);
                    pen.drawRoundRect(8, 6, 8, 6, 5, 5);
                }
            }
            pen.dispose();
        }
    }

    static JScrollPane scroll(Component component) {
        JScrollPane scroll = new JScrollPane(component);
        if (component instanceof JTable table) scroll.setColumnHeaderView(table.getTableHeader());
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setOpaque(false);
        scroll.setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        return scroll;
    }

    private Theme() {}
}
