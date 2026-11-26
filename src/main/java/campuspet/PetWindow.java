package campuspet;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;

final class PetWindow extends JWindow {
    static final int MIN_SIZE = 48;
    static final int DEFAULT_SIZE = 82;
    static final int MAX_SIZE = 240;
    private final JComponent face;
    private BufferedImage photo;
    private int dueCount;

    PetWindow(CampusPet app) {
        setFocusableWindowState(false);
        if (isAlwaysOnTopSupported()) setAlwaysOnTop(true);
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

        MouseAdapter dragging = mouseActions(app::toggleDashboard, app::movePet, app);
        face.addMouseListener(dragging);
        face.addMouseMotionListener(dragging);
    }

    private MouseAdapter mouseActions(Runnable open, Consumer<Point> save, CampusPet app) {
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
                    save.accept(getLocation());
                } else {
                    open.run();
                }
            }
        };
    }

    private void popup(MouseEvent event, CampusPet app) {
        JPopupMenu menu = new JPopupMenu();
        JMenuItem calendar = new JMenuItem("캘린더 열기", Theme.Glyph.CALENDAR);
        calendar.addActionListener(ignored -> app.openCalendar());
        menu.add(calendar);
        JMenuItem picture = new JMenuItem("펫 설정", Theme.Glyph.PET);
        picture.addActionListener(ignored -> app.openPetSettings());
        menu.add(picture);
        JCheckBoxMenuItem top = new JCheckBoxMenuItem("항상 위에 표시", isAlwaysOnTop());
        top.setEnabled(isAlwaysOnTopSupported());
        top.addActionListener(ignored -> setAlwaysOnTop(top.isSelected()));
        menu.add(top);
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
        setSize(size, size);
        updateShape();
        place(getX(), getY());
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
        if (x != null && y != null) {
            for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                GraphicsConfiguration configuration = device.getDefaultConfiguration();
                Rectangle area = configuration.getBounds();
                if (!area.contains(x, y)) continue;
                Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
                int left = area.x + insets.left;
                int top = area.y + insets.top;
                setLocation(Math.max(left, Math.min(x, area.x + area.width - insets.right - getWidth())),
                        Math.max(top, Math.min(y, area.y + area.height - insets.bottom - getHeight())));
                return;
            }
        }
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setLocation(screen.x + screen.width - getWidth() - 25, screen.y + screen.height - getHeight() - 28);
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
