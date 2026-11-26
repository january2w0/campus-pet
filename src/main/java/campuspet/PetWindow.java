package campuspet;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;

final class PetWindow extends JWindow {
    private static final int SIZE = 82;
    private final JComponent face;
    private BufferedImage photo;
    private int dueCount;

    PetWindow(CampusPet app) {
        setFocusableWindowState(false);
        if (isAlwaysOnTopSupported()) setAlwaysOnTop(true);
        setSize(SIZE, SIZE);
        GraphicsDevice device = getGraphicsConfiguration().getDevice();
        if (device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT)) {
            setBackground(new Color(0, 0, 0, 0));
        }
        if (device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT)) {
            setShape(new Ellipse2D.Double(1, 1, SIZE - 2, SIZE - 2));
        }

        face = new JComponent() {
            @Override
            protected void paintComponent(Graphics graphic) {
                Graphics2D pen = (Graphics2D) graphic.create();
                pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                pen.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                drawAvatar(pen, photo, 3, 3, SIZE - 6);
                if (dueCount > 0) {
                    pen.setColor(Theme.RED);
                    pen.fillOval(54, 9, 22, 22);
                    pen.setColor(Color.WHITE);
                    pen.setFont(new Font("Dialog", Font.BOLD, 11));
                    String count = dueCount > 9 ? "9+" : Integer.toString(dueCount);
                    pen.drawString(count, 65 - pen.getFontMetrics().stringWidth(count) / 2, 24);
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
        JMenuItem calendar = new JMenuItem("캘린더 열기");
        calendar.addActionListener(ignored -> app.openCalendar());
        menu.add(calendar);
        JMenuItem picture = new JMenuItem("펫 사진 바꾸기");
        picture.addActionListener(ignored -> app.choosePhoto());
        menu.add(picture);
        JCheckBoxMenuItem top = new JCheckBoxMenuItem("항상 위에 표시", isAlwaysOnTop());
        top.setEnabled(isAlwaysOnTopSupported());
        top.addActionListener(ignored -> setAlwaysOnTop(top.isSelected()));
        menu.add(top);
        menu.addSeparator();
        JMenuItem exit = new JMenuItem("앱 종료");
        exit.addActionListener(ignored -> app.exit());
        menu.add(exit);
        menu.show(face, event.getX(), event.getY());
    }

    void setPhoto(BufferedImage image) {
        photo = image;
        face.repaint();
    }

    void setDueCount(int count) {
        dueCount = count;
        face.repaint();
    }

    void place(Integer x, Integer y) {
        if (x != null && y != null) {
            Rectangle pet = new Rectangle(x, y, SIZE, SIZE);
            for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                Rectangle area = device.getDefaultConfiguration().getBounds();
                if (area.contains(pet) && !pet.intersects(new Rectangle(area.x, area.y + area.height - 8, area.width, 8))) {
                    setLocation(x, y);
                    return;
                }
            }
        }
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setLocation(screen.x + screen.width - SIZE - 25, screen.y + screen.height - SIZE - 28);
    }

    static void drawAvatar(Graphics2D pen, BufferedImage photo, int x, int y, int size) {
        Graphics2D avatar = (Graphics2D) pen.create(x, y, size, size);
        avatar.scale(size / 76.0, size / 76.0);
        avatar.setColor(Theme.MINT);
        avatar.fillOval(0, 0, 75, 75);
        avatar.setColor(Color.decode("#A8CCB8"));
        avatar.drawOval(0, 0, 75, 75);
        if (photo != null) {
            avatar.clip(new Ellipse2D.Double(2, 2, 72, 72));
            double scale = Math.min(71.0 / photo.getWidth(), 71.0 / photo.getHeight());
            int width = Math.max(1, (int) (photo.getWidth() * scale));
            int height = Math.max(1, (int) (photo.getHeight() * scale));
            avatar.drawImage(photo, (76 - width) / 2, (76 - height) / 2, width, height, null);
            avatar.dispose();
            return;
        }

        avatar.setColor(Color.decode("#467B64"));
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
        avatar.setColor(Theme.DARK);
        avatar.fillOval(27, 36, 4, 5);
        avatar.fillOval(45, 36, 4, 5);
        avatar.drawArc(35, 39, 6, 6, 190, 160);
        avatar.setColor(Color.decode("#86B58D"));
        avatar.fillOval(33, 13, 10, 8);
        avatar.fillOval(40, 10, 10, 7);
        avatar.dispose();
    }
}
