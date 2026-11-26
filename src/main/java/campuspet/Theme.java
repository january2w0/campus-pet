package campuspet;

import com.formdev.flatlaf.FlatLightLaf;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

final class Theme {
    static final Color CANVAS = Color.decode("#F2F5F1");
    static final Color CARD = Color.WHITE;
    static final Color INK = Color.decode("#182E28");
    static final Color MUTED = Color.decode("#557068");
    static final Color LINE = Color.decode("#DAE5DE");
    static final Color GREEN = Color.decode("#14684F");
    static final Color MINT = Color.decode("#DEF1E6");
    static final Color DARK = Color.decode("#153B31");
    static final Color LIGHT_INK = Color.decode("#D5E8DF");
    static final Color GOLD = Color.decode("#975521");
    static final Color CREAM = Color.decode("#FBEEE0");
    static final Color RED = Color.decode("#A13239");
    static final Color BLUSH = Color.decode("#FBE9EB");

    static void setup() {
        FlatLightLaf.setup();
        UIManager.put("defaultFont", new Font("Malgun Gothic", Font.PLAIN, 13));
        UIManager.put("Component.arc", 10);
        UIManager.put("Button.arc", 12);
        UIManager.put("Component.accentColor", GREEN);
        UIManager.put("TextComponent.arc", 8);
        UIManager.put("Panel.background", CANVAS);
        UIManager.put("Label.foreground", INK);
        UIManager.put("Table.selectionBackground", MINT);
        UIManager.put("Table.selectionForeground", INK);
        UIManager.put("TableHeader.background", CANVAS);
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("OptionPane.okButtonText", "확인");
        UIManager.put("OptionPane.cancelButtonText", "취소");
        UIManager.put("OptionPane.yesButtonText", "예");
        UIManager.put("OptionPane.noButtonText", "아니요");
    }

    static JLabel label(String text, int size, int weight, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(weight, (float) size));
        label.setForeground(color);
        return label;
    }

    static JButton button(String name, Runnable action) {
        JButton button = new JButton(name);
        button.putClientProperty("JButton.buttonType", "roundRect");
        button.setMargin(new Insets(7, 13, 7, 13));
        button.addActionListener(event -> action.run());
        return button;
    }

    static JButton primary(String name, Runnable action) {
        JButton button = button(name, action);
        button.setBackground(GREEN);
        button.setForeground(Color.WHITE);
        return button;
    }

    static JPanel stack() {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        return panel;
    }

    static JPanel row(int gap, Component... entries) {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, gap, 0));
        panel.setOpaque(false);
        for (Component entry : entries) panel.add(entry);
        return panel;
    }

    static JPanel card(LayoutManager layout, int padding) {
        JPanel panel = new JPanel(layout) {
            @Override
            protected void paintComponent(Graphics graphic) {
                Graphics2D pen = (Graphics2D) graphic.create();
                pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                pen.setColor(getBackground());
                pen.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 22, 22);
                pen.setColor(LINE);
                pen.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 22, 22);
                pen.dispose();
                super.paintComponent(graphic);
            }
        };
        panel.setOpaque(false);
        panel.setBackground(CARD);
        panel.setBorder(new EmptyBorder(padding, padding, padding, padding));
        return panel;
    }

    static JLabel pill(String text, Color ink, Color background) {
        JLabel label = label(text, 11, Font.BOLD, ink);
        label.setOpaque(true);
        label.setBackground(background);
        label.setBorder(new EmptyBorder(4, 8, 4, 8));
        return label;
    }

    static JScrollPane scroll(Component component) {
        JScrollPane scroll = new JScrollPane(component);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setOpaque(false);
        scroll.setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        return scroll;
    }

    private Theme() {}
}
