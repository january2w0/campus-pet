package campuspet;

import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

import static campuspet.Theme.*;

final class AppDialog extends JDialog {
    private static final int TITLE_HEIGHT = 48;
    static final int PADDING = 24;
    private final JPanel footer = section(new BorderLayout(12, 0), 0);
    private final int width;

    AppDialog(Component owner, String title, int width, JComponent content) {
        super(owner instanceof Window window ? window : SwingUtilities.getWindowAncestor(owner),
                title, ModalityType.DOCUMENT_MODAL);
        this.width = width;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(320, 180));
        JRootPane pane = getRootPane();
        pane.putClientProperty(FlatClientProperties.FULL_WINDOW_CONTENT, true);
        pane.putClientProperty(FlatClientProperties.TITLE_BAR_SHOW_TITLE, false);
        pane.putClientProperty(FlatClientProperties.TITLE_BAR_SHOW_ICON, false);
        pane.putClientProperty(FlatClientProperties.TITLE_BAR_BACKGROUND, SURFACE);
        pane.putClientProperty(FlatClientProperties.TITLE_BAR_FOREGROUND, MUTED);
        pane.putClientProperty(FlatClientProperties.TITLE_BAR_HEIGHT, TITLE_HEIGHT);
        pane.registerKeyboardAction(event -> dispose(), KeyStroke.getKeyStroke("ESCAPE"),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        JLabel caption = label(title, 14, Font.BOLD, INK);
        caption.putClientProperty(FlatClientProperties.COMPONENT_TITLE_BAR_CAPTION, true);
        JPanel space = section(new BorderLayout(), 0);
        space.putClientProperty(FlatClientProperties.FULL_WINDOW_CONTENT_BUTTONS_PLACEHOLDER, "win horizontal");
        JPanel header = bar(caption, space);
        header.setOpaque(true);
        header.setBackground(SURFACE);
        header.setPreferredSize(new Dimension(0, TITLE_HEIGHT));
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), new EmptyBorder(0, PADDING, 0, 0)));

        JPanel contentArea = new JPanel(new BorderLayout());
        contentArea.setBackground(SURFACE);
        contentArea.setBorder(new EmptyBorder(20, PADDING, 20, PADDING));
        contentArea.add(content);
        footer.setOpaque(true);
        footer.setBackground(CANVAS);
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, LINE), new EmptyBorder(12, PADDING, 12, PADDING)));

        JPanel window = new JPanel(new BorderLayout());
        window.add(header, BorderLayout.NORTH);
        window.add(contentArea, BorderLayout.CENTER);
        window.add(footer, BorderLayout.SOUTH);
        setContentPane(window);
    }

    void actions(JComponent leading, JButton defaultAction, JButton... trailing) {
        footer.add(leading, BorderLayout.CENTER);
        footer.add(row(8, trailing), BorderLayout.EAST);
        getRootPane().setDefaultButton(defaultAction);
    }

    JButton closeButton(String text) { return button(text, this::dispose); }

    void open(Component focus) {
        pack();
        GraphicsConfiguration screen = getGraphicsConfiguration();
        Rectangle bounds = screen.getBounds();
        Insets edges = Toolkit.getDefaultToolkit().getScreenInsets(screen);
        setSize(Math.min(width, bounds.width - edges.left - edges.right - 32),
                Math.min(getHeight(), bounds.height - edges.top - edges.bottom - 32));
        setLocationRelativeTo(getOwner());
        if (focus != null) SwingUtilities.invokeLater(focus::requestFocusInWindow);
        setVisible(true);
    }

    static void message(Component owner, String title, String text) {
        var popup = new AppDialog(owner, title, 420, prose(text, 2, 35));
        JButton close = popup.closeButton("확인");
        popup.actions(row(0), close, close);
        popup.open(close);
    }

    static boolean confirmDelete(Component owner, String title) {
        JTextArea description = prose("이 항목을 삭제할까요?\n" + title, 3, 36);
        var popup = new AppDialog(owner, "항목 삭제", 440, description);
        boolean[] confirmed = {false};
        JButton cancel = popup.closeButton("취소");
        JButton delete = danger("삭제", () -> {
            confirmed[0] = true;
            popup.dispose();
        });
        popup.actions(row(0), cancel, cancel, delete);
        popup.open(cancel);
        return confirmed[0];
    }
}
