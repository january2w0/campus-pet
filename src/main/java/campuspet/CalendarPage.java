package campuspet;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static campuspet.AcademicData.*;
import static campuspet.Theme.*;

final class CalendarPage extends JPanel {
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy년 M월");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M월 d일");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private final Dashboard dashboard;
    private final JLabel title = label("", 23, Font.BOLD, INK);
    private final JPanel dates = new JPanel(new GridLayout(6, 7, 5, 5));
    private final JPanel agenda = stack();
    private AcademicStore.Snapshot data;
    private LocalDate selected = today();
    private YearMonth month = YearMonth.from(selected);

    CalendarPage(Dashboard dashboard) {
        super(new BorderLayout(14, 0));
        this.dashboard = dashboard;
        setOpaque(false);
        dates.setOpaque(false);

        JPanel calendar = card(new BorderLayout(0, 11), 17);
        JPanel monthPanel = new JPanel(new BorderLayout());
        monthPanel.setOpaque(false);
        monthPanel.add(title, BorderLayout.WEST);
        JButton previous = button("‹", () -> navigate(-1));
        previous.getAccessibleContext().setAccessibleName("이전 달");
        JButton next = button("›", () -> navigate(1));
        next.getAccessibleContext().setAccessibleName("다음 달");
        monthPanel.add(row(5, previous, button("오늘", () -> select(today())), next), BorderLayout.EAST);
        calendar.add(monthPanel, BorderLayout.NORTH);

        JPanel grid = new JPanel(new BorderLayout(0, 7));
        grid.setOpaque(false);
        JPanel weekdays = new JPanel(new GridLayout(1, 7, 5, 0));
        weekdays.setOpaque(false);
        for (String text : List.of("월", "화", "수", "목", "금", "토", "일")) {
            JLabel week = label(text, 12, Font.BOLD, MUTED);
            week.setHorizontalAlignment(SwingConstants.CENTER);
            weekdays.add(week);
        }
        grid.add(weekdays, BorderLayout.NORTH);
        grid.add(dates, BorderLayout.CENTER);
        calendar.add(grid, BorderLayout.CENTER);
        calendar.add(row(8, pill("과제", GREEN, MINT), pill("시험", GOLD, CREAM)), BorderLayout.SOUTH);
        add(calendar, BorderLayout.CENTER);

        JPanel pane = card(new BorderLayout(), 16);
        pane.setPreferredSize(new Dimension(280, 420));
        pane.add(scroll(agenda), BorderLayout.CENTER);
        add(pane, BorderLayout.EAST);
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
        dates.removeAll();
        LocalDate start = month.atDay(1);
        start = start.minusDays(start.getDayOfWeek().getValue() - 1L);
        for (int index = 0; index < 42; index++) {
            LocalDate day = start.plusDays(index);
            List<Item> items = itemsAt(day);
            dates.add(dayCell(day, items));
        }

        agenda.removeAll();
        agenda.add(label(selected.format(DAY) + " " + weekday(selected) + "요일", 18, Font.BOLD, INK));
        List<Item> items = itemsAt(selected);
        agenda.add(Box.createVerticalStrut(8));
        if (items.isEmpty()) agenda.add(label("등록된 과제나 시험이 없습니다.", 12, Font.PLAIN, MUTED));
        for (Item item : items) {
            agenda.add(activityCard(item));
            agenda.add(Box.createVerticalStrut(9));
        }
        if (data != null) {
            agenda.add(Box.createVerticalStrut(5));
            JButton add = button("일정 추가", () -> dashboard.editItem(null, Kind.ASSIGNMENT));
            add.setAlignmentX(Component.LEFT_ALIGNMENT);
            agenda.add(add);
        }
        revalidate();
        repaint();
    }

    private List<Item> itemsAt(LocalDate day) {
        if (data == null) return List.of();
        return data.items().stream().filter(item -> item.kind() == Kind.ASSIGNMENT || item.kind() == Kind.EXAM)
                .filter(item -> item.due() != null && item.due().toLocalDate().equals(day)).toList();
    }

    private JButton dayCell(LocalDate day, List<Item> items) {
        boolean inMonth = YearMonth.from(day).equals(month);
        boolean active = day.equals(selected);
        JButton button = button(Integer.toString(day.getDayOfMonth()), () -> select(day));
        button.putClientProperty("JButton.buttonType", null);
        button.setVerticalAlignment(SwingConstants.TOP);
        button.setHorizontalAlignment(SwingConstants.LEFT);
        button.setMargin(new Insets(5, 7, 5, 5));
        button.setLayout(new BorderLayout());
        button.setBackground(active ? MINT : inMonth ? Color.decode("#F8FAF8") : CARD);
        button.setForeground(active || day.equals(today()) ? GREEN : inMonth ? INK : MUTED);
        if (active || day.equals(today())) button.setFont(button.getFont().deriveFont(Font.BOLD));
        if (!items.isEmpty()) {
            long exams = items.stream().filter(item -> item.kind() == Kind.EXAM).count();
            int assignments = items.size() - (int) exams;
            String text = assignments > 0 ? "과제 " + assignments : "";
            if (exams > 0) text += (text.isEmpty() ? "" : " · ") + "시험 " + exams;
            JLabel summary = label(text, 10, Font.BOLD, exams > 0 ? GOLD : GREEN);
            summary.setBorder(new EmptyBorder(0, 2, 1, 0));
            button.add(summary, BorderLayout.SOUTH);
            button.setToolTipText(text + " · " + String.join(", ", items.stream().map(Item::title).toList()));
        }
        button.getAccessibleContext().setAccessibleName(day + " 일정 " + items.size() + "건");
        return button;
    }

    private JPanel activityCard(Item item) {
        JPanel card = card(new BorderLayout(0, 6), 11);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel text = stack();
        text.add(label(data.courseName(item.courseId()) + " · " + item.due().format(TIME), 11, Font.PLAIN, MUTED));
        JLabel title = label(item.title(), 13, Font.BOLD, INK);
        title.putClientProperty("html.disable", true);
        title.setToolTipText(item.title());
        text.add(title);
        card.add(text, BorderLayout.NORTH);

        JPanel actions = new JPanel(new BorderLayout(4, 0));
        actions.setOpaque(false);
        JLabel state = item.kind() == Kind.EXAM ? pill("시험", GOLD, CREAM)
                : pill(item.displayState().label, item.displayState() == State.SUBMITTED ? GREEN : GOLD,
                item.displayState() == State.SUBMITTED ? MINT : CREAM);
        actions.add(state, BorderLayout.WEST);
        actions.add(button("상세", () -> dashboard.showItem(item)), BorderLayout.EAST);
        card.add(actions, BorderLayout.SOUTH);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 103));
        return card;
    }
}
