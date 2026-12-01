package campuspet;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;

/** 기본 캐릭터나 사용자가 고른 사진을 데스크톱 위에 표시하는 플로팅 창이다. */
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
        setAlwaysOnTop(true);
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

    /** 미세한 포인터 이동은 클릭으로 처리한다. 드래그한 뒤에는 창을 화면 경계 안에 두고 위치를 저장한다. */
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
                    app.openCalendarFromPet();
                }
            }
        };
    }

    /** 로그인된 동안 펫 설정에 접근할 수 있는 팝업을 연다. */
    private void popup(MouseEvent event, CampusPet app) {
        if (!app.hasSchoolSession()) return;
        JPopupMenu menu = new JPopupMenu();
        menu.add(Theme.menuItem("펫 설정", Theme.Glyph.PET, Theme.ButtonVariant.GHOST, app::openPetSettings));
        menu.show(face, event.getX(), event.getY());
    }

    void setPhoto(BufferedImage image) {
        photo = image;
        face.repaint();
    }

    BufferedImage photo() { return photo; }

    /** 크기를 바꿀 때 현재 중앙 좌표를 기준으로 새 위치를 계산하고 모니터 경계 안으로 맞춘다. */
    void resizeTo(int size) {
        size = Math.max(MIN_SIZE, Math.min(MAX_SIZE, size));
        Rectangle previous = getBounds();
        Point next = centeredLocation(previous, size);
        GraphicsConfiguration screen = screenAt(previous.x + previous.width / 2, previous.y + previous.height / 2);
        setSize(size, size);
        if (screen != null) placeInside(screen, next.x, next.y);
        else place(next.x, next.y);
    }

    static Point centeredLocation(Rectangle previous, int size) {
        return new Point(previous.x + previous.width / 2 - size / 2, previous.y + previous.height / 2 - size / 2);
    }

    void setDueCount(int count) {
        dueCount = count;
        face.repaint();
    }

    /** 저장 위치가 연결된 모니터에 있으면 복원하고, 없으면 기본 화면에서 위치를 정한다. */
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

    /** 작업표시줄을 제외한 모니터 영역으로 위치를 제한한다. */
    private void placeInside(GraphicsConfiguration screen, int x, int y) {
        Rectangle area = screen.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(screen);
        setLocation(Math.max(area.x + insets.left, Math.min(x, area.x + area.width - insets.right - getWidth())),
                Math.max(area.y + insets.top, Math.min(y, area.y + area.height - insets.bottom - getHeight())));
    }

    /** 펫과 설정 미리보기에서 같은 방법으로 이미지를 지정 영역에 맞춰 그린다. */
    static void drawAvatar(Graphics2D pen, BufferedImage photo, int x, int y, int size) {
        ImageIcon defaultIcon = size <= Theme.COMPACT_LOGO_MAX ? Theme.COMPACT_LOGO : Theme.APP_LOGO;
        Image image = photo != null ? photo : defaultIcon.getImage();
        int sourceWidth = image.getWidth(null);
        int sourceHeight = image.getHeight(null);
        double scale = (double) size / Math.max(sourceWidth, sourceHeight);
        int width = Math.max(1, (int) Math.round(sourceWidth * scale));
        int height = Math.max(1, (int) Math.round(sourceHeight * scale));
        pen.drawImage(image, x + (size - width) / 2, y + (size - height) / 2, width, height, null);
    }
}
