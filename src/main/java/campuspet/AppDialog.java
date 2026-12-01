package campuspet;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

import static campuspet.Theme.*;

/** 폼, 게시물 상세, 확인 창에 공통 여백과 하단 버튼 배치를 제공한다. */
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
        // 문서 모달 창은 소유 창의 입력을 막는다. Escape로도 닫을 수 있다.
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

    /** 하단 왼쪽에는 보조 요소를, 오른쪽에는 동작 버튼을 둔다. 기본 버튼은 Enter와 연결된다. */
    void actions(JComponent leading, JButton defaultAction, JButton... extraActions) {
        if (leading != null) footer.add(leading, BorderLayout.CENTER);
        JPanel buttons = row(8, defaultAction);
        for (JButton extra : extraActions) buttons.add(extra);
        footer.add(buttons, BorderLayout.EAST);
        getRootPane().setDefaultButton(defaultAction);
    }

    JButton closeButton(String text) { return button(text, this::dispose); }

    void open() { open(getRootPane().getDefaultButton()); }

    /** 현재 모니터의 작업표시줄을 제외한 영역에 맞추고, 열린 뒤 지정 입력으로 포커스를 이동한다. */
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
