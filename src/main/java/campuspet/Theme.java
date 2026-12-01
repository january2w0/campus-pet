package campuspet;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.ui.FlatLineBorder;
import com.formdev.flatlaf.ui.FlatUIUtils;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.FontUIResource;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.io.IOException;
import java.util.Objects;

/** CampusPet의 색상, Pretendard 글꼴, 버튼과 공통 Swing 레이아웃을 정의한다. */
final class Theme {
    static final ImageIcon APP_LOGO = new ImageIcon(Theme.class.getResource("icons/campuspet-planner.png"));
    static final ImageIcon COMPACT_LOGO = new ImageIcon(Theme.class.getResource("icons/campuspet-face.png"));
    static final int COMPACT_LOGO_MAX = 64;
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
    private static boolean trackingInput;
    private static boolean keyboardNavigation;

    /** 실제 Tab 이동으로 받은 포커스를 다른 화면에서 복원된 포커스와 구분한다. */
    private static void trackInput() {
        if (trackingInput) return;
        trackingInput = true;
        KeyboardFocusManager manager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        manager.addKeyEventDispatcher(event -> {
            if (event.getID() == KeyEvent.KEY_PRESSED && event.getKeyCode() == KeyEvent.VK_TAB) {
                keyboardNavigation = true;
            }
            return false;
        });
        Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
            if (event.getID() == MouseEvent.MOUSE_PRESSED && keyboardNavigation) {
                keyboardNavigation = false;
                Component focused = manager.getFocusOwner();
                if (focused instanceof AbstractButton button) button.setFocusPainted(false);
                if (focused != null) focused.repaint();
            }
        }, AWTEvent.MOUSE_EVENT_MASK);
    }

    static boolean keyboardNavigation() { return keyboardNavigation; }
    static final Color GOLD = Color.decode("#975521");
    static final Color RED = Color.decode("#A13239");
    static final Color GREEN = Color.decode("#23664E");
    static final Cursor HAND = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR);
    static final Cursor TEXT = Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR);
    static final int MEDIUM = 500;
    private static Font regular;
    private static Font medium;
    private static Font semibold;

    /** UI 컴포넌트를 만들기 전에 FlatLaf 기본값과 앱 글꼴, 색상 및 간격을 설정한다. */
    static void setup() {
        trackInput();
        regular = loadFont("Regular", Font.PLAIN);
        medium = loadFont("Medium", Font.PLAIN);
        semibold = loadFont("SemiBold", Font.BOLD);
        GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(regular);
        GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(medium);
        GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(semibold);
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
        UIManager.put("Button.default.boldText", false);
        UIManager.put("ToggleButton.arc", RADIUS);
        UIManager.put("Component.accentColor", BLUE);
        // Interactive controls keep their border width when focus changes.
        UIManager.put("Component.focusWidth", 0);
        UIManager.put("Component.innerFocusWidth", 0f);
        UIManager.put("Component.focusedBorderColor", BLUE);
        UIManager.put("Button.focusedBackground", PALE_BLUE);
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
        return (weight == Font.BOLD ? semibold : weight == MEDIUM ? medium : regular).deriveFont((float) size);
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
        return button(name, icon, ButtonVariant.SECONDARY, action);
    }

    enum ButtonVariant {
        DEFAULT("#1758A8", "#FFFFFF", "#124D97", "#103E7D", false),
        SECONDARY("#EEF1F6", "#25334B", "#E4EAF3", "#DBE3EF", false),
        OUTLINE("#FFFFFF", "#25334B", "#F4F6FA", "#E8F1FF", true),
        GHOST("#00000000", "#25334B", "#EEF1F6", "#E5EDF8", false),
        DESTRUCTIVE("#FCEEEF", "#A13239", "#F8DFE2", "#F3D1D5", false);

        private final String style;
        private final String menuStyle;

        ButtonVariant(String background, String foreground, String hover, String pressed, boolean outlined) {
            style = """
                    background: %1$s; foreground: %2$s; hoverBackground: %3$s; pressedBackground: %4$s;
                    focusedBackground: %1$s;
                    default.background: %1$s; default.foreground: %2$s; default.hoverBackground: %3$s;
                    default.pressedBackground: %4$s; default.focusedBackground: %1$s;
                    borderWidth: %5$d; default.borderWidth: %5$d; focusWidth: 0; innerFocusWidth: 0;
                    borderColor: #D9E0EA; focusedBorderColor: #D9E0EA; hoverBorderColor: #D9E0EA; pressedBorderColor: #D9E0EA;
                    default.borderColor: #D9E0EA; default.focusedBorderColor: #D9E0EA;
                    default.hoverBorderColor: #D9E0EA; default.pressedBorderColor: #D9E0EA
                    """.formatted(background, foreground, hover, pressed, outlined ? 1 : 0);
            menuStyle = "foreground: %1$s; selectionForeground: %1$s; selectionBackground: %2$s; selectionArc: %3$d"
                    .formatted(foreground, hover, RADIUS);
        }
    }

    /** 버튼 종류에 따른 색과 테두리를 적용하고 클릭 시 요청된 화면 동작만 호출한다. */
    static JButton button(String name, Glyph icon, ButtonVariant variant, Runnable action) {
        JButton button = new JButton(name) {
            @Override protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                paintKeyboardFocus(this, graphics);
            }
        };
        keyboardFocusIndicator(button);
        button.setCursor(HAND);
        button.putClientProperty(FlatClientProperties.MINIMUM_HEIGHT, CONTROL);
        button.putClientProperty(FlatClientProperties.STYLE, variant.style);
        button.setFont(type(13, MEDIUM));
        button.setMargin(new Insets(5, 12, 5, 12));
        button.setIcon(icon);
        button.setIconTextGap(6);
        if (action != null) button.addActionListener(event -> action.run());
        return button;
    }

    /** 계정과 펫의 메뉴 항목에도 대시보드와 같은 버튼 색상 규칙을 적용한다. */
    static JMenuItem menuItem(String name, Glyph icon, ButtonVariant variant, Runnable action) {
        JMenuItem item = new JMenuItem(name, icon);
        item.putClientProperty(FlatClientProperties.STYLE, variant.menuStyle);
        item.setFont(type(13, MEDIUM));
        item.setIconTextGap(6);
        item.setDisabledIcon(icon);
        item.setCursor(HAND);
        item.addActionListener(event -> action.run());
        return item;
    }

    static JCheckBox checkBox(String text) {
        JCheckBox box = new JCheckBox(text) {
            @Override protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                paintKeyboardFocus(this, graphics);
            }
        };
        keyboardFocusIndicator(box);
        box.setCursor(HAND);
        box.setBorder(new EmptyBorder(3, 0, 5, 0));
        box.putClientProperty(FlatClientProperties.STYLE,
                "icon.focusWidth: 0; icon.borderWidth: 1; icon.selectedBorderWidth: 1; icon.disabledSelectedBorderWidth: 1");
        return box;
    }

    /** 키보드로 기본 탐색을 했을 때만 별도 표시를 그려 테두리 두께를 그대로 둔다. */
    private static void keyboardFocusIndicator(AbstractButton button) {
        button.setRequestFocusEnabled(false);
        button.setFocusPainted(false);
        button.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent event) {
                switch (event.getCause()) {
                    case TRAVERSAL, TRAVERSAL_FORWARD, TRAVERSAL_BACKWARD,
                            TRAVERSAL_UP, TRAVERSAL_DOWN -> button.setFocusPainted(keyboardNavigation);
                    default -> button.setFocusPainted(false);
                }
            }
            @Override public void focusLost(FocusEvent event) { button.setFocusPainted(false); }
        });
    }

    private static void paintKeyboardFocus(AbstractButton button, Graphics graphics) {
        if (!keyboardNavigation || !button.isFocusPainted() || !FlatUIUtils.isPermanentFocusOwner(button)) return;
        Graphics2D pen = (Graphics2D) graphics.create();
        pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        pen.setColor(button.getForeground());
        pen.fillRoundRect((button.getWidth() - 20) / 2, button.getHeight() - 6, 20, 2, 2, 2);
        pen.dispose();
    }

    static JToggleButton toggle(String name, Glyph icon, boolean selected) {
        JToggleButton button = new JToggleButton(name, icon, selected) {
            @Override protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                paintKeyboardFocus(this, graphics);
            }
        };
        keyboardFocusIndicator(button);
        return button;
    }

    static JButton primary(String name, Runnable action) {
        return primary(name, null, action);
    }

    static JButton primary(String name, Glyph icon, Runnable action) {
        return button(name, icon, ButtonVariant.DEFAULT, action);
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
        prose.setCursor(TEXT);
        return prose;
    }

    /** 과목명이 길어도 선택 상자가 화면을 밀어내지 않게 하고, 전체 이름을 툴팁으로 제공한다. */
    static void coursePicker(JComboBox<?> picker, int minWidth, int maxWidth) {
        var renderer = new DefaultListCellRenderer();
        renderer.putClientProperty("html.disable", true);
        picker.setRenderer(renderer);
        int width = Math.max(minWidth, Math.min(maxWidth, picker.getPreferredSize().width));
        picker.setMinimumSize(new Dimension(minWidth, CONTROL));
        picker.setPreferredSize(new Dimension(width, CONTROL));
        picker.setMaximumSize(new Dimension(maxWidth, CONTROL));
        picker.setCursor(HAND);
        picker.setToolTipText(Objects.toString(picker.getSelectedItem(), null));
        picker.addActionListener(event -> picker.setToolTipText(Objects.toString(picker.getSelectedItem(), null)));
    }

    static JButton iconButton(Glyph icon, String accessibleName, Runnable action) {
        JButton button = button("", icon, ButtonVariant.GHOST, action);
        button.setMargin(new Insets(5, 8, 5, 8));
        button.setToolTipText(accessibleName);
        button.getAccessibleContext().setAccessibleName(accessibleName);
        return button;
    }

    static void toggleStyle(JToggleButton button, Color background, boolean selected) {
        button.setCursor(HAND);
        button.putClientProperty(FlatClientProperties.STYLE,
                "background: " + hex(selected ? PALE_BLUE : background) + "; selectedBackground: " + hex(PALE_BLUE)
                        + "; selectedForeground: " + hex(BLUE) + "; borderWidth: 0; focusWidth: 0; innerFocusWidth: 0"
                        + "; hoverBackground: #E9EFF9; pressedBackground: #DDE8F9; minimumHeight: 36");
        button.setForeground(selected ? BLUE : MUTED);
        button.setFont(type(13, selected ? MEDIUM : Font.PLAIN));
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

    /** 왼쪽 요소는 남는 공간을 사용하고, 오른쪽 요소는 필요한 크기로 끝에 배치한다. */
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
        return surface(layout, inset, false);
    }

    static JPanel tableSurface() {
        return surface(new BorderLayout(), 1, true);
    }

    /** 카드 안쪽을 둥근 모양으로 잘라 표와 스크롤 영역이 하단 모서리를 덮지 않게 한다. */
    private static JPanel surface(LayoutManager layout, int inset, boolean table) {
        JPanel panel = new JPanel(layout) {
            @Override protected boolean isPaintingOrigin() { return table; }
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
                pen.clip(new RoundRectangle2D.Float(1, 1, getWidth() - 2, getHeight() - 2,
                        SURFACE_RADIUS - 2, SURFACE_RADIUS - 2));
                super.paintChildren(pen);
                pen.dispose();
            }
        };
        panel.setOpaque(false);
        panel.setBackground(SURFACE);
        panel.setBorder(new FlatLineBorder(new Insets(inset, inset, inset, inset), LINE, 1, SURFACE_RADIUS));
        return panel;
    }

    /** 관련 요약 수치를 같은 너비로 나누고 한 카드에서 읽을 수 있게 배치한다. */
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
        JLabel label = label(text, 12, MEDIUM, ink);
        label.setIcon(dot(ink));
        label.setIconTextGap(6);
        return label;
    }

    /** 학사 상태에 해당하는 경우만 배지 색상을 돌려줘 표에서 일반 셀과 구분한다. */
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
            setFont(type(12, MEDIUM));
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
            @Override public int getIconWidth() { return 5; }
            @Override public int getIconHeight() { return 5; }
            @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
                Graphics2D pen = (Graphics2D) graphics.create();
                pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                pen.setColor(ink);
                pen.fillOval(x, y, 5, 5);
                pen.dispose();
            }
        };
    }

    enum Glyph implements Icon {
        CALENDAR, ATTENDANCE, VIDEO, NOTICE, PET, EXIT, LEFT, RIGHT, ACCOUNT, REFRESH;

        @Override public int getIconWidth() { return 18; }
        @Override public int getIconHeight() { return 18; }

        @Override
        public void paintIcon(Component component, Graphics graphic, int x, int y) {
            Graphics2D pen = (Graphics2D) graphic.create(x, y, 18, 18);
            pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            pen.setColor(component.isEnabled() ? component.getForeground() : MUTED);
            pen.setStroke(new BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            pen.scale(0.75, 0.75);
            switch (this) {
                // Navigation silhouettes adapted from Lucide. See campuspet/icons/LICENSE.txt.
                case CALENDAR -> {
                    pen.drawRoundRect(3, 4, 18, 18, 4, 4);
                    pen.drawLine(3, 10, 21, 10);
                    pen.drawLine(8, 2, 8, 6);
                    pen.drawLine(16, 2, 16, 6);
                    for (int dot = 8; dot <= 16; dot += 4) {
                        pen.drawLine(dot, 14, dot, 14);
                        pen.drawLine(dot, 18, dot, 18);
                    }
                }
                case ATTENDANCE -> {
                    Path2D clipboard = new Path2D.Double();
                    clipboard.moveTo(16, 4);
                    clipboard.lineTo(18, 4);
                    clipboard.quadTo(20, 4, 20, 6);
                    clipboard.lineTo(20, 20);
                    clipboard.quadTo(20, 22, 18, 22);
                    clipboard.lineTo(6, 22);
                    clipboard.quadTo(4, 22, 4, 20);
                    clipboard.lineTo(4, 6);
                    clipboard.quadTo(4, 4, 6, 4);
                    clipboard.lineTo(8, 4);
                    pen.draw(clipboard);
                    pen.drawRoundRect(8, 2, 8, 4, 2, 2);
                    poly(pen, 9, 14, 11, 16, 15, 12);
                }
                case VIDEO -> {
                    pen.drawRoundRect(2, 6, 14, 12, 4, 4);
                    poly(pen, 16, 10.5, 22, 7, 22, 17, 16, 13);
                }
                case NOTICE -> {
                    Path2D page = new Path2D.Double();
                    page.moveTo(15, 2);
                    page.lineTo(6, 2);
                    page.quadTo(4, 2, 4, 4);
                    page.lineTo(4, 20);
                    page.quadTo(4, 22, 6, 22);
                    page.lineTo(18, 22);
                    page.quadTo(20, 22, 20, 20);
                    page.lineTo(20, 7);
                    page.closePath();
                    pen.draw(page);
                    poly(pen, 14, 2, 14, 8, 20, 8);
                    pen.drawLine(8, 9, 10, 9);
                    pen.drawLine(8, 13, 16, 13);
                    pen.drawLine(8, 17, 16, 17);
                }
                case PET -> {
                    pen.drawRoundRect(3, 3, 18, 18, 4, 4);
                    pen.drawOval(7, 7, 4, 4);
                    poly(pen, 6, 21, 16.5, 10.5, 21, 15);
                }
                case EXIT -> {
                    Path2D door = new Path2D.Double();
                    door.moveTo(9, 21);
                    door.lineTo(5, 21);
                    door.quadTo(3, 21, 3, 19);
                    door.lineTo(3, 5);
                    door.quadTo(3, 3, 5, 3);
                    door.lineTo(9, 3);
                    pen.draw(door);
                    poly(pen, 16, 17, 21, 12, 16, 7);
                    pen.drawLine(21, 12, 9, 12);
                }
                case LEFT -> poly(pen, 15, 18, 9, 12, 15, 6);
                case RIGHT -> poly(pen, 9, 18, 15, 12, 9, 6);
                case ACCOUNT -> {
                    pen.drawOval(7, 3, 10, 10);
                    pen.drawArc(4, 13, 16, 16, 0, 180);
                }
                case REFRESH -> {
                    pen.drawArc(3, 3, 18, 18, 22, 155);
                    pen.drawArc(3, 3, 18, 18, 202, 155);
                    poly(pen, 21, 3, 21, 9, 15, 9);
                    poly(pen, 3, 21, 3, 15, 9, 15);
                }
            }
            pen.dispose();
        }

        private static void poly(Graphics2D pen, double... points) {
            Path2D line = new Path2D.Double();
            line.moveTo(points[0], points[1]);
            for (int index = 2; index < points.length; index += 2) line.lineTo(points[index], points[index + 1]);
            pen.draw(line);
        }
    }

    static JScrollPane scroll(Component component) {
        JScrollPane scroll = new JScrollPane(component);
        if (component instanceof JTable table) {
            scroll.setColumnHeaderView(table.getTableHeader());
            scroll.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
        }
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setOpaque(false);
        scroll.setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        return scroll;
    }

    private Theme() {}
}
