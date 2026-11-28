package campuspet;

import javax.swing.*;
import java.awt.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static campuspet.AcademicData.*;
import static campuspet.Theme.*;

final class EntryForms {
    private static final int WIDTH = 490;
    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT);

    static AttendanceRules attendanceRules(Component owner, Course course, AttendanceRules current) {
        if (current == null) current = new AttendanceRules(null, null, null, null, null);
        JTextField periods = ruleField(current.totalPeriods(), course.totalPeriods());
        JTextField points = ruleField(current.points(), course.points());
        JTextField absence = ruleField(current.absenceDeduction(), course.absenceDeduction());
        JTextField late = ruleField(current.lateDeduction(), course.lateDeduction());
        JTextField early = ruleField(current.earlyDeduction(), course.earlyDeduction());
        JPanel fields = section(new GridBagLayout(), 0);
        add(fields, "학기 총 수업 교시", periods);
        add(fields, "출결 만점", points);
        add(fields, "결석 1교시 감점", absence);
        add(fields, "지각 1교시 감점", late);
        add(fields, "조퇴 1교시 감점", early);
        return confirm(owner, "출결 계산 기준", course.name() + " · 빈칸은 학교 기준을 사용합니다.", fields, periods,
                () -> new AttendanceRules(periodCount(periods), decimal(points), decimal(absence), decimal(late), decimal(early)));
    }

    static Item schedule(Component owner, List<Course> courses, LocalDate selected, Item current) {
        JComboBox<Course> course = new JComboBox<>(courses.toArray(Course[]::new));
        JComboBox<Kind> kind = new JComboBox<>(new Kind[]{Kind.EXAM, Kind.ASSIGNMENT});
        if (current != null) {
            courses.stream().filter(entry -> entry.id().equals(current.courseId())).findFirst().ifPresent(course::setSelectedItem);
            kind.setSelectedItem(current.kind());
        }
        coursePicker(course, 146, 300);
        JTextField name = field(current == null ? "" : current.title());
        JTextField date = field(current == null ? selected : current.due().toLocalDate());
        JTextField time = field(current == null ? "" : current.due().format(DateTimeFormatter.ofPattern("HH:mm")));
        time.putClientProperty("JTextField.placeholderText", "HH:mm");
        JPanel when = bar(date, time);
        time.setColumns(5);
        date.setColumns(10);
        time.getAccessibleContext().setAccessibleName("시각");
        JTextArea memo = new JTextArea(current == null ? "" : current.detail(), 3, 22);
        memo.setLineWrap(true);
        memo.setWrapStyleWord(true);

        JPanel fields = section(new GridBagLayout(), 0);
        add(fields, "제목", name);
        add(fields, "과목", course);
        add(fields, "종류", kind);
        add(fields, "날짜 · 시각", when).setLabelFor(date);
        add(fields, "메모", new JScrollPane(memo)).setLabelFor(memo);
        return confirm(owner, current == null ? "일정 추가" : "일정 수정",
                "직접 추가한 일정은 이 기기의 캘린더에 표시됩니다.", fields, name, () -> {
                    String title = name.getText().strip();
                    if (title.isEmpty()) throw new IllegalArgumentException("제목을 입력해 주세요.");
                    if (title.length() > 160) throw new IllegalArgumentException("제목은 160자 이내로 입력해 주세요.");
                    LocalDateTime due = scheduleTime(date.getText(), time.getText());
                    Course chosen = (Course) course.getSelectedItem();
                    Kind type = (Kind) kind.getSelectedItem();
                    if (chosen == null || type == null) throw new IllegalArgumentException("과목과 종류를 선택해 주세요.");
                    boolean sameKind = current != null && current.kind() == type;
                    return new Item(current == null ? UUID.randomUUID().toString() : current.id(), chosen.id(), type,
                            title, due, sameKind ? current.state() : State.UNKNOWN, sameKind ? current.submittedAt() : null,
                            null, memo.getText().strip(), current == null ? "" : current.url(), now());
                });
    }

    static LocalDateTime scheduleTime(String date, String time) {
        try {
            return LocalDateTime.parse(date.strip() + " " + time.strip(), DATE_TIME);
        } catch (DateTimeParseException ignored) {
            throw new IllegalArgumentException("날짜와 시각을 yyyy-MM-dd, HH:mm 형식으로 입력해 주세요.");
        }
    }

    private static JTextField field(Object value) {
        return new JTextField(value == null ? "" : value.toString(), 18);
    }

    private static JTextField ruleField(Object value, Object schoolValue) {
        JTextField field = field(value);
        if (schoolValue != null) field.putClientProperty("JTextField.placeholderText", "학교 기준 " + schoolValue);
        return field;
    }

    private static JLabel add(JPanel panel, String title, JComponent field) {
        int row = panel.getComponentCount() / 2;
        JLabel label = label(title, 13, MEDIUM, INK);
        label.setLabelFor(field);
        panel.add(label, new GridBagConstraints(0, row, 1, 1, 0, 0, GridBagConstraints.LINE_START,
                GridBagConstraints.NONE, new Insets(4, 0, 4, INSET), 0, 0));
        panel.add(field, new GridBagConstraints(1, row, 1, 1, 1, 0, GridBagConstraints.LINE_START,
                GridBagConstraints.HORIZONTAL, new Insets(4, 0, 4, 0), 0, 0));
        return label;
    }

    private static <T> T confirm(Component owner, String title, String hint, JPanel fields, JComponent initial,
                                 Supplier<T> validate) {
        JPanel content = section(new BorderLayout(0, 10), 0);
        JTextArea intro = prose(hint, 0, 0);
        intro.setFont(type(13, Font.PLAIN));
        intro.setForeground(MUTED);
        intro.setSize(WIDTH - 2 * AppDialog.PADDING - 12, Short.MAX_VALUE);
        content.add(intro, BorderLayout.NORTH);
        JScrollPane form = scroll(fields);
        form.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        content.add(form, BorderLayout.CENTER);
        JLabel error = label(" ", 13, Font.PLAIN, RED);
        content.add(error, BorderLayout.SOUTH);
        var result = new AtomicReference<T>();
        var popup = new AppDialog(owner, title, WIDTH, content);
        JButton save = primary("저장", () -> {
            try {
                result.set(validate.get());
                popup.dispose();
            } catch (IllegalArgumentException failure) {
                error.setText(failure.getMessage());
            }
        });
        popup.actions(null, save, popup.closeButton("취소"));
        popup.open(initial);
        return result.get();
    }

    private static Integer periodCount(JTextField field) {
        String text = field.getText().strip();
        if (text.isEmpty()) return null;
        try {
            int count = Integer.parseInt(text);
            if (count >= 1 && count <= 2000) return count;
        } catch (NumberFormatException ignored) {}
        throw new IllegalArgumentException("학기 총 수업 교시는 1~2000 사이의 정수로 입력해 주세요.");
    }

    private static BigDecimal decimal(JTextField field) {
        String text = field.getText().strip();
        if (text.isEmpty()) return null;
        if (!text.matches("[0-9]{1,4}(\\.[0-9]{1,4})?")) {
            throw new IllegalArgumentException("배점과 감점은 0 이상의 숫자로 입력해 주세요.");
        }
        return new BigDecimal(text);
    }

    private EntryForms() {}
}
