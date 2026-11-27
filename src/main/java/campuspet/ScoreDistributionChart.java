package campuspet;

import javax.swing.JPanel;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import java.util.List;

final class ScoreDistributionChart extends JPanel {
    private static final int LEFT = 35;
    private static final int RIGHT = 46;
    private static final int TOP = 52;
    private static final int BOTTOM = 43;
    static final Color BAR = new Color(0x82A8D7);
    private static final Color RATE = new Color(0x087974);

    private final List<Bucket> buckets;
    private final long countStep;
    private final long countLimit;

    private record Bucket(AssignmentStats.ScoreGroup group, int count, double percentage) {}

    ScoreDistributionChart(List<AssignmentStats.ScoreGroup> groups) {
        buckets = groups.stream().map(group -> new Bucket(group, studentCount(group.students()), percentage(group.rate())))
                .filter(bucket -> bucket.count() >= 0).toList();
        int maximum = buckets.stream().mapToInt(Bucket::count).max().orElse(0);
        countStep = Math.max(1, (maximum + 3L) / 4);
        countLimit = Math.max(1, (maximum + countStep - 1) / countStep) * countStep;
        setPreferredSize(new Dimension(Math.max(465, buckets.size() * 24 + LEFT + RIGHT), 218));
        setBackground(Theme.SURFACE);
        setToolTipText("점수별 학생 분포");
        getAccessibleContext().setAccessibleName("점수별 학생 수와 분포율 그래프");
        getAccessibleContext().setAccessibleDescription(buckets.stream().map(bucket -> bucketLabel(bucket.group()))
                .collect(java.util.stream.Collectors.joining(", ")));
    }

    private static int studentCount(String text) {
        try { return Integer.parseInt(text.replace(",", "").strip()); }
        catch (NumberFormatException invalid) { return -1; }
    }

    private static double percentage(String text) {
        try { return Double.parseDouble(text.replace("%", "").strip()); }
        catch (NumberFormatException invalid) { return Double.NaN; }
    }

    @Override public String getToolTipText(MouseEvent mouse) {
        int width = getWidth() - LEFT - RIGHT;
        int x = mouse.getX() - LEFT;
        if (buckets.isEmpty() || x < 0 || x >= width || mouse.getY() < TOP || mouse.getY() > getHeight() - BOTTOM + 18) {
            return null;
        }
        return bucketLabel(buckets.get(x * buckets.size() / width).group());
    }

    private static String bucketLabel(AssignmentStats.ScoreGroup group) {
        return group.score() + "점 · " + group.students() + "명 · " + group.rate();
    }

    @Override protected void paintComponent(Graphics graphic) {
        super.paintComponent(graphic);
        int width = getWidth() - LEFT - RIGHT;
        int floor = getHeight() - BOTTOM;
        int height = floor - TOP;
        if (width <= 0 || height <= 0 || buckets.isEmpty()) return;
        var pen = (Graphics2D) graphic.create();
        try {
            pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            pen.setFont(Theme.type(11, Font.PLAIN));
            legend(pen);
            for (long count = 0; count <= countLimit; count += countStep) {
                int y = floor - (int) Math.round((double) count * height / countLimit);
                pen.setColor(Theme.LINE);
                pen.drawLine(LEFT, y, LEFT + width, y);
                pen.setColor(Theme.MUTED);
                String mark = Long.toString(count);
                pen.drawString(mark, LEFT - 7 - pen.getFontMetrics().stringWidth(mark), y + 4);
            }
            pen.setColor(RATE);
            for (int rate = 0; rate <= 100; rate += 25) {
                pen.drawString(rate + "%", LEFT + width + 6, floor - (int) Math.round(rate * height / 100.0) + 4);
            }
            int barWidth = Math.min(31, Math.max(3, (int) (0.64 * width / buckets.size())));
            for (int index = 0; index < buckets.size(); index++) {
                Bucket bucket = buckets.get(index);
                int x = center(index, width);
                int barHeight = (int) Math.round((double) bucket.count() * height / countLimit);
                pen.setColor(BAR);
                pen.fillRect(x - barWidth / 2, floor - barHeight, barWidth, barHeight);
                pen.setColor(Theme.INK);
                centered(pen, Integer.toString(bucket.count()), x, floor - barHeight - 4);
                pen.setColor(Theme.MUTED);
                centered(pen, bucket.group().score(), x, floor + 17);
            }
            drawRates(pen, width, floor, height);
            pen.setColor(Theme.MUTED);
            centered(pen, "점수", LEFT + width / 2, floor + 34);
        } finally {
            pen.dispose();
        }
    }

    private int center(int index, int width) {
        return LEFT + (int) ((index + 0.5) * width / buckets.size());
    }

    private static void centered(Graphics2D pen, String text, int x, int y) {
        pen.drawString(text, x - pen.getFontMetrics().stringWidth(text) / 2, y);
    }

    private static void legend(Graphics2D pen) {
        pen.setColor(BAR);
        pen.fillRect(LEFT, 19, 12, 9);
        pen.setColor(Theme.INK);
        pen.drawString("학생 수", LEFT + 18, 28);
        pen.setColor(RATE);
        pen.drawLine(LEFT + 70, 24, LEFT + 83, 24);
        pen.fillOval(LEFT + 74, 21, 6, 6);
        pen.drawString("분포율", LEFT + 89, 28);
    }

    private void drawRates(Graphics2D pen, int width, int floor, int height) {
        int beforeX = -1;
        int beforeY = -1;
        pen.setColor(RATE);
        pen.setStroke(new BasicStroke(2f));
        for (int index = 0; index < buckets.size(); index++) {
            double rate = buckets.get(index).percentage();
            if (!(rate >= 0 && rate <= 100)) {
                beforeX = -1;
                continue;
            }
            int x = center(index, width);
            int y = floor - (int) Math.round(rate * height / 100);
            if (beforeX >= 0) pen.drawLine(beforeX, beforeY, x, y);
            pen.fillOval(x - 2, y - 2, 5, 5);
            beforeX = x;
            beforeY = y;
        }
    }
}
