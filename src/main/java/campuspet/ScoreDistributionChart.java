package campuspet;

import javax.swing.JPanel;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

/** 점수별 인원은 막대로, 분포율은 별도 눈금의 선으로 표시한다. */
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
    private int hoveredBucket = -1;

    private record Bucket(AssignmentStats.ScoreGroup group, int count, double percentage) {}

    ScoreDistributionChart(List<AssignmentStats.ScoreGroup> groups) {
        // 인원 수가 잘못된 구간은 제외한다. 비율이 없는 구간도 인원 값이 있으면 남긴다.
        buckets = groups.stream().map(group -> new Bucket(group, studentCount(group.students()), percentage(group.rate())))
                .filter(bucket -> bucket.count() >= 0).toList();
        int maximum = buckets.stream().mapToInt(Bucket::count).max().orElse(0);
        // 관측된 최대 인원을 덮는 눈금을 계산해 작은 데이터에도 0~1 단위 축을 그릴 수 있게 한다.
        countStep = Math.max(1, (maximum + 3L) / 4);
        countLimit = Math.max(1, (maximum + countStep - 1) / countStep) * countStep;
        setPreferredSize(new Dimension(Math.max(465, buckets.size() * 24 + LEFT + RIGHT), 218));
        setBackground(Theme.SURFACE);
        MouseAdapter hover = new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent event) { hover(bucketAt(event)); }
            @Override public void mouseMoved(MouseEvent event) { hover(bucketAt(event)); }
            @Override public void mouseExited(MouseEvent event) { hover(-1); }
        };
        addMouseListener(hover);
        addMouseMotionListener(hover);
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
        int index = bucketAt(mouse);
        return index < 0 ? null : bucketLabel(buckets.get(index).group());
    }

    /** 마우스 위치를 그래프의 점수 구간으로 바꾼다. 바깥 영역은 선택에서 제외한다. */
    private int bucketAt(MouseEvent mouse) {
        int width = getWidth() - LEFT - RIGHT;
        int x = mouse.getX() - LEFT;
        if (buckets.isEmpty() || x < 0 || x >= width || mouse.getY() < TOP || mouse.getY() > getHeight() - BOTTOM + 18) {
            return -1;
        }
        return x * buckets.size() / width;
    }

    private void hover(int index) {
        if (hoveredBucket == index) return;
        hoveredBucket = index;
        repaint();
    }

    private static String bucketLabel(AssignmentStats.ScoreGroup group) {
        return group.score() + "점 · " + group.students() + "명 · 분포율 " + group.rate();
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
            // 눈금과 막대는 인원 축을, 오른쪽 퍼센트 값과 분포선은 0~100% 축을 공유한다.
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
            int labelWidth = buckets.stream().mapToInt(bucket -> pen.getFontMetrics().stringWidth(bucket.group().score()))
                    .max().orElse(0) + 5;
            // 점수 구간이 많을 때 일부 축 라벨만 그려 글자가 겹치지 않도록 한다.
            int labelStep = Math.max(1, (labelWidth * buckets.size() + width - 1) / width);
            for (int index = 0; index < buckets.size(); index++) {
                Bucket bucket = buckets.get(index);
                int x = center(index, width);
                int barHeight = (int) Math.round((double) bucket.count() * height / countLimit);
                pen.setColor(index == hoveredBucket ? Theme.BLUE : BAR);
                pen.fillRect(x - barWidth / 2, floor - barHeight, barWidth, barHeight);
                if (index % labelStep == 0) {
                    pen.setColor(Theme.INK);
                    centered(pen, Integer.toString(bucket.count()), x, floor - barHeight - 4);
                    pen.setColor(Theme.MUTED);
                    centered(pen, bucket.group().score(), x, floor + 17);
                }
            }
            drawRates(pen, width, floor, height);
            pen.setColor(Theme.MUTED);
            centered(pen, "점수", LEFT + width / 2, floor + 34);
            if (hoveredBucket >= 0) paintTooltip(pen, width, floor, height);
        } finally {
            pen.dispose();
        }
    }

    /** 마우스가 있는 구간의 원본 인원과 분포율을 그래프 안에서 읽을 수 있게 표시한다. */
    private void paintTooltip(Graphics2D pen, int width, int floor, int height) {
        Bucket bucket = buckets.get(hoveredBucket);
        String text = bucketLabel(bucket.group());
        var metrics = pen.getFontMetrics();
        int boxWidth = metrics.stringWidth(text) + 16;
        int boxHeight = metrics.getHeight() + 10;
        int center = center(hoveredBucket, width);
        int x = Math.max(2, Math.min(getWidth() - boxWidth - 2, center - boxWidth / 2));
        int barTop = floor - (int) Math.round((double) bucket.count() * height / countLimit);
        int y = Math.max(30, barTop - boxHeight - 7);
        pen.setColor(Theme.NAVY);
        pen.fillRoundRect(x, y, boxWidth, boxHeight, 10, 10);
        pen.setColor(Color.WHITE);
        pen.drawString(text, x + 8, y + 5 + metrics.getAscent());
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

    /** 분포율을 확인할 수 없는 구간에서 선을 끊어 잘못된 연결을 그리지 않는다. */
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
