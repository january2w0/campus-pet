package campuspet;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Comparator;

import static campuspet.AcademicData.*;
import static campuspet.Theme.*;

final class CalendarPage extends JPanel {
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy년 M월");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M월 d일");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private final Dashboard dashboard;
    private final JLabel title = label("", 21, Font.BOLD, INK);
    private final JPanel summary = section(new BorderLayout(), 0);
    private final JPanel dates = new JPanel(monthGrid(6));
    private final JPanel agenda = stack();
    private AcademicStore.Snapshot data;
    private LocalDate selected = today();
    private YearMonth month = YearMonth.from(selected);

    CalendarPage(Dashboard dashboard) {
        super(new BorderLayout(0, GUTTER));
        this.dashboard = dashboard;
        setOpaque(false);
        dates.setOpaque(false);
        dates.setBorder(BorderFactory.createMatteBorder(1, 1, 0, 1, LINE));
        add(summary, BorderLayout.NORTH);

        JPanel columns = surface(new BorderLayout(), 1);
        JPanel calendar = section(new BorderLayout(0, 8), INSET);
        JButton previous = iconButton(Glyph.LEFT, "이전 달", () -> navigate(-1));
        JButton next = iconButton(Glyph.RIGHT, "다음 달", () -> navigate(1));
        calendar.add(bar(title, row(6, previous, button("오늘", () -> select(today())), next)), BorderLayout.NORTH);

        JPanel grid = new JPanel(new BorderLayout());
        grid.setOpaque(false);
        JPanel weekdays = new JPanel(monthGrid(1));
        weekdays.setBackground(CANVAS);
        weekdays.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 1, 0, 1, LINE),
                new EmptyBorder(6, 0, 6, 0)));
        for (String text : List.of("월", "화", "수", "목", "금", "토", "일")) {
            JLabel week = label(text, 12, Font.BOLD, MUTED);
            week.setHorizontalAlignment(SwingConstants.CENTER);
            weekdays.add(week);
        }
        grid.add(weekdays, BorderLayout.NORTH);
        grid.add(dates, BorderLayout.CENTER);
        calendar.add(grid, BorderLayout.CENTER);
        calendar.add(row(16, statusLabel("과제", BLUE), statusLabel("시험", GOLD)), BorderLayout.SOUTH);
        columns.add(calendar, BorderLayout.CENTER);

        JPanel pane = section(new BorderLayout(0, 12), 0);
        pane.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, LINE),
                new EmptyBorder(INSET, INSET, INSET, INSET)));
        pane.setPreferredSize(new Dimension(278, 0));
        pane.add(bar(label("일정", 15, Font.BOLD, INK),
                button("추가", Glyph.ADD, () -> dashboard.editItem(null, Kind.ASSIGNMENT))), BorderLayout.NORTH);
        pane.add(scroll(agenda), BorderLayout.CENTER);
        columns.add(pane, BorderLayout.EAST);
        add(columns, BorderLayout.CENTER);
        render();
    }

    void setData(AcademicStore.Snapshot snapshot) {
        data = snapshot;
        render();
    }

    LocalDate selectedDay() { return selected; }

    private void navigate(int amount) {
        YearMonth next = month.plusMonths(amount);
        select(next.atDay(Math.min(selected.getDayOfMonth(), next.lengthOfMonth())));
    }

    private void select(LocalDate day) {
        selected = day;
        month = YearMonth.from(day);
        render();
    }

    private void render() {
        title.setText(month.format(MONTH));
        List<Item> records = data == null ? List.of() : data.items();
        List<Item> monthItems = records.stream().filter(item -> item.due() != null
                && YearMonth.from(item.due()).equals(month)).toList();
        summary.removeAll();
        summary.add(metricStrip(metric("이달 과제", count(monthItems, Kind.ASSIGNMENT) + "건", INK),
                metric("이달 시험", count(monthItems, Kind.EXAM) + "건", INK),
                metric("남은 온라인 강의", count(records.stream().filter(Item::needsAction).toList(), Kind.VIDEO) + "개", INK)));
        dates.removeAll();
        LocalDate start = month.atDay(1);
        start = start.minusDays(start.getDayOfWeek().getValue() - 1L);
        for (int index = 0; index < 42; index++) {
            LocalDate day = start.plusDays(index);
            List<Item> items = itemsAt(day);
            dates.add(dayCell(day, items));
        }

        agenda.removeAll();
        agenda.add(label(selected.format(DAY) + " " + weekday(selected) + "요일", 14, Font.BOLD, BLUE));
        List<Item> items = itemsAt(selected);
        agenda.add(Box.createVerticalStrut(8));
        if (items.isEmpty()) {
            agenda.add(label("과제나 시험이 없습니다", 12, Font.PLAIN, MUTED));
            List<Item> next = records.stream().filter(CalendarPage::scheduled)
                    .filter(item -> item.due().toLocalDate().isAfter(selected))
                    .sorted(Comparator.comparing(Item::due)).limit(2).toList();
            if (!next.isEmpty()) {
                agenda.add(Box.createVerticalStrut(20));
                agenda.add(label("다음 일정", 13, Font.BOLD, INK));
                for (Item item : next) agenda.add(activityCard(item));
            }
        }
        for (Item item : items) {
            agenda.add(activityCard(item));
        }
        revalidate();
        repaint();
    }

    private static long count(List<Item> items, Kind kind) {
        return items.stream().filter(item -> item.kind() == kind).count();
    }

    private List<Item> itemsAt(LocalDate day) {
        if (data == null) return List.of();
        return data.items().stream().filter(CalendarPage::scheduled)
                .filter(item -> item.due().toLocalDate().equals(day)).toList();
    }

    private static boolean scheduled(Item item) {
        return item.due() != null && (item.kind() == Kind.ASSIGNMENT || item.kind() == Kind.EXAM);
    }

    private static GridLayout monthGrid(int rows) {
        return new GridLayout(rows, 7) {
            @Override public void layoutContainer(Container panel) {
                Insets inside = panel.getInsets();
                int width = panel.getWidth() - inside.left - inside.right;
                int height = panel.getHeight() - inside.top - inside.bottom;
                for (int i = 0; i < panel.getComponentCount(); i++) {
                    int row = i / 7;
                    int column = i % 7;
                    int x = width * column / 7;
                    int y = height * row / rows;
                    panel.getComponent(i).setBounds(inside.left + x, inside.top + y,
                            width * (column + 1) / 7 - x, height * (row + 1) / rows - y);
                }
            }
        };
    }

    private JButton dayCell(LocalDate day, List<Item> items) {
        boolean inMonth = YearMonth.from(day).equals(month);
        boolean active = day.equals(selected);
        JButton button = button("", () -> select(day));
        button.setLayout(new BorderLayout());
        button.setBackground(active ? PALE_BLUE : inMonth ? SURFACE : CANVAS);
        int separator = day.getDayOfWeek() == DayOfWeek.SUNDAY ? 0 : 1;
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, separator, LINE), new EmptyBorder(4, 8, 4, 8)));
        Color ink = active || day.equals(today()) ? BLUE : inMonth ? INK : MUTED;
        button.add(label(Integer.toString(day.getDayOfMonth()), 12,
                active || day.equals(today()) ? Font.BOLD : Font.PLAIN, ink), BorderLayout.NORTH);
        if (!items.isEmpty()) {
            long exams = items.stream().filter(item -> item.kind() == Kind.EXAM).count();
            int assignments = items.size() - (int) exams;
            String text = assignments > 0 ? "과제 " + assignments : "";
            if (exams > 0) text += (text.isEmpty() ? "" : " · ") + "시험 " + exams;
            JLabel event = label(items.size() == 1 ? items.get(0).title() : text, 11, Font.PLAIN, exams > 0 ? GOLD : BLUE);
            event.putClientProperty("html.disable", true);
            event.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 2, 0, 0, event.getForeground()), new EmptyBorder(0, 4, 0, 0)));
            button.add(event, BorderLayout.SOUTH);
            button.setToolTipText(text + " · " + String.join(", ", items.stream().map(Item::title).toList()));
        }
        button.getAccessibleContext().setAccessibleName(day + " 일정 " + items.size() + "건");
        return button;
    }

    private JPanel activityCard(Item item) {
        JPanel card = section(new BorderLayout(0, 5), 0);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), new EmptyBorder(8, 0, 8, 0)));
        JPanel text = section(new GridLayout(3, 1, 0, 2), 0);
        text.add(label(item.due().format(DAY) + " " + item.due().format(TIME), 11, Font.PLAIN, MUTED));
        JLabel title = label(item.title(), 13, Font.BOLD, INK);
        title.putClientProperty("html.disable", true);
        title.setToolTipText(item.title());
        text.add(title);
        text.add(label(data.courseName(item.courseId()), 11, Font.PLAIN, MUTED));
        card.add(text, BorderLayout.NORTH);

        JLabel state = statusLabel(item.kind() == Kind.EXAM ? "시험" : item.displayState().label,
                item.kind() == Kind.EXAM ? GOLD : item.displayState() == State.SUBMITTED ? GREEN : MUTED);
        card.add(bar(state, button("상세", Glyph.NORTH_EAST, () -> dashboard.showItem(item))), BorderLayout.SOUTH);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, card.getPreferredSize().height));
        return card;
    }
}
