package campuspet;

import javax.swing.*;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.View;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;
import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static campuspet.AcademicData.*;
import static campuspet.Theme.*;

/** 게시물 상세의 본문과 과목 정보, 평가 통계 영역을 구성한다. */
final class ItemDetails {
    static final int WIDTH = 880;
    private static final int FACTS_WIDTH = 232;
    private static final int COLUMN_GAP = 20;
    private static final Set<String> PORTAL_FIELDS =
            Set.of("제출방식", "게시일", "마감일", "배점", "지각제출", "점수공개");

    record Fact(String label, String value) {}
    record Content(String body, List<Fact> facts) {}

    /** 상세 재조회에서 본문과 표시 정보가 같으면 기존 컴포넌트를 유지할 수 있다. */
    static boolean sameContent(Item before, Item after) {
        return before.title().equals(after.title()) && before.displayState() == after.displayState()
                && Objects.equals(before.due(), after.due())
                && Objects.equals(before.submittedAt(), after.submittedAt())
                && Objects.equals(before.exam(), after.exam())
                && Objects.equals(before.noticeExam(), after.noticeExam())
                && before.detail().equals(after.detail())
                && Objects.equals(before.formattedBody(), after.formattedBody())
                && Objects.equals(before.statistics(), after.statistics());
    }

    /** 항목 종류에 맞춰 시험 시각이나 제출 시각을 정리하고, 이미 읽은 본문과 함께 배치한다. */
    static JPanel create(Item item, String course, String emptyBody) {
        JPanel detail = section(new BorderLayout(0, 20), 0);
        JPanel heading = section(new BorderLayout(0, 10), 0);
        JTextArea title = prose(item.title(), 0, 0);
        title.setFont(type(24, Font.BOLD));
        title.setSize(WIDTH - 2 * AppDialog.PADDING - 12, Short.MAX_VALUE);
        heading.add(title, BorderLayout.CENTER);
        detail.add(heading, BorderLayout.NORTH);

        var kind = new Badge();
        kind.display(item.kind());
        JPanel badges = row(8, kind);
        heading.add(badges, BorderLayout.NORTH);
        Content content = portalContent(item);
        List<Fact> facts = new ArrayList<>();
        facts.add(new Fact("과목", course));
        if (item.noticeExam() != null) facts.add(new Fact("시험 일시", item.noticeExam().display()));
        if (item.kind() == Kind.EXAM && !item.isPersonalSchedule()) {
            if (item.exam() != null && item.exam().startsAt() != null) {
                facts.add(new Fact("시작 시간", formatDateTime(item.exam().startsAt())));
            }
            if (item.due() != null) facts.add(new Fact("종료 시간", formatDateTime(item.due())));
            if (item.exam() != null && item.exam().scoreRelease() != null && !item.exam().scoreRelease().isBlank()) {
                facts.add(new Fact("점수 공개 일시", item.exam().scoreRelease()));
            }
        } else if (item.due() != null) {
            facts.add(new Fact(item.kind() == Kind.EXAM ? "시험 일시" : "마감", formatDateTime(item.due())));
        }
        if (item.submittedAt() != null) facts.add(new Fact("제출 시각", formatDateTime(item.submittedAt())));
        if (item.isPersonalSchedule()) {
            badges.add(statusLabel("직접 추가", MUTED));
        } else if (item.kind() == Kind.ASSIGNMENT) {
            var state = new Badge();
            state.display(item.displayState());
            badges.add(state);
        }
        facts.addAll(content.facts());
        JPanel overview = surface(new BorderLayout(), INSET);
        JPanel fields = stack();
        overview.add(fields);
        for (Fact fact : facts) {
            JPanel cell = section(new BorderLayout(0, 4), 0);
            cell.setAlignmentX(Component.LEFT_ALIGNMENT);
            cell.add(label(fact.label(), 12, Font.PLAIN, MUTED), BorderLayout.NORTH);
            JTextArea value = prose(fact.value(), 0, 0);
            value.setFont(type(14, MEDIUM));
            value.setSize(FACTS_WIDTH - 2 * INSET - 10, Short.MAX_VALUE);
            value.setToolTipText(fact.value());
            cell.add(value, BorderLayout.CENTER);
            if (fields.getComponentCount() != 0) fields.add(Box.createVerticalStrut(12));
            fields.add(cell);
        }
        String text = content.body().isBlank() ? emptyBody : content.body();
        // 구조화된 표가 저장돼 있으면 표를 복원하고, 그 외에는 텍스트로 본문을 표시한다.
        boolean rich = item.formattedBody() != null;
        JEditorPane editor = rich ? tableReader(item.formattedBody()) : textReader(text, content.body().isBlank() ? MUTED : INK);
        detail.add(readingPane(editor, rich, item.statistics(), overview), BorderLayout.CENTER);
        return detail;
    }

