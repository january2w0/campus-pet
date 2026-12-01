package campuspet;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseWheelEvent;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Comparator;
import java.util.HashSet;
import java.util.stream.Collectors;

import static campuspet.AcademicData.*;
import static campuspet.Theme.*;

/** 학교 일정과 개인 일정을 월간 격자 및 선택한 날짜의 목록으로 표시한다. */
final class CalendarPage extends JPanel {
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy년 M월");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M월 d일");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final int AGENDA_WIDTH = 278;
    private final Dashboard dashboard;
    private final JLabel title = label("", 21, Font.BOLD, INK);
    private final JPanel summary = section(new BorderLayout(), 0);
    private final JPanel dates = new JPanel(monthGrid(6));
    private final JPanel agenda;
    private final int agendaTextWidth;
    private final JButton addSchedule;
    private AcademicStore.Snapshot data;
    private LocalDate selected = today();
    private YearMonth month = YearMonth.from(selected);
    private long lastWheel;
    private double wheelDistance;
    private boolean changedMonth;
    private static final List<Color> COURSE_COLORS = List.of(BLUE, GREEN, GOLD,
            Color.decode("#7045A3"), Color.decode("#A74658"), Color.decode("#007A85"));

    CalendarPage(Dashboard dashboard) {
        super(new BorderLayout(0, GUTTER));
        this.dashboard = dashboard;
        addSchedule = primary("일정 추가", () -> editSchedule(null));
        setOpaque(false);
        dates.setOpaque(false);
        dates.setBorder(BorderFactory.createMatteBorder(1, 1, 0, 1, LINE));
        add(summary, BorderLayout.NORTH);

        JPanel columns = surface(new BorderLayout(), 1);
        JPanel calendar = section(new BorderLayout(0, 8), INSET);
        calendar.addMouseWheelListener(this::moveByWheel);
        JButton previous = iconButton(Glyph.LEFT, "이전 달", () -> navigate(-1));
        JButton next = iconButton(Glyph.RIGHT, "다음 달", () -> navigate(1));
        calendar.add(bar(title, row(6, previous, button("오늘", null, ButtonVariant.OUTLINE, () -> select(today())), next)),
                BorderLayout.NORTH);

        JPanel grid = new JPanel(new BorderLayout());
        grid.setOpaque(false);
        JPanel weekdays = new JPanel(monthGrid(1));
        weekdays.setBackground(CANVAS);
        weekdays.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 1, 0, 1, LINE),
                new EmptyBorder(6, 0, 6, 0)));
        for (String text : List.of("월", "화", "수", "목", "금", "토", "일")) {
            JLabel week = label(text, 12, MEDIUM, MUTED);
            week.setHorizontalAlignment(SwingConstants.CENTER);
            weekdays.add(week);
        }
        grid.add(weekdays, BorderLayout.NORTH);
        grid.add(dates, BorderLayout.CENTER);
        calendar.add(grid, BorderLayout.CENTER);
        columns.add(calendar, BorderLayout.CENTER);

        JPanel pane = section(new BorderLayout(0, 12), 0);
        pane.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, LINE),
                new EmptyBorder(INSET, INSET, INSET, INSET)));
        pane.setPreferredSize(new Dimension(AGENDA_WIDTH, 0));
        pane.add(bar(label("일정", 15, MEDIUM, INK), addSchedule), BorderLayout.NORTH);
        JScrollPane agendaScroll = scroll(null);
        Insets padding = pane.getInsets();
        agendaTextWidth = AGENDA_WIDTH - padding.left - padding.right
                - agendaScroll.getVerticalScrollBar().getPreferredSize().width;
        agenda = new JPanel() {
            @Override public Dimension getPreferredSize() {
                return new Dimension(agendaTextWidth, super.getPreferredSize().height);
            }
        };
        agenda.setOpaque(false);
        agenda.setLayout(new BoxLayout(agenda, BoxLayout.Y_AXIS));
        agendaScroll.setViewportView(agenda);
        agendaScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        pane.add(agendaScroll, BorderLayout.CENTER);
        columns.add(pane, BorderLayout.EAST);
        add(columns, BorderLayout.CENTER);
    }

    /** 데이터가 갱신돼도 보고 있던 달과 선택한 날짜를 기준으로 화면을 다시 그린다. */
    void setData(AcademicStore.Snapshot snapshot) {
        data = snapshot;
        addSchedule.setEnabled(data != null && !data.courses().isEmpty());
        render();
    }

    /** 개인 일정 입력 창을 열고 저장이 끝나면 해당 일정의 날짜를 선택한다. */
    void editSchedule(Item current) {
        if (data == null) return;
        var courses = new java.util.ArrayList<>(data.courses());
        // 수강 목록에서 빠진 과목에 연결한 개인 일정도 기존 과목을 선택한 상태로 수정할 수 있다.
        if (current != null && data.archivedCourses().containsKey(current.courseId())) {
            courses.add(data.archivedCourses().get(current.courseId()));
        }
        if (courses.isEmpty()) return;
        Item item = EntryForms.schedule(dashboard, courses, selected, current);
        if (item != null) dashboard.saveSchedule(item, () -> select(item.due().toLocalDate()));
    }

    /** 이전·다음 달에 같은 날짜가 없으면 말일을 선택한다. */
    private void navigate(int amount) {
        YearMonth next = month.plusMonths(amount);
        select(next.atDay(Math.min(selected.getDayOfMonth(), next.lengthOfMonth())));
    }

    /** 연속으로 들어오는 터치패드 이벤트를 한 번의 제스처로 처리해 여러 달이 넘어가는 것을 막는다. */
    private void moveByWheel(MouseWheelEvent event) {
        if (event.getWhen() - lastWheel > 160) {
            wheelDistance = 0;
            changedMonth = false;
        }
        lastWheel = event.getWhen();
        wheelDistance += event.getPreciseWheelRotation();
        if (!changedMonth && Math.abs(wheelDistance) >= 1) {
            changedMonth = true;
            navigate(wheelDistance > 0 ? 1 : -1);
        }
        event.consume();
    }

    private void select(LocalDate day) {
        selected = day;
        month = YearMonth.from(day);
        render();
    }

    /** 선택한 달의 요약, 날짜 격자와 오른쪽 일정 목록을 같은 저장 데이터에서 그린다. */
    private void render() {
        title.setText(month.format(MONTH));
        List<Item> records = data == null ? List.of() : data.items();
        List<Item> scheduled = schedule(records);
        var byDate = scheduled.stream().collect(Collectors.groupingBy(Item::calendarDay));
        List<Item> monthItems = scheduled.stream().filter(item -> YearMonth.from(item.calendarDay()).equals(month)).toList();
        String videoCount = dashboard.hasLoadedVideos() || records.stream().anyMatch(item -> item.kind() == Kind.VIDEO)
                ? records.stream().filter(item -> item.kind() == Kind.VIDEO && item.needsAction()).count() + "개" : "미조회";
        summary.removeAll();
        summary.add(metricStrip(metric("이달 과제", count(monthItems, Kind.ASSIGNMENT) + "건", INK),
                metric("이달 시험", monthItems.stream().filter(item -> item.kind() == Kind.EXAM || item.noticeExam() != null).count() + "건", INK),
                metric("남은 온라인 강의", videoCount, INK)));
        dates.removeAll();
        LocalDate first = month.atDay(1);
        // 월요일을 첫 칸으로 두기 위해 1일 앞의 빈 칸과 그달에 필요한 주 수를 계산한다.
        int offset = first.getDayOfWeek().getValue() - 1;
        LocalDate start = first.minusDays(offset);
        int weeks = (offset + month.lengthOfMonth() + 6) / 7;
        ((GridLayout) dates.getLayout()).setRows(weeks);
        for (int index = 0; index < weeks * 7; index++) {
            LocalDate day = start.plusDays(index);
            List<Item> items = byDate.getOrDefault(day, List.of());
            dates.add(dayCell(day, items));
        }

        agenda.removeAll();
        agenda.add(label(selected.format(DAY) + " " + weekday(selected) + "요일", 14, MEDIUM, BLUE));
        List<Item> items = byDate.getOrDefault(selected, List.of());
        agenda.add(Box.createVerticalStrut(8));
        if (items.isEmpty()) {
            agenda.add(label("과제나 시험이 없습니다", 12, Font.PLAIN, MUTED));
            List<Item> next = scheduled.stream()
                    .filter(item -> item.calendarDay().isAfter(selected))
                    .limit(2).toList();
            if (!next.isEmpty()) {
                agenda.add(Box.createVerticalStrut(20));
                agenda.add(label("다음 일정", 13, MEDIUM, INK));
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
        return items.stream().filter(item -> (item.noticeExam() != null ? Kind.EXAM : item.kind()) == kind).count();
    }

    static List<Item> schedule(List<Item> records) {
        // Both boards sometimes announce the same sitting. Merge only when course, type and start time agree.
        var official = new HashSet<ExamSlot>();
        for (Item item : records) {
            if (item.kind() == Kind.EXAM && item.exam() != null && item.exam().startsAt() != null) {
                var start = item.exam().startsAt();
                official.add(new ExamSlot(item.courseId(), examName(item.title()), start.toLocalDate(), start.format(TIME)));
            }
        }
        return records.stream().filter(item -> item.calendarDay() != null)
                .filter(item -> item.noticeExam() == null || !official.contains(new ExamSlot(item.courseId(),
                        examName(item.title()), item.noticeExam().day(), item.noticeExam().time())))
                .sorted(Comparator.comparing(Item::calendarDay).thenComparing(CalendarPage::timeLabel)
                        .thenComparing(Item::title)).toList();
    }

    private record ExamSlot(String course, String name, LocalDate day, String time) {}

    private static String examName(String title) {
        String name = title.replace(" ", "");
        if (name.contains("기말고사") || name.contains("기말시험")) return "기말고사";
        if (name.contains("중간고사") || name.contains("중간시험")) return "중간고사";
        return name;
    }

    private static String timeLabel(Item item) {
        return item.noticeExam() != null ? item.noticeExam().time() : item.due().format(TIME);
    }

    /** 칸 경계를 전체 픽셀에 비례해 계산해 일곱 열이 격자 너비를 끝까지 채우도록 한다. */
    private static GridLayout monthGrid(int rows) {
        return new GridLayout(rows, 7) {
            @Override public void layoutContainer(Container panel) {
                Insets inside = panel.getInsets();
                int width = panel.getWidth() - inside.left - inside.right;
                int height = panel.getHeight() - inside.top - inside.bottom;
                int rowCount = getRows();
                for (int i = 0; i < panel.getComponentCount(); i++) {
                    int row = i / 7;
                    int column = i % 7;
                    int x = width * column / 7;
                    int y = height * row / rowCount;
                    int bottom = height * (row + 1) / rowCount;
                    panel.getComponent(i).setBounds(inside.left + x, inside.top + y,
                            width * (column + 1) / 7 - x, bottom - y);
                }
            }
        };
    }

    /** 날짜를 선택할 수 있게 만들고, 공간에 담기지 않은 일정은 툴팁에서 확인하게 한다. */
    private JButton dayCell(LocalDate day, List<Item> items) {
        boolean inMonth = YearMonth.from(day).equals(month);
        boolean active = day.equals(selected);
        boolean todayCell = day.equals(today());
        JButton button = button("", () -> select(day));
        button.setLayout(new BorderLayout());
        button.setPreferredSize(new Dimension(75, 42));
        button.setBackground(active ? PALE_BLUE : inMonth ? SURFACE : CANVAS);
        int separator = day.getDayOfWeek() == DayOfWeek.SUNDAY ? 0 : 1;
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, separator, LINE),
                BorderFactory.createCompoundBorder(
                        todayCell ? BorderFactory.createLineBorder(BLUE) : new EmptyBorder(1, 1, 1, 1),
                        new EmptyBorder(3, 7, 3, 7))));
        Color ink = active || todayCell ? BLUE : inMonth ? INK : MUTED;
        button.add(label(Integer.toString(day.getDayOfMonth()), 12,
                todayCell ? Font.BOLD : active ? MEDIUM : Font.PLAIN, ink), BorderLayout.NORTH);
        if (!items.isEmpty()) {
            JPanel lines = section(new GridLayout(0, 1) {
                @Override public void layoutContainer(Container panel) {
                    int y = 0;
                    for (Component line : panel.getComponents()) {
                        int height = line.getPreferredSize().height;
                        line.setBounds(0, y, panel.getWidth(), y + height <= panel.getHeight() ? height : 0);
                        y += height + 1;
                    }
                }
            }, 0);
            StringBuilder tooltip = new StringBuilder("<html>");
            for (Item item : items) {
                String course = data.courseName(item.courseId()).replaceFirst("\\s+\\(\\d+\\)$", "");
                Color color = COURSE_COLORS.get(Math.floorMod(item.courseId().hashCode(), COURSE_COLORS.size()));
                JLabel event = label(item.title(), 11, Font.PLAIN, INK);
                event.putClientProperty("html.disable", true);
                event.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 2, 0, 0, color), new EmptyBorder(0, 4, 0, 0)));
                lines.add(event);
                tooltip.append(escape(course + " · " + item.kind() + " · " + item.title())).append("<br>");
            }
            button.add(lines, BorderLayout.CENTER);
            button.setToolTipText(tooltip.append("</html>").toString());
        }
        button.getAccessibleContext().setAccessibleName((todayCell ? "오늘 " : "") + day + " 일정 " + items.size() + "건");
        return button;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** 선택한 날짜의 일정에 과목과 상태를 표시하고 상세 창을 연결한다. */
    private JPanel activityCard(Item item) {
        JPanel card = section(new BorderLayout(0, 5), 0);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), new EmptyBorder(8, 0, 8, 0)));
        JPanel text = stack();
        text.add(label((item.calendarDay().format(DAY) + " " + timeLabel(item)).stripTrailing(), 11, Font.PLAIN, MUTED));
        text.add(Box.createVerticalStrut(2));
        text.add(agendaText(item.title(), 13, MEDIUM, INK));
        text.add(Box.createVerticalStrut(2));
        text.add(agendaText(data.courseName(item.courseId()), 11, Font.PLAIN, MUTED));
        card.add(text, BorderLayout.NORTH);

        String stateText = item.noticeExam() != null ? "시험 공지" : item.isPersonalSchedule() ? "직접 추가 · " + item.kind().label
                : item.kind() == Kind.EXAM ? "시험" : item.displayState().label;
        JLabel state = statusLabel(stateText,
                item.kind() == Kind.EXAM || item.noticeExam() != null ? GOLD : item.displayState() == State.SUBMITTED ? GREEN : MUTED);
        card.add(bar(state, button("상세", () -> dashboard.showItem(item))), BorderLayout.SOUTH);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, card.getPreferredSize().height));
        return card;
    }

    private JTextArea agendaText(String value, int size, int weight, Color color) {
        JTextArea text = prose(value, 0, 0);
        text.setFont(type(size, weight));
        text.setForeground(color);
        text.setSize(agendaTextWidth, Short.MAX_VALUE);
        Dimension preferred = text.getPreferredSize();
        text.setPreferredSize(new Dimension(agendaTextWidth, preferred.height));
        text.setAlignmentX(Component.LEFT_ALIGNMENT);
        return text;
    }
}
