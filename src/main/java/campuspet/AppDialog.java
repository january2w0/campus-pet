package campuspet;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

import static campuspet.Theme.*;

final class AppDialog extends JDialog {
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
        pane.registerKeyboardAction(event -> dispose(), KeyStroke.getKeyStroke("ESCAPE"),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        JPanel contentArea = new JPanel(new BorderLayout());
        contentArea.setBackground(SURFACE);
        contentArea.setBorder(new EmptyBorder(16, PADDING, 16, PADDING));
        contentArea.add(content);
        footer.setOpaque(true);
        footer.setBackground(CANVAS);
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, LINE), new EmptyBorder(12, PADDING, 12, PADDING)));

        JPanel window = new JPanel(new BorderLayout());
        window.add(contentArea, BorderLayout.CENTER);
        window.add(footer, BorderLayout.SOUTH);
        setContentPane(window);
    }

    void actions(JComponent leading, JButton defaultAction, JButton... extraActions) {
        if (leading != null) footer.add(leading, BorderLayout.CENTER);
        JPanel buttons = row(8, defaultAction);
        for (JButton extra : extraActions) buttons.add(extra);
        footer.add(buttons, BorderLayout.EAST);
        getRootPane().setDefaultButton(defaultAction);
    }

    JButton closeButton(String text) { return button(text, this::dispose); }

    void open() { open(getRootPane().getDefaultButton()); }

    void open(JComponent initialFocus) {
        pack();
        GraphicsConfiguration screen = getGraphicsConfiguration();
        Rectangle bounds = screen.getBounds();
        Insets edges = Toolkit.getDefaultToolkit().getScreenInsets(screen);
        setSize(Math.min(width, bounds.width - edges.left - edges.right - 32),
                Math.min(getHeight(), bounds.height - edges.top - edges.bottom - 32));
        setLocationRelativeTo(getOwner());
        if (initialFocus != null) SwingUtilities.invokeLater(initialFocus::requestFocusInWindow);
        setVisible(true);
    }

    static void message(Component owner, String title, String text) {
        var popup = new AppDialog(owner, title, 420, prose(text, 2, 35));
        JButton close = popup.closeButton("확인");
        popup.actions(null, close);
        popup.open();
    }

}
