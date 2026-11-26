package campuspet;

import javax.swing.*;
import java.awt.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static campuspet.AcademicData.*;

final class EntryForms {
    static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    static Course course(Component owner, Course current) {
        JTextField name = field(current == null ? "" : current.name());
        JTextField periods = field(current == null ? "" : current.totalPeriods());
        JTextField max = field(current == null ? "" : current.points());
        JTextField absence = field(current == null ? "" : current.absenceDeduction());
        JTextField late = field(current == null ? "" : current.lateDeduction());
        JTextField early = field(current == null ? "" : current.earlyDeduction());
        JTextField syllabus = field(current == null ? "" : current.syllabusUrl());
        syllabus.putClientProperty("JTextField.placeholderText", "https://…");

        JPanel rows = fields();
        add(rows, "과목명", name);
        add(rows, "학기 총 수업 교시", periods);
        add(rows, "출결 만점", max);
        add(rows, "결석 1교시 감점", absence);
        add(rows, "지각 1교시 감점", late);
        add(rows, "조퇴 1교시 감점", early);
        add(rows, "강의계획서 링크", syllabus);
        add(rows, "", new JLabel("계획서에서 확인한 규칙을 입력하세요. 모르는 값은 비워 둡니다."));
        return confirm(owner, current == null ? "과목 추가" : "출결 배점 편집", rows,
                () -> new Course(current == null ? id() : current.id(), required(name, "과목명"),
                        integer(periods, "학기 총 수업 교시", 1, 2000), decimal(max), decimal(absence),
                        decimal(late), decimal(early), link(syllabus)));
    }

    static Attendance attendance(Component owner, Course course, Attendance current) {
        JTextField date = field(current == null ? today() : current.date());
        JTextField period = field(current == null ? "1" : current.period());
        JComboBox<Mark> mark = new JComboBox<>(Mark.values());
        if (current != null) mark.setSelectedItem(current.mark());

        JPanel rows = fields();
        add(rows, "날짜", date);
        add(rows, "교시", period);
        add(rows, "전자출결 상태", mark);
        return confirm(owner, course.name() + " · 출결 기록", rows, () -> {
            Integer value = integer(period, "교시", 1, 100);
            if (value == null) throw new IllegalArgumentException("교시를 입력해 주세요.");
            LocalDate day;
            try {
                day = LocalDate.parse(date.getText().strip());
            } catch (DateTimeParseException ignored) {
                throw new IllegalArgumentException("날짜를 yyyy-MM-dd 형식으로 입력해 주세요.");
            }
            return new Attendance(current == null ? id() : current.id(), course.id(), day, value,
                    (Mark) mark.getSelectedItem());
        });
    }

    static Item item(Component owner, List<Course> courses, Item current, Kind defaultKind, LocalDate day) {
        JComboBox<Course> course = new JComboBox<>(courses.toArray(Course[]::new));
        JComboBox<Kind> kind = new JComboBox<>(Kind.values());
        kind.setSelectedItem(current == null ? defaultKind : current.kind());
        if (current != null) {
            courses.stream().filter(entry -> entry.id().equals(current.courseId())).findFirst()
                    .ifPresent(course::setSelectedItem);
        }

        JTextField title = field(current == null ? "" : current.title());
        JTextField due = field(current == null ? (defaultKind == Kind.NOTICE ? "" : day + " 23:59") : format(current.due()));
        JTextField submittedAt = field(current == null ? "" : format(current.submittedAt()));
        JTextField progress = field(current == null ? "" : current.progress());
        JTextField url = field(current == null ? "" : current.url());
        JTextArea detail = new JTextArea(current == null ? "" : current.detail(), 4, 26);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        JComboBox<State> state = new JComboBox<>();
        Runnable adjust = () -> {
            Kind selected = (Kind) kind.getSelectedItem();
            boolean assignment = selected == Kind.ASSIGNMENT;
            boolean video = selected == Kind.VIDEO;
            State[] choices = assignment ? new State[]{State.UNKNOWN, State.NOT_SUBMITTED, State.SUBMITTED}
                    : video ? new State[]{State.NOT_WATCHED, State.WATCHING, State.WATCHED, State.UNKNOWN}
                    : new State[]{State.UNKNOWN};
            state.setModel(new DefaultComboBoxModel<>(choices));
            if (current != null && selected == current.kind()) state.setSelectedItem(current.state());
            state.setEnabled(assignment || video);
            submittedAt.setEnabled(assignment);
            progress.setEnabled(video);
        };
        adjust.run();
        kind.addActionListener(event -> adjust.run());
        due.putClientProperty("JTextField.placeholderText", "yyyy-MM-dd HH:mm");
        submittedAt.putClientProperty("JTextField.placeholderText", "yyyy-MM-dd HH:mm");
        url.putClientProperty("JTextField.placeholderText", "e-Class 원본 주소");

        JPanel rows = fields();
        add(rows, "과목", course);
        add(rows, "종류", kind);
        add(rows, "제목", title);
        add(rows, "날짜·마감 시각", due);
        add(rows, "상태", state);
        add(rows, "실제 제출 시각", submittedAt);
        add(rows, "진도율 (%)", progress);
        add(rows, "원본 링크", url);
        add(rows, "내용", new JScrollPane(detail));
        return confirm(owner, current == null ? "일정·공지 추가" : "일정·공지 수정", rows, () -> {
            Kind selected = (Kind) kind.getSelectedItem();
            Course selectedCourse = (Course) course.getSelectedItem();
            return new Item(current == null ? id() : current.id(), selectedCourse.id(), selected,
                    required(title, "제목"), dateTime(due), (State) state.getSelectedItem(),
                    selected == Kind.ASSIGNMENT ? dateTime(submittedAt) : null,
                    selected == Kind.VIDEO ? integer(progress, "진도율", 0, 100) : null,
                    detail.getText().strip(), link(url), now());
        });
    }

