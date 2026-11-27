package campuspet;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;

final class PetWindow extends JWindow {
    static final int MIN_SIZE = 48;
    static final int DEFAULT_SIZE = 82;
    static final int MAX_SIZE = 240;
    private final JComponent face;
    private BufferedImage photo;
    private int dueCount;

    PetWindow(CampusPet app) {
        setAutoRequestFocus(false);
        setFocusableWindowState(false);
        setSize(DEFAULT_SIZE, DEFAULT_SIZE);
        GraphicsDevice device = getGraphicsConfiguration().getDevice();
        if (device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT)) {
            setBackground(new Color(0, 0, 0, 0));
        }

        face = new JComponent() {
            @Override
            protected void paintComponent(Graphics graphic) {
                Graphics2D pen = (Graphics2D) graphic.create();
                pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                pen.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                int size = getWidth();
                drawAvatar(pen, photo, 3, 3, size - 6);
                if (dueCount > 0) {
                    int badge = Math.min(26, Math.max(17, size / 4));
                    int offset = Math.max(3, size / 12);
                    int x = size - badge - offset;
                    pen.setColor(Theme.RED);
                    pen.fillOval(x, offset, badge, badge);
                    pen.setColor(Color.WHITE);
                    pen.setFont(new Font("Dialog", Font.BOLD, badge / 2));
                    String count = dueCount > 9 ? "9+" : Integer.toString(dueCount);
                    FontMetrics metrics = pen.getFontMetrics();
                    pen.drawString(count, x + (badge - metrics.stringWidth(count)) / 2,
                            offset + (badge - metrics.getHeight()) / 2 + metrics.getAscent());
                }
                pen.dispose();
            }
        };
        face.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        face.setToolTipText("캠퍼스 펫 열기 · 드래그로 이동");
        setContentPane(face);

