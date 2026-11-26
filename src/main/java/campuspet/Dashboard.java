package campuspet;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static campuspet.AcademicData.*;
import static campuspet.Theme.*;

final class Dashboard extends JFrame {
    private enum Page {
        CALENDAR("캘린더", "과제와 시험 일정을 날짜별로 확인하세요."),
        ATTENDANCE("출결", "수강 과목별 기록과 확인 가능한 출결 기준을 봅니다."),
        VIDEOS("온라인 강의", "마감 순으로 남은 차시와 시청 진도를 확인하세요."),
        NOTICES("공지", "시험·과제 안내와 수정된 정보를 확인하세요.");

        final String label;
        final String description;
        Page(String label, String description) { this.label = label; this.description = description; }
    }

    private final CampusPet app;
    private final JLabel pageTitle = label("", 31, Font.BOLD, INK);
    private final JLabel subtitle = label("", 13, Font.PLAIN, MUTED);
    private final JLabel status = label("로컬 기록을 여는 중…", 12, Font.PLAIN, MUTED);
    private final JPanel body = new JPanel(new BorderLayout());
    private final Map<Page, JButton> navigation = new EnumMap<>(Page.class);
    private final CalendarPage calendar;
    private final JButton connect;
    private AcademicStore.Snapshot data;
    private Page page = Page.CALENDAR;
    private String selectedCourse;
    private boolean schoolBusy;

    Dashboard(CampusPet app) {
        super("캠퍼스 펫");
        this.app = app;
        setDefaultCloseOperation(HIDE_ON_CLOSE);
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(1130, screen.width - 30), Math.min(735, screen.height - 24));
        setMinimumSize(new Dimension(Math.min(950, screen.width - 30), Math.min(625, screen.height - 24)));
        setLocationRelativeTo(null);
        calendar = new CalendarPage(this);
        connect = primary("학교 연결", this::schoolDialog);

