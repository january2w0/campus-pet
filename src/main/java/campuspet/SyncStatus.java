package campuspet;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;

/** 작업 진행과 오류를 화면 한쪽에 잠시 표시하는 상태 메시지다. */
final class SyncStatus extends JLabel {
    private static final float BACKGROUND_OPACITY = 0.55f;
    private final JLayeredPane layer;
    private final Timer fade;
    private final Timer dismiss;
    private float opacity;
    private boolean showing;

    SyncStatus(JLayeredPane layer) {
        this.layer = layer;
        setFont(Theme.type(12, Font.PLAIN));
        setForeground(Color.WHITE);
        setBorder(new EmptyBorder(5, 10, 5, 10));
        setVisible(false);
        // 표시 상태와 메시지 수명을 별도 타이머로 관리해, 새 작업이 오면 기존 자동 숨김을 취소할 수 있다.
        fade = new Timer(16, event -> advance());
        dismiss = new Timer(4_000, event -> clear());
        dismiss.setRepeats(false);
        layer.add(this, JLayeredPane.PALETTE_LAYER);
        layer.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent event) { position(); }
        });
    }

    /** 임시 메시지만 자동으로 숨긴다. 진행 중인 메시지는 작업 결과가 올 때까지 유지한다. */
    void display(String message, boolean temporary) {
        if (message.isBlank()) { clear(); return; }
        dismiss.stop();
        setText(message);
        position();
        setVisible(true);
        showing = true;
        if (opacity < 1f) fade.start();
        if (temporary) dismiss.restart();
    }

    void clear() {
        dismiss.stop();
        showing = false;
        if (isVisible()) fade.start();
    }

    /** 창 크기가 바뀌어도 메시지를 오른쪽 아래에 붙이고 창 밖으로 넘치지 않게 한다. */
    private void position() {
        Dimension size = getPreferredSize();
        int width = Math.min(size.width, layer.getWidth());
        setBounds(layer.getWidth() - width, Math.max(0, layer.getHeight() - size.height), width, size.height);
    }

    /** 목표 투명도에 도달하면 타이머를 멈춰 표시가 끝난 뒤 불필요한 재그리기를 하지 않는다. */
    private void advance() {
        opacity = showing ? Math.min(1f, opacity + 0.09f) : Math.max(0f, opacity - 0.07f);
        if (opacity == 0f || opacity == 1f) {
            fade.stop();
            if (!showing) setVisible(false);
        }
        repaint();
    }

    // 메시지가 화면을 덮더라도 아래 컴포넌트의 마우스 이벤트를 가로채지 않는다.
    @Override public boolean contains(int x, int y) { return false; }

    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D pen = (Graphics2D) graphics.create();
        pen.setComposite(AlphaComposite.SrcOver.derive(opacity * BACKGROUND_OPACITY));
        pen.setColor(Color.BLACK);
        pen.fillRect(0, 0, getWidth(), getHeight());
        pen.setComposite(AlphaComposite.SrcOver.derive(opacity));
        super.paintComponent(pen);
        pen.dispose();
    }
}