    /** 본문과 평가 통계는 함께 스크롤하고, 오른쪽 과목 정보는 읽는 동안 고정한다. */
    private static JPanel readingPane(JEditorPane editor, boolean rich, AssignmentStats stats, JPanel facts) {
        editor.setEditable(false);
        editor.setOpaque(false);
        editor.setCursor(TEXT);
        editor.setCaretPosition(0);
        editor.setBorder(BorderFactory.createEmptyBorder());
        JPanel body = surface(new BorderLayout(), INSET);
        body.add(editor);
        var feedback = stats == null || stats.feedback().isBlank() ? null : prose(stats.feedback(), 0, 0);
        var chart = stats == null || stats.distribution().isEmpty() ? null : new ScoreDistributionChart(stats.distribution());
        JPanel assessment = stats == null ? null : statisticsPane(stats, feedback, chart);
        int columnWidth = WIDTH - 2 * AppDialog.PADDING - 12 - FACTS_WIDTH - COLUMN_GAP;
        JPanel column = new JPanel(new BorderLayout(0, GUTTER)) {
            @Override public Dimension getPreferredSize() {
                int width = getParent() instanceof JViewport port && port.getWidth() > 0
                        ? port.getWidth() : columnWidth;
                // 표가 요구하는 최소 폭보다 읽기 영역이 좁을 때 가로 스크롤을 허용한다.
                int minimumWidth = rich ? Math.max(120, editor.getMinimumSize().width + 2 * INSET) : 120;
                if (assessment != null) minimumWidth = Math.max(minimumWidth, assessment.getMinimumSize().width);
                int bodyWidth = Math.max(minimumWidth, width);
                editor.getUI().getRootView(editor).setSize(bodyWidth - 2 * INSET, Short.MAX_VALUE);
                if (feedback != null) feedback.getUI().getRootView(feedback).setSize(bodyWidth - 2 * INSET, Short.MAX_VALUE);
                // The viewport fills the available width and scrolls only when the minimum exceeds it.
                return new Dimension(minimumWidth, super.getPreferredSize().height);
            }
        };
        column.setOpaque(false);
        column.add(body, BorderLayout.NORTH);
        if (assessment != null) column.add(assessment, BorderLayout.CENTER);
        JScrollPane reader = scroll(column);
        int readingHeight = Math.max(280, Math.min(530, column.getPreferredSize().height)) + 48;
        reader.setPreferredSize(new Dimension(columnWidth, readingHeight));

        JPanel side = section(new BorderLayout(), 0);
        side.add(facts, BorderLayout.NORTH);
        side.setPreferredSize(new Dimension(FACTS_WIDTH, facts.getPreferredSize().height));
        JPanel content = section(new BorderLayout(COLUMN_GAP, 0), 0);
        content.add(reader, BorderLayout.CENTER);
        content.add(side, BorderLayout.EAST);
        return content;
    }

    /** 학교가 공개한 점수와 평가만 표시하며, 제공된 경우에만 분포 그래프를 추가한다. */
    private static JPanel statisticsPane(AssignmentStats stats, JTextArea feedback, ScoreDistributionChart chart) {
        JPanel panel = surface(new BorderLayout(0, GUTTER), INSET);
        JPanel overview = stack();
        JLabel heading = label("평가·통계", 18, Font.BOLD, INK);
        overview.add(stats.score().isBlank() ? row(0, heading)
                : bar(heading, row(8, label("내 평가점수", 13, MEDIUM, MUTED), label(stats.score(), 22, Font.BOLD, BLUE))));
        if (feedback != null) {
            overview.add(Box.createVerticalStrut(10));
            overview.add(row(0, label("평가의견", 12, MEDIUM, MUTED)));
            overview.add(feedback);
        }
        if (!stats.participation().isBlank()) {
            overview.add(Box.createVerticalStrut(10));
            overview.add(row(0, label(stats.participation(), 13, Font.PLAIN, MUTED)));
        }
        if (!stats.summary().isEmpty()) {
            overview.add(Box.createVerticalStrut(14));
            JPanel[] fields = stats.summary().stream().map(metric -> {
                var field = section(new BorderLayout(0, 2), 0);
                field.add(label(metric.label(), 12, Font.PLAIN, MUTED), BorderLayout.NORTH);
                field.add(label(metric.value(), 16, MEDIUM, INK), BorderLayout.CENTER);
                return field;
            }).toArray(JPanel[]::new);
            JPanel metrics = metricStrip(fields);
            metrics.setBackground(SIDEBAR);
            overview.add(metrics);
        }
        panel.add(overview, BorderLayout.NORTH);
        if (chart != null) panel.add(chart, BorderLayout.CENTER);
        return panel;
    }