        JPanel root = new JPanel(new BorderLayout());
        root.add(sidebar(), BorderLayout.WEST);
        JPanel main = new JPanel(new BorderLayout(0, 13));
        main.setBorder(new EmptyBorder(20, 22, 15, 22));
        main.add(header(), BorderLayout.NORTH);
        main.add(body, BorderLayout.CENTER);
        main.add(status, BorderLayout.SOUTH);
        root.add(main, BorderLayout.CENTER);
        setContentPane(root);
        navigate(Page.CALENDAR);
    }

    private JPanel sidebar() {
        JPanel side = new JPanel(new BorderLayout(0, 20));
        side.setPreferredSize(new Dimension(178, 0));
        side.setBackground(DARK);
        side.setBorder(new EmptyBorder(22, 15, 16, 15));
        JPanel identity = stack();
        identity.add(label("캠퍼스 펫", 21, Font.BOLD, Color.WHITE));
        identity.add(Box.createVerticalStrut(4));
        identity.add(label("한국공학대학교", 12, Font.PLAIN, LIGHT_INK));
        side.add(identity, BorderLayout.NORTH);

        JPanel menu = stack();
        for (Page destination : Page.values()) {
            JButton button = menuButton(destination.label, () -> navigate(destination));
            navigation.put(destination, button);
            menu.add(button);
            menu.add(Box.createVerticalStrut(5));
        }
        side.add(menu, BorderLayout.CENTER);

        JPanel bottom = stack();
        bottom.add(menuButton("펫 사진 설정", this::petSettings));
        bottom.add(Box.createVerticalStrut(5));
        bottom.add(menuButton("앱 종료", app::exit));
        side.add(bottom, BorderLayout.SOUTH);
        return side;
    }

    private static JButton menuButton(String title, Runnable onClick) {
        JButton button = button(title, onClick);
        button.setHorizontalAlignment(SwingConstants.LEFT);
        button.setForeground(LIGHT_INK);
        button.setBackground(DARK);
        button.setBorderPainted(false);
        button.setMaximumSize(new Dimension(Integer.MAX_VALUE, 41));
        return button;
    }

    private JPanel header() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JPanel heading = stack();
        heading.add(pageTitle);
        heading.add(Box.createVerticalStrut(4));
        heading.add(subtitle);
        header.add(heading, BorderLayout.WEST);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 3));
        actions.setOpaque(false);
        actions.add(pill(today().format(DateTimeFormatter.ofPattern("M월 d일")) + " " + weekday(today()), GREEN, MINT));
        actions.add(connect);
        header.add(actions, BorderLayout.EAST);
        return header;
    }

    void setData(AcademicStore.Snapshot snapshot) {
        data = snapshot;
        calendar.setData(snapshot);
        render();
        if (!schoolBusy) setStatus(!data.schoolStatus().isBlank() ? data.schoolStatus() : data.courses().isEmpty()
                ? "학교 연결로 기록을 가져오거나 과목을 직접 추가할 수 있습니다." : "저장된 학사 기록을 표시합니다.");
    }

    void setStatus(String text) { status.setText(text); }

    void selectCalendar() { navigate(Page.CALENDAR); }

    void setSchoolBusy(boolean busy) {
        schoolBusy = busy;
        connect.setEnabled(!busy);
        connect.setText(busy ? "가져오는 중…" : app.hasSchoolSession() ? "학교 기록 갱신" : "학교 연결");
    }

    private void navigate(Page destination) {
        page = destination;
        pageTitle.setText(page.label);
        subtitle.setText(page.description);
        navigation.forEach((key, button) -> {
            button.setBackground(key == page ? GREEN : DARK);
            button.setForeground(key == page ? Color.WHITE : LIGHT_INK);
        });
        render();
    }

    private void render() {
        body.removeAll();
        JComponent contents = switch (page) {
            case CALENDAR -> calendar;
            case ATTENDANCE -> attendancePage();
            case VIDEOS -> itemPage(Kind.VIDEO);
            case NOTICES -> itemPage(Kind.NOTICE);
        };
        body.add(contents, BorderLayout.CENTER);
        body.revalidate();
        body.repaint();
    }

    private JPanel attendancePage() {
        JPanel page = card(new BorderLayout(0, 11), 16);
        List<Course> courses = data == null ? List.of() : data.courses();
        JButton add = primary("과목 추가", () -> editCourse(null));
        if (courses.isEmpty()) {
            page.add(row(8, add), BorderLayout.NORTH);
            page.add(label("출결을 볼 과목을 먼저 가져오거나 추가하세요.", 14, Font.PLAIN, MUTED), BorderLayout.CENTER);
            return page;
        }

        JComboBox<Course> selection = new JComboBox<>(courses.toArray(Course[]::new));
        selection.getAccessibleContext().setAccessibleName("과목 선택");
        courses.stream().filter(course -> course.id().equals(selectedCourse)).findFirst().ifPresent(selection::setSelectedItem);
        Course course = (Course) selection.getSelectedItem();
        selectedCourse = course.id();
        selection.addActionListener(ignored -> {
            selectedCourse = ((Course) selection.getSelectedItem()).id();
            render();
        });

        JPanel heading = stack();
        JPanel buttons = row(7, selection, button("출결 배점", () -> editCourse(course)),
                button("출결 기록 추가", () -> editMark(course, null)), add);
        buttons.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.add(buttons);
        heading.add(Box.createVerticalStrut(12));
        List<Attendance> marks = data.attendance().stream().filter(mark -> mark.courseId().equals(course.id())).toList();
        AttendanceTotals official = data.electronic().get(course.id());
        AttendanceSummary result = official == null ? summarize(course, marks) : summarize(course, official);
        String score = result.score() == null ? "확인 필요" : result.score().stripTrailingZeros().toPlainString() + "점";
        String limit = result.untilF() == null ? "확인 필요" : result.untilF() == 0 ? "기준 도달" : result.untilF() + "교시";
        JPanel metrics = new JPanel(new GridLayout(1, 4, 10, 0));
        metrics.setOpaque(false);
        metrics.setAlignmentX(Component.LEFT_ALIGNMENT);
        metrics.add(metric("계획서 출결 배점", course.points() == null ? "확인 필요" : course.points().stripTrailingZeros().toPlainString() + "점"));
        metrics.add(metric("출결 예상 점수", score));
        metrics.add(metric("기록된 결석", official == null && marks.isEmpty() ? "확인 필요" : result.absences() + "교시"));
        metrics.add(metric("F 기준까지", limit));
        heading.add(metrics);
        if (official != null) {
            heading.add(Box.createVerticalStrut(8));
            String summary = "출석 " + official.present() + " · 지각 " + official.late()
                    + " · 조퇴 " + official.early() + " · 결석 " + official.absent();
            JPanel electronicRow = row(6, pill("학교 전자출결", GREEN, MINT), label(summary, 13, Font.BOLD, INK));
            electronicRow.setAlignmentX(Component.LEFT_ALIGNMENT);
            heading.add(electronicRow);
        }
        SchoolSync.OnlineAttendance online = data.online().get(course.id());
        if (online != null) {
            heading.add(Box.createVerticalStrut(8));
            JPanel onlineRow = row(6, pill("e-Class 출석", GREEN, MINT), label(online.counts(), 13, Font.BOLD, INK),
                    button("e-Class 기록 열기", () -> app.browse(online.source())));
            onlineRow.setAlignmentX(Component.LEFT_ALIGNMENT);
            heading.add(onlineRow);
        }
        page.add(heading, BorderLayout.NORTH);

        JTable table = table(new String[]{"수업일", "교시", "직접 입력한 기록"},
                marks.stream().map(mark -> new Object[]{mark.date(), mark.period(), mark.mark()}).toList());
        doubleClick(table, () -> {
            int index = table.getSelectedRow();
            if (index >= 0) editMark(course, marks.get(index));
        });
        if (!marks.isEmpty() || official == null) page.add(scroll(table), BorderLayout.CENTER);
        String note = official == null && marks.isEmpty() ? "전자출결 기록이 필요합니다."
                : "F 기준은 " + (course.totalPeriods() == null ? "총 수업 교시 확인 후 표시" : "계획서 기준 총 " + course.totalPeriods() + "교시")
                + " · 점수에는 과목별 감점 규칙이 필요합니다.";
        JPanel footer = row(7, label(note, 12, Font.PLAIN, MUTED));
        if (!course.syllabusUrl().isBlank()) footer.add(button("강의계획서 열기", () -> app.browse(course.syllabusUrl())));
        footer.add(button("학교 전자출결", () -> app.browse(campuspet.school.SchoolBrowser.ATTENDANCE)));
        page.add(footer, BorderLayout.SOUTH);
        return page;
    }

    private static JPanel metric(String title, String value) {
        JPanel panel = card(new BorderLayout(0, 4), 12);
        panel.add(label(title, 11, Font.BOLD, MUTED), BorderLayout.NORTH);
        panel.add(label(value, 22, Font.BOLD, INK), BorderLayout.CENTER);
        return panel;
    }

    private JPanel itemPage(Kind kind) {
        boolean videos = kind == Kind.VIDEO;
        JPanel page = card(new BorderLayout(0, 12), 16);
        JCheckBox unfinished = new JCheckBox("남은 강의만", true);
        unfinished.setOpaque(false);
        List<Item> candidates = data == null ? List.of() : data.items().stream()
                .filter(item -> videos ? item.kind() == Kind.VIDEO : item.kind() != Kind.VIDEO)
                .filter(item -> videos || item.kind() == Kind.NOTICE || item.kind() == Kind.EXAM || !item.detail().isBlank())
                .toList();
        JScrollPane listArea = scroll(new JPanel());
        JButton add = primary(videos ? "강의 추가" : "공지 추가", () -> editItem(null, kind));
        JPanel controls = row(8, add);
        if (videos) controls.add(unfinished);
        page.add(controls, BorderLayout.NORTH);
        page.add(listArea, BorderLayout.CENTER);
        JPanel actions = row(7);
        page.add(actions, BorderLayout.SOUTH);
        Runnable list = () -> {
            List<Item> visible = videos && unfinished.isSelected() ? candidates.stream().filter(Item::needsAction).toList() : candidates;
            String[] columns = videos ? new String[]{"과목", "차시", "학습 마감", "진도", "상태"}
                    : new String[]{"과목", "종류", "제목", "마감·시험 일시", "변경"};
            var rows = visible.stream().map(item -> videos
                    ? new Object[]{data.courseName(item.courseId()), item.title(), EntryForms.format(item.due()),
                    item.progress() == null ? "—" : item.progress() + "%", item.state()}
                    : new Object[]{data.courseName(item.courseId()), item.kind(), item.title(),
                    EntryForms.format(item.due()), hasRevision(item) ? "변경" : ""}).toList();
            JTable table = table(columns, rows);
            table.getColumnModel().getColumn(videos ? 1 : 2).setPreferredWidth(250);
            listArea.setViewportView(table);
            Runnable detail = () -> {
                int index = table.getSelectedRow();
                if (index >= 0) showItem(visible.get(index));
            };
            actions.removeAll();
            if (visible.isEmpty()) actions.add(label(videos ? "표시할 강의가 없습니다." : "표시할 공지가 없습니다.", 12, Font.PLAIN, MUTED));
            else {
                actions.add(button("선택 항목 상세", detail));
                table.setRowSelectionInterval(0, 0);
                doubleClick(table, detail);
            }
            actions.revalidate();
            actions.repaint();
        };
        unfinished.addActionListener(ignored -> list.run());
        list.run();
        return page;
    }

    private boolean hasRevision(Item item) {
        return data.revisions().stream().anyMatch(revision -> revision.itemId().equals(item.id()));
    }

    void showItem(Item item) {
        StringBuilder text = new StringBuilder(data.courseName(item.courseId())).append(" · ").append(item.kind());
        if (item.due() != null) text.append("\n날짜·마감  ").append(EntryForms.format(item.due()));
        if (item.kind() == Kind.ASSIGNMENT || item.kind() == Kind.VIDEO) text.append("\n상태  ").append(item.displayState());
        if (item.submittedAt() != null) text.append("\n제출 시각  ").append(EntryForms.format(item.submittedAt()));
        if (item.progress() != null) text.append("\n진도  ").append(item.progress()).append('%');
        if (!item.detail().isBlank()) text.append("\n\n").append(item.detail());
        for (Revision revision : data.revisions()) {
            if (!revision.itemId().equals(item.id())) continue;
            text.append("\n\n이전 내용 · ").append(EntryForms.format(revision.changedAt())).append('\n').append(revision.previousTitle());
            if (revision.previousDue() != null) text.append("\n이전 마감  ").append(EntryForms.format(revision.previousDue()));
            if (!revision.previousDetail().isBlank()) text.append('\n').append(revision.previousDetail());
        }
        JTextArea source = new JTextArea(text.toString(), 12, 42);
        source.setEditable(false);
        source.setLineWrap(true);
        source.setWrapStyleWord(true);
        source.setCaretPosition(0);
        List<String> options = new java.util.ArrayList<>();
        if (!item.url().isBlank()) options.add("원본 열기");
        options.addAll(List.of("수정", "삭제", "닫기"));
        int selected = JOptionPane.showOptionDialog(this, new JScrollPane(source), item.title(),
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options.toArray(), "닫기");
        if (selected < 0) return;
        switch (options.get(selected)) {
            case "원본 열기" -> app.browse(item.url());
            case "수정" -> editItem(item, item.kind());
            case "삭제" -> app.delete(item);
            default -> { }
        }
    }

    void editItem(Item item, Kind kind) {
        if (data == null) return;
        if (data.courses().isEmpty()) {
            JOptionPane.showMessageDialog(this, "일정을 연결할 과목을 먼저 추가해 주세요.");
            editCourse(null);
            return;
        }
        Item updated = EntryForms.item(this, data.courses(), item, kind, calendar.selectedDay());
        if (updated != null) app.save(updated);
    }

    private void editCourse(Course course) {
        if (data == null) return;
        Course updated = EntryForms.course(this, course);
        if (updated != null) {
            selectedCourse = updated.id();
            app.save(updated);
        }
    }

    private void editMark(Course course, Attendance mark) {
        Attendance updated = EntryForms.attendance(this, course, mark);
        if (updated != null) app.save(updated);
    }

    private void petSettings() {
        String[] options = {"사진 선택", "기본 캐릭터", "닫기"};
        int selected = JOptionPane.showOptionDialog(this, "사진을 화면 위에 띄울 캐릭터로 사용할 수 있습니다.", "펫 사진 설정",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (selected == 0) app.choosePhoto();
        if (selected == 1) app.resetPhoto();
    }

    private void schoolDialog() {
        if (app.hasSchoolSession()) {
            app.syncSchool(null, null);
            return;
        }
        JTextField id = new JTextField(22);
        JPasswordField password = new JPasswordField(22);
        JPanel fields = stack();
        fields.add(label("한국공학대 포털 계정", 17, Font.BOLD, INK));
        fields.add(Box.createVerticalStrut(8));
        for (Component entry : List.of(new JLabel("학번"), id, Box.createVerticalStrut(5),
                new JLabel("비밀번호"), password)) {
            if (entry instanceof JComponent component) component.setAlignmentX(Component.LEFT_ALIGNMENT);
            fields.add(entry);
        }
        String[] options = {"로그인 및 가져오기", "포털 열기", "닫기"};
        int action = JOptionPane.showOptionDialog(this, fields, "학교 연결", JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (action == 0) {
            char[] secret = password.getPassword();
            password.setText("");
            app.syncSchool(id.getText().strip(), secret);
        } else if (action == 1) {
            app.browse(PORTAL.toString());
        }
    }

    private static JTable table(String[] columns, List<Object[]> rows) {
        JTable table = new JTable(new DefaultTableModel(rows.toArray(Object[][]::new), columns) {
            @Override
            public boolean isCellEditable(int row, int column) { return false; }
        });
        table.setRowHeight(41);
        table.setFillsViewportHeight(true);
        table.setShowGrid(false);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                           boolean focused, int row, int column) {
                super.getTableCellRendererComponent(table, value, selected, focused, row, column);
                putClientProperty("html.disable", true);
                setBorder(new EmptyBorder(0, 9, 0, 8));
                if (!selected) setBackground(row % 2 == 0 ? CARD : Color.decode("#F5F8F5"));
                return this;
            }
        });
        return table;
    }

    private static void doubleClick(JTable table, Runnable action) {
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2) action.run();
            }
        });
        table.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "showDetails");
        table.getActionMap().put("showDetails", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) { action.run(); }
        });
    }
}
