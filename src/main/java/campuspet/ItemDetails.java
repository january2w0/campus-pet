package campuspet;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static campuspet.AcademicData.*;
import static campuspet.Theme.*;

final class ItemDetails {
    static final int WIDTH = 690;
    private static final int CONTENT_WIDTH = WIDTH - 2 * AppDialog.PADDING - 12;
    private static final Set<String> PORTAL_FIELDS =
            Set.of("제출방식", "게시일", "마감일", "배점", "지각제출", "점수공개");

    record Fact(String label, String value) {}
    record Content(String body, List<Fact> facts) {}

    static JPanel create(Item item, String course, List<Revision> revisions) {
        JPanel detail = section(new BorderLayout(0, 20), 0);
        JPanel heading = section(new BorderLayout(0, 10), 0);
        var kind = new Badge();
        kind.display(item.kind());
        JPanel badges = row(8, kind);
        heading.add(badges, BorderLayout.NORTH);

        JTextArea title = prose(item.title(), 0, 0);
        title.setFont(type(24, Font.BOLD));
        title.setSize(CONTENT_WIDTH, Short.MAX_VALUE);
        heading.add(title, BorderLayout.CENTER);

        Content content = portalContent(item);
        List<Fact> facts = new ArrayList<>();
        facts.add(new Fact("과목", course));
        if (item.due() != null) facts.add(new Fact(item.kind() == Kind.EXAM ? "시험 일시" : "마감", EntryForms.format(item.due())));
        if (item.submittedAt() != null) facts.add(new Fact("제출 시각", EntryForms.format(item.submittedAt())));
        if (item.progress() != null) facts.add(new Fact("진도", item.progress() + "%"));
        if (item.kind() == Kind.ASSIGNMENT || item.kind() == Kind.VIDEO) {
            var state = new Badge();
            state.display(item.displayState());
            badges.add(state);
        }
        facts.addAll(content.facts());
        int columns = Math.min(3, facts.size());
        JPanel overview = surface(new GridLayout(0, columns, 16, 12), INSET);
        for (Fact fact : facts) {
            JPanel cell = section(new BorderLayout(0, 4), 0);
            cell.add(label(fact.label(), 12, Font.PLAIN, MUTED), BorderLayout.NORTH);
            JTextArea value = prose(fact.value(), 0, 0);
            value.setFont(type(14, Font.BOLD));
            value.setSize((CONTENT_WIDTH - 2 * INSET - (columns - 1) * GUTTER) / columns, Short.MAX_VALUE);
            value.setToolTipText(fact.value());
            cell.add(value, BorderLayout.CENTER);
            overview.add(cell);
        }
        JPanel top = section(new BorderLayout(0, 16), 0);
        top.add(heading, BorderLayout.NORTH);
        top.add(overview, BorderLayout.CENTER);
        detail.add(top, BorderLayout.NORTH);

        String text = content.body().isBlank() ? "등록된 본문이 없습니다" : content.body();
        JScrollPane body = reader(text, content.body().isBlank() ? MUTED : INK);
        if (revisions.isEmpty()) {
            JPanel reading = section(new BorderLayout(0, 8), 0);
            reading.add(label("본문", 14, Font.BOLD, INK), BorderLayout.NORTH);
            reading.add(body, BorderLayout.CENTER);
            detail.add(reading, BorderLayout.CENTER);
        } else {
            JTabbedPane tabs = new JTabbedPane();
            tabs.addTab("본문", body);
            StringBuilder history = new StringBuilder();
            for (Revision revision : revisions) {
                if (!history.isEmpty()) history.append("\n\n");
                history.append(EntryForms.format(revision.changedAt())).append(" 변경\n").append(revision.previousTitle());
                if (revision.previousDue() != null) history.append("\n이전 마감  ").append(EntryForms.format(revision.previousDue()));
                if (!revision.previousDetail().isBlank()) history.append("\n\n").append(revision.previousDetail());
            }
            tabs.addTab("변경 이력 " + revisions.size(), reader(history.toString(), INK));
            detail.add(tabs, BorderLayout.CENTER);
        }
        return detail;
    }

    private static JScrollPane reader(String value, Color ink) {
        JTextPane text = new JTextPane();
        text.setEditable(false);
        text.setBackground(SURFACE);
        text.setForeground(ink);
        text.setBorder(new EmptyBorder(12, 14, 12, 14));
        text.setFont(type(14, Font.PLAIN));
        text.setText(value.replace('\u00a0', ' ').replaceAll("(?m)^[ \t]+$", "").replaceAll("\n{3,}", "\n\n"));
        var paragraphs = new SimpleAttributeSet();
        StyleConstants.setLineSpacing(paragraphs, 0.27f);
        text.getStyledDocument().setParagraphAttributes(0, text.getDocument().getLength(), paragraphs, false);
        text.setCaretPosition(0);
        JScrollPane viewport = scroll(text);
        viewport.setBorder(BorderFactory.createLineBorder(LINE));
        viewport.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        viewport.setPreferredSize(new Dimension(580, value.length() > 330 ? 290 : 165));
        return viewport;
    }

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
            if (key.equals("마감일") && item.due() != null && item.due().equals(SchoolSync.lastDate(value))) continue;
            if (key.equals("지각제출") && value.startsWith("허용")) {
                var lateDue = SchoolSync.lastDate(value);
                if (lateDue != null) {
                    fields.add(new Fact("지각 제출 마감", EntryForms.format(lateDue)));
                    continue;
                }
            }
            fields.add(new Fact(key, value));
        }
        String body = String.join("\n", Arrays.copyOfRange(lines, row, lines.length))
                .replaceFirst("(?:^|\\R)목록\\s*\\R\\s*댓글\\s*\\d+\\s*\\z", "").strip();
        return new Content(body, List.copyOf(fields));
    }

    private ItemDetails() {}
}