    /** 먼저 Swing이 계산한 표의 자연 폭을 보고, 작은 표에만 가독성을 위한 최소 폭을 적용한다. */
    private static JEditorPane tableReader(PostBody body) {
        var html = new HTMLEditorKit();
        var styles = new StyleSheet();
        styles.addStyleSheet(html.getStyleSheet());
        styles.addRule("body { color: #151D2C; } p { margin: 0; }");
        styles.addRule("table { border-top: 1px solid #DCE4EF; border-left: 1px solid #DCE4EF; }");
        styles.addRule("th, td { border-right: 1px solid #DCE4EF; border-bottom: 1px solid #DCE4EF; padding: 5px 7px; }");
        styles.addRule("th { background-color: #E8F1FF; text-align: left; }");
        styles.addRule(".compact-cell { white-space: nowrap; }");
        html.setStyleSheet(styles);
        var text = new JEditorPane();
        text.setEditorKit(html);
        text.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        text.setFont(type(15, Font.PLAIN));
        text.setText(body.html(index -> false));
        // Swing supports a fixed table width. Apply it only where the natural width is too small.
        List<Float> widths = new ArrayList<>();
        tableWidths(text.getUI().getRootView(text), widths);
        if (widths.stream().anyMatch(width -> width < PostBody.MIN_TABLE_WIDTH)) {
            text.setText(body.html(index -> index < widths.size() && widths.get(index) < PostBody.MIN_TABLE_WIDTH));
        }
        return text;
    }

    private static void tableWidths(View view, List<Float> widths) {
        if ("table".equals(view.getElement().getName())) {
            widths.add(view.getPreferredSpan(View.X_AXIS));
            return;
        }
        for (int index = 0; index < view.getViewCount(); index++) tableWidths(view.getView(index), widths);
    }

    private static JTextPane textReader(String value, Color ink) {
        JTextPane text = new JTextPane();
        text.setForeground(ink);
        Font bodyFont = type(15, Font.PLAIN);
        text.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        text.setFont(bodyFont);
        text.setText(value.replace('\u00a0', ' '));
        var paragraphs = new SimpleAttributeSet();
        StyleConstants.setLineSpacing(paragraphs, 0.27f);
        text.getStyledDocument().setParagraphAttributes(0, text.getDocument().getLength(), paragraphs, false);
        return text;
    }

    /** 이전 DB에 본문과 학교 필드가 섞여 저장된 글에서 표시할 값을 분리한다. */
    static Content portalContent(Item item) {
        String original = item.detail();
        if (!item.id().startsWith("eclass-") || (item.kind() != Kind.ASSIGNMENT && item.kind() != Kind.NOTICE)) {
            return new Content(original, List.of());
        }
        String[] lines = original.split("\\R", -1);
        String heading = item.kind() == Kind.ASSIGNMENT ? "과제" : "공지사항";
        if (lines.length < 4 || !lines[0].strip().endsWith(heading) || !lines[1].strip().equals(heading)
                || !lines[2].startsWith("제목\t") || !lines[2].substring("제목\t".length()).strip().equals(item.title())) {
            return new Content(original, List.of());
        }

        var fields = new ArrayList<Fact>();
        int row = 3;
        for (; row < lines.length; row++) {
            String line = lines[row];
            if (line.isBlank()) continue;
            int divider = line.indexOf('\t');
            if (divider < 0) break;
            String key = line.substring(0, divider).strip();
            if (!PORTAL_FIELDS.contains(key)) break;
            String value = line.substring(divider + 1).strip();
            if (key.equals("점수공개") && value.isEmpty() && row + 1 < lines.length
                    && Set.of("공개", "미공개").contains(lines[row + 1].strip())) {
                value = lines[++row].strip();
            }
            if (value.isEmpty()) continue;
            if (key.equals("마감일") && item.due() != null && item.due().equals(SchoolBoards.lastDateTime(value))) continue;
            if (key.equals("지각제출") && value.startsWith("허용")) {
                var lateDue = SchoolBoards.lastDateTime(value);
                if (lateDue != null) {
                    fields.add(new Fact("지각 제출 마감", formatDateTime(lateDue)));
                    continue;
                }
            }
            fields.add(new Fact(key, value));
        }
        String body = String.join("\n", Arrays.copyOfRange(lines, row, lines.length))
                .replaceFirst("(?:^|\\R)목록\\s*\\R\\s*댓글\\s*\\d+\\s*\\z", "").stripTrailing();
        return new Content(body, List.copyOf(fields));
    }

    private ItemDetails() {}
}