    private static JTextField field(Object initial) {
        return new JTextField(initial == null ? "" : initial.toString(), 25);
    }

    private static JPanel fields() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(4, 4, 6, 4));
        return panel;
    }

    private static void add(JPanel panel, String title, JComponent field) {
        int row = panel.getComponentCount() / 2;
        JLabel label = new JLabel(title);
        label.setLabelFor(field);
        panel.add(label, new GridBagConstraints(0, row, 1, 1, 0, 0, GridBagConstraints.LINE_START,
                GridBagConstraints.NONE, new Insets(5, 0, 5, 14), 0, 0));
        panel.add(field, new GridBagConstraints(1, row, 1, 1, 1, 0, GridBagConstraints.LINE_START,
                GridBagConstraints.HORIZONTAL, new Insets(5, 0, 5, 0), 0, 0));
    }

    private static <T> T confirm(Component owner, String title, JPanel fields, Supplier<T> validate) {
        while (JOptionPane.showConfirmDialog(owner, fields, title, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                return validate.get();
            } catch (IllegalArgumentException failure) {
                JOptionPane.showMessageDialog(owner, failure.getMessage(), title, JOptionPane.WARNING_MESSAGE);
            }
        }
        return null;
    }

    private static String required(JTextField field, String name) {
        String value = field.getText().strip();
        if (value.isEmpty()) throw new IllegalArgumentException(name + "을(를) 입력해 주세요.");
        return value;
    }

    private static Integer integer(JTextField field, String name, int min, int max) {
        String value = field.getText().strip();
        if (value.isEmpty()) return null;
        try {
            int parsed = Integer.parseInt(value);
            if (parsed >= min && parsed <= max) return parsed;
        } catch (NumberFormatException ignored) {}
        throw new IllegalArgumentException(name + "은(는) " + min + "~" + max + " 사이의 정수여야 합니다.");
    }

    private static BigDecimal decimal(JTextField field) {
        String value = field.getText().strip();
        if (value.isEmpty()) return null;
        if (!value.matches("[0-9]{1,4}(\\.[0-9]{1,4})?")) {
            throw new IllegalArgumentException("배점과 감점은 0 이상의 숫자로 입력해 주세요.");
        }
        return new BigDecimal(value);
    }

    private static String link(JTextField field) {
        String value = field.getText().strip();
        if (!value.isEmpty()) CampusPet.schoolLink(value);
        return value;
    }

    private static LocalDateTime dateTime(JTextField field) {
        String value = field.getText().strip();
        if (value.isEmpty()) return null;
        try {
            return LocalDateTime.parse(value.replace(' ', 'T'));
        } catch (DateTimeParseException ignored) {
            throw new IllegalArgumentException("시각을 yyyy-MM-dd HH:mm 형식으로 입력해 주세요.");
        }
    }

    static String format(LocalDateTime date) { return date == null ? "" : DATE_TIME.format(date); }

    private static String id() { return UUID.randomUUID().toString(); }

    private EntryForms() {}
}
