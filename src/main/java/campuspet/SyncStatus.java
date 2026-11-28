package campuspet;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;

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
        fade = new Timer(16, event -> advance());
        dismiss = new Timer(4_000, event -> clear());
        dismiss.setRepeats(false);
        layer.add(this, JLayeredPane.PALETTE_LAYER);
        layer.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent event) { position(); }
        });
    }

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

    private void position() {
        Dimension size = getPreferredSize();
        int width = Math.min(size.width, layer.getWidth());
        setBounds(layer.getWidth() - width, Math.max(0, layer.getHeight() - size.height), width, size.height);
    }

    private void advance() {
        opacity = showing ? Math.min(1f, opacity + 0.09f) : Math.max(0f, opacity - 0.07f);
        if (opacity == 0f || opacity == 1f) {
            fade.stop();
            if (!showing) setVisible(false);
        }
        repaint();
    }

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