        MouseAdapter dragging = mouseActions(app);
        face.addMouseListener(dragging);
        face.addMouseMotionListener(dragging);
    }

    private MouseAdapter mouseActions(CampusPet app) {
        return new MouseAdapter() {
            private Point start;
            private Point origin;
            private boolean moved;

            @Override
            public void mousePressed(MouseEvent event) {
                if (event.isPopupTrigger()) popup(event, app);
                if (!SwingUtilities.isLeftMouseButton(event)) return;
                start = event.getLocationOnScreen();
                origin = getLocation();
                moved = false;
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                if (start == null) return;
                Point pointer = event.getLocationOnScreen();
                int dx = pointer.x - start.x;
                int dy = pointer.y - start.y;
                if (Math.abs(dx) + Math.abs(dy) < 5 && !moved) return;
                moved = true;
                setLocation(origin.x + dx, origin.y + dy);
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                if (event.isPopupTrigger()) popup(event, app);
                if (start == null) return;
                start = null;
                if (moved) {
                    place(getX(), getY());
                    app.movePet(getLocation());
                } else {
                    app.toggleDashboard();
                }
            }
        };
    }

    private void popup(MouseEvent event, CampusPet app) {
        JPopupMenu menu = new JPopupMenu();
        if (app.hasSchoolSession()) {
            JMenuItem settings = new JMenuItem("펫 설정", Theme.Glyph.PET);
            settings.addActionListener(ignored -> app.openPetSettings());
            menu.add(settings);
        }
        JMenuItem hide = new JMenuItem("펫 숨기기");
        hide.addActionListener(ignored -> app.setPetVisible(false));
        menu.add(hide);
        menu.addSeparator();
        JMenuItem exit = new JMenuItem("앱 종료", Theme.Glyph.EXIT);
        exit.addActionListener(ignored -> app.exit());
        menu.add(exit);
        menu.show(face, event.getX(), event.getY());
    }

    void setPhoto(BufferedImage image) {
        photo = image;
        updateShape();
        face.repaint();
    }

    BufferedImage photo() { return photo; }

    void resizeTo(int size) {
        size = Math.max(MIN_SIZE, Math.min(MAX_SIZE, size));
        Rectangle previous = getBounds();
        Point next = centeredLocation(previous, size);
        GraphicsConfiguration screen = screenAt(previous.x + previous.width / 2, previous.y + previous.height / 2);
        setSize(size, size);
        updateShape();
        if (screen != null) placeInside(screen, next.x, next.y);
        else place(next.x, next.y);
    }

    static Point centeredLocation(Rectangle previous, int size) {
        return new Point(previous.x + previous.width / 2 - size / 2, previous.y + previous.height / 2 - size / 2);
    }

    private void updateShape() {
        GraphicsDevice device = getGraphicsConfiguration().getDevice();
        if (device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT)) {
            setShape(photo == null ? new Ellipse2D.Double(1, 1, getWidth() - 2, getHeight() - 2) : null);
        }
    }

    void setDueCount(int count) {
        dueCount = count;
        face.repaint();
    }

    void place(Integer x, Integer y) {
        GraphicsConfiguration configuration = x == null || y == null ? null : screenAt(x, y);
        if (configuration != null) {
            placeInside(configuration, x, y);
            return;
        }
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setLocation(screen.x + screen.width - getWidth() - 25, screen.y + screen.height - getHeight() - 28);
    }

    private static GraphicsConfiguration screenAt(int x, int y) {
        for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            GraphicsConfiguration screen = device.getDefaultConfiguration();
            if (screen.getBounds().contains(x, y)) return screen;
        }
        return null;
    }

    private void placeInside(GraphicsConfiguration screen, int x, int y) {
        Rectangle area = screen.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(screen);
        setLocation(Math.max(area.x + insets.left, Math.min(x, area.x + area.width - insets.right - getWidth())),
                Math.max(area.y + insets.top, Math.min(y, area.y + area.height - insets.bottom - getHeight())));
    }

    static void drawAvatar(Graphics2D pen, BufferedImage photo, int x, int y, int size) {
        Graphics2D avatar = (Graphics2D) pen.create(x, y, size, size);
        if (photo != null) {
            double scale = Math.min((double) size / photo.getWidth(), (double) size / photo.getHeight());
            int width = Math.max(1, (int) Math.round(photo.getWidth() * scale));
            int height = Math.max(1, (int) Math.round(photo.getHeight() * scale));
            avatar.drawImage(photo, (size - width) / 2, (size - height) / 2, width, height, null);
            avatar.dispose();
            return;
        }

        avatar.scale(size / 76.0, size / 76.0);
        avatar.setColor(Theme.PALE_BLUE);
        avatar.fillOval(0, 0, 75, 75);
        avatar.setColor(Theme.LINE);
        avatar.drawOval(0, 0, 75, 75);
        avatar.setColor(Theme.BLUE);
        avatar.fillOval(27, 52, 22, 14);
        avatar.setColor(Color.decode("#FAECD9"));
        avatar.fillPolygon(new int[]{16, 34, 19}, new int[]{15, 29, 41}, 3);
        avatar.fillPolygon(new int[]{60, 42, 57}, new int[]{15, 29, 41}, 3);
        avatar.fillOval(13, 23, 50, 35);
        avatar.setColor(Color.decode("#E6AA9D"));
        avatar.fillPolygon(new int[]{20, 28, 20}, new int[]{22, 28, 34}, 3);
        avatar.fillPolygon(new int[]{56, 48, 56}, new int[]{22, 28, 34}, 3);
        avatar.fillOval(20, 40, 7, 3);
        avatar.fillOval(49, 40, 7, 3);
        avatar.setColor(Theme.NAVY);
        avatar.fillOval(27, 36, 4, 5);
        avatar.fillOval(45, 36, 4, 5);
        avatar.drawArc(35, 39, 6, 6, 190, 160);
        avatar.setColor(Color.decode("#068FD3"));
        avatar.fillOval(33, 13, 10, 8);
        avatar.fillOval(40, 10, 10, 7);
        avatar.dispose();
    }
}
