package campuspet;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.ui.FlatLineBorder;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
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
    private static final int MASTHEAD = 48;
    private static final int SIDEBAR_WIDTH = 200;
    private enum Page {
        CALENDAR("캘린더", Glyph.CALENDAR),
        ATTENDANCE("출결", Glyph.ATTENDANCE),
        VIDEOS("온라인 강의", Glyph.VIDEO),
        NOTICES("공지", Glyph.NOTICE);

        final String label;
        final Glyph icon;
        Page(String label, Glyph icon) { this.label = label; this.icon = icon; }
    }

    private final CampusPet app;
    private final JLabel pageTitle = label("", 30, Font.BOLD, INK);
    private final JLabel status = label("로컬 기록을 여는 중…", 12, Font.PLAIN, MUTED);
    private final JPanel body = new JPanel(new BorderLayout());
    private final Map<Page, JToggleButton> navigation = new EnumMap<>(Page.class);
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
        setSize(Math.min(1260, screen.width - 30), Math.min(820, screen.height - 24));
        setMinimumSize(new Dimension(Math.min(950, screen.width - 30), Math.min(625, screen.height - 24)));
        setLocationRelativeTo(null);
        calendar = new CalendarPage(this);
        connect = primary("학교 연결", Glyph.LINK, this::schoolDialog);

        JRootPane window = getRootPane();
        window.putClientProperty(FlatClientProperties.FULL_WINDOW_CONTENT, true);
        window.putClientProperty(FlatClientProperties.TITLE_BAR_SHOW_ICON, false);
        window.putClientProperty(FlatClientProperties.TITLE_BAR_SHOW_TITLE, false);
        window.putClientProperty(FlatClientProperties.TITLE_BAR_BACKGROUND, SURFACE);
        window.putClientProperty(FlatClientProperties.TITLE_BAR_FOREGROUND, INK);
        window.putClientProperty(FlatClientProperties.TITLE_BAR_HEIGHT, MASTHEAD);

        JPanel root = new JPanel(new BorderLayout());
        root.add(masthead(), BorderLayout.NORTH);
        JPanel workspace = section(new BorderLayout(), 0);
        workspace.add(sidebar(), BorderLayout.WEST);
        JPanel main = new JPanel(new BorderLayout(0, GUTTER));
        main.setBorder(new EmptyBorder(20, FRAME, 12, FRAME));
        status.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, LINE), new EmptyBorder(8, 0, 0, 0)));
        main.add(pageTitle, BorderLayout.NORTH);
        main.add(body, BorderLayout.CENTER);
        main.add(status, BorderLayout.SOUTH);
        workspace.add(main, BorderLayout.CENTER);
        root.add(workspace, BorderLayout.CENTER);
        setContentPane(root);
        navigate(Page.CALENDAR);
    }

    private JPanel masthead() {
        JLabel mark = new JLabel(Glyph.CAMPUS, SwingConstants.CENTER);
        mark.setForeground(Color.WHITE);
        JPanel tile = surface(new BorderLayout(), 0);
        tile.setBackground(BLUE);
        tile.setBorder(new FlatLineBorder(new Insets(0, 0, 0, 0), BLUE, 1, 10));
        tile.setPreferredSize(new Dimension(28, 28));
        tile.add(mark);
        JLabel school = label("한국공학대학교", 13, Font.PLAIN, MUTED);
        school.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 1, 0, 0, LINE), new EmptyBorder(0, 12, 0, 0)));
        JPanel brand = row(12, tile, label("캠퍼스 펫", 15, Font.BOLD, INK), school);
        brand.putClientProperty(FlatClientProperties.COMPONENT_TITLE_BAR_CAPTION, true);

        JLabel date = label(today().format(DateTimeFormatter.ofPattern("M월 d일")) + " " + weekday(today()) + "요일",
                13, Font.PLAIN, MUTED);
        JPanel windowButtons = section(new BorderLayout(), 0);
        windowButtons.putClientProperty(FlatClientProperties.FULL_WINDOW_CONTENT_BUTTONS_PLACEHOLDER, "win horizontal");
        JPanel actions = row(12, date, connect, windowButtons);
        JPanel strip = bar(brand, actions);
        strip.setOpaque(true);
        strip.setBackground(SURFACE);
        strip.setPreferredSize(new Dimension(0, MASTHEAD));
        strip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), new EmptyBorder(0, 20, 0, 0)));
        return strip;
    }

    private JPanel sidebar() {
        JPanel side = new JPanel(new BorderLayout());
        side.setPreferredSize(new Dimension(SIDEBAR_WIDTH, 0));
        side.setBackground(SIDEBAR);
        side.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 1, LINE), new EmptyBorder(20, 12, 12, 11)));

        JPanel menu = stack();
        JLabel heading = label("학사 관리", 12, Font.BOLD, MUTED);
        heading.setBorder(new EmptyBorder(0, 12, 8, 0));
        menu.add(heading);
        ButtonGroup pages = new ButtonGroup();
        for (Page destination : Page.values()) {
            JToggleButton button = new JToggleButton(destination.label, destination.icon);
            styleMenuButton(button);
            button.addActionListener(event -> navigate(destination));
            pages.add(button);
            navigation.put(destination, button);
            menu.add(button);
            menu.add(Box.createVerticalStrut(4));
        }
        side.add(menu, BorderLayout.CENTER);

        JPanel bottom = stack();
        bottom.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, LINE), new EmptyBorder(8, 0, 0, 0)));
        JButton settings = button("펫 설정", Glyph.PET, this::petSettings);
        styleMenuButton(settings);
        bottom.add(settings);
        bottom.add(Box.createVerticalStrut(4));
        JButton exit = button("앱 종료", Glyph.EXIT, app::exit);
        styleMenuButton(exit);
        bottom.add(exit);
        side.add(bottom, BorderLayout.SOUTH);
        return side;
    }

    private static void styleMenuButton(AbstractButton button) {
        button.setIconTextGap(8);
        button.setMargin(new Insets(6, 10, 6, 10));
        button.setPreferredSize(new Dimension(176, 36));
        button.setHorizontalAlignment(SwingConstants.LEFT);
        button.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        toggleStyle(button, SIDEBAR, false);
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
        navigation.forEach((key, button) -> {
            button.setSelected(key == page);
            toggleStyle(button, SIDEBAR, key == page);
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
        JPanel page = section(new BorderLayout(0, GUTTER), 0);
        List<Course> courses = data == null ? List.of() : data.courses();
        JButton add = primary("과목 추가", Glyph.ADD, () -> editCourse(null));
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
        selection.setPreferredSize(new Dimension(Math.max(172, selection.getPreferredSize().width), CONTROL));
        JPanel buttons = row(8, selection, button("출결 배점", () -> editCourse(course)),
                button("출결 기록 추가", () -> editMark(course, null)));
        JPanel toolbar = bar(buttons, add);
        toolbar.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.add(toolbar);
        heading.add(Box.createVerticalStrut(GUTTER));
        List<Attendance> marks = data.attendance().stream().filter(mark -> mark.courseId().equals(course.id())).toList();
        AttendanceTotals official = data.electronic().get(course.id());
        AttendanceSummary result = official == null ? summarize(course, marks) : summarize(course, official);
        String score = result.score() == null ? "확인 필요" : result.score().stripTrailingZeros().toPlainString() + "점";
        String limit = result.untilF() == null ? "확인 필요" : result.untilF() == 0 ? "기준 도달" : result.untilF() + "교시";
        JPanel metrics = metricStrip(
                metric("계획서 출결 배점", course.points() == null ? "확인 필요" : course.points().stripTrailingZeros().toPlainString() + "점", INK),
                metric("출결 예상 점수", score, INK),
                metric("기록된 결석", official == null && marks.isEmpty() ? "확인 필요" : result.absences() + "교시", INK),
                metric("F 기준까지", limit, result.untilF() != null && result.untilF() == 0 ? RED : BLUE));
        metrics.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.add(metrics);
        SchoolSync.OnlineAttendance online = data.online().get(course.id());
        if (official != null || online != null) {
            heading.add(Box.createVerticalStrut(GUTTER));
            JPanel sources = stack();
            sources.setAlignmentX(Component.LEFT_ALIGNMENT);
            if (official != null) {
                String summary = "출석 " + official.present() + " · 지각 " + official.late()
                        + " · 조퇴 " + official.early() + " · 결석 " + official.absent();
                sources.add(attendanceSource("학교 전자출결", summary, campuspet.school.SchoolBrowser.ATTENDANCE));
            }
            if (online != null) sources.add(attendanceSource("e-Class 출석", online.counts(), online.source()));
            JPanel sourceFrame = surface(new BorderLayout(), 12);
            sourceFrame.add(sources);
            sourceFrame.setAlignmentX(Component.LEFT_ALIGNMENT);
            heading.add(sourceFrame);
        }
        page.add(heading, BorderLayout.NORTH);

        var table = new DataTable(new String[]{"수업일", "교시", "직접 입력한 기록"},
                marks.stream().map(mark -> new Object[]{mark.date(), mark.period(), mark.mark()}).toList());
        doubleClick(table, () -> {
            int index = table.getSelectedRow();
            if (index >= 0) editMark(course, marks.get(index));
        });
        boolean showHistory = !marks.isEmpty() || official == null;
        if (showHistory) {
            JPanel tableFrame = surface(new BorderLayout(), 1);
            tableFrame.add(scroll(table));
            page.add(tableFrame, BorderLayout.CENTER);
        }
        String note = official == null && marks.isEmpty() ? "전자출결 기록이 필요합니다."
                : "F 기준은 " + (course.totalPeriods() == null ? "총 수업 교시 확인 후 표시" : "계획서 기준 총 " + course.totalPeriods() + "교시")
                + " · 점수에는 과목별 감점 규칙이 필요합니다.";
        JLabel explanation = label(note, 12, Font.PLAIN, MUTED);
        JPanel links = row(8);
        if (!course.syllabusUrl().isBlank()) {
            links.add(button("강의계획서 열기", () -> app.browse(course.syllabusUrl())));
        }
        if (official == null) {
            links.add(button("학교 전자출결", () -> app.browse(campuspet.school.SchoolBrowser.ATTENDANCE)));
        }
        page.add(bar(explanation, links), BorderLayout.SOUTH);
        if (showHistory) return page;
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(page, BorderLayout.NORTH);
        return top;
    }

    private JPanel attendanceSource(String title, String summary, String url) {
        JPanel description = section(new GridLayout(2, 1, 0, 4), 0);
        description.add(label(title, 14, Font.BOLD, INK));
        description.add(label(summary, 13, Font.PLAIN, MUTED));
        JPanel panel = bar(description, button("원본 열기", Glyph.NORTH_EAST, () -> app.browse(url)));
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), new EmptyBorder(8, 0, 8, 0)));
        return panel;
    }

    private JPanel itemPage(Kind kind) {
        boolean videos = kind == Kind.VIDEO;
        JPanel page = surface(new BorderLayout(), 1);
        JToggleButton unfinished = new JToggleButton("남은 강의", true);
        JToggleButton all = new JToggleButton("전체");
        ButtonGroup filter = new ButtonGroup();
        filter.add(unfinished);
        filter.add(all);
        for (JToggleButton choice : List.of(unfinished, all)) choice.setMargin(new Insets(4, 10, 4, 10));
        List<Item> candidates = data == null ? List.of() : data.items().stream()
                .filter(item -> videos ? item.kind() == Kind.VIDEO : item.kind() != Kind.VIDEO)
                .filter(item -> videos || item.kind() == Kind.NOTICE || item.kind() == Kind.EXAM || !item.detail().isBlank())
                .toList();
        JPanel listArea = new JPanel(new BorderLayout());
        listArea.setOpaque(false);
        JButton add = primary(videos ? "강의 추가" : "공지 추가", Glyph.ADD, () -> editItem(null, kind));
        JLabel count = label("", 13, Font.BOLD, MUTED);
        JPanel controls = row(12, count);
        if (videos) controls.add(row(4, unfinished, all));
        JButton detailButton = button("상세 보기", Glyph.NORTH_EAST, () -> {});
        JPanel toolbar = bar(controls, row(8, detailButton, add));
        toolbar.setBorder(new EmptyBorder(10, TABLE_INSET, 10, TABLE_INSET));
        page.add(toolbar, BorderLayout.NORTH);
        page.add(listArea, BorderLayout.CENTER);
        Runnable list = () -> {
            List<Item> visible = videos && unfinished.isSelected() ? candidates.stream().filter(Item::needsAction).toList() : candidates;
            count.setText(visible.size() + "건");
            if (videos) {
                toggleStyle(unfinished, SURFACE, unfinished.isSelected());
                toggleStyle(all, SURFACE, all.isSelected());
            }
            String[] columns = videos ? new String[]{"차시", "과목", "학습 마감", "진도", "상태"}
                    : new String[]{"제목", "과목", "종류", "마감·시험 일시", "변경"};
            var rows = visible.stream().map(item -> videos
                    ? new Object[]{item.title(), data.courseName(item.courseId()), EntryForms.format(item.due()),
                    new DataTable.Progress(item.progress()), item.state()}
                    : new Object[]{item.title(), data.courseName(item.courseId()), item.kind(),
                    EntryForms.format(item.due()), hasRevision(item) ? "변경" : ""}).toList();
            var table = new DataTable(columns, rows);
            var positions = table.getColumnModel();
            positions.getColumn(0).setPreferredWidth(310);
            positions.getColumn(1).setPreferredWidth(146);
            fixedWidth(table, videos ? 2 : 3, 156);
            if (videos) fixedWidth(table, 3, 108);
            else fixedWidth(table, 2, 88);
            fixedWidth(table, 4, videos ? 116 : 64);
            Runnable detail = () -> {
                int index = table.getSelectedRow();
                if (index >= 0) showItem(visible.get(index));
            };
            for (var listener : detailButton.getActionListeners()) detailButton.removeActionListener(listener);
            detailButton.addActionListener(ignored -> detail.run());
            detailButton.setEnabled(!visible.isEmpty());
            listArea.removeAll();
            if (visible.isEmpty()) {
                JLabel empty = label(videos ? "표시할 강의가 없습니다" : "표시할 공지가 없습니다", 13, Font.PLAIN, MUTED);
                empty.setBorder(new EmptyBorder(INSET, TABLE_INSET, INSET, TABLE_INSET));
                listArea.add(empty, BorderLayout.NORTH);
            } else {
                listArea.add(scroll(table), BorderLayout.CENTER);
                table.setRowSelectionInterval(0, 0);
                doubleClick(table, detail);
            }
            listArea.revalidate();
            listArea.repaint();
        };
        unfinished.addActionListener(ignored -> list.run());
        all.addActionListener(ignored -> list.run());
        list.run();
        return page;
    }

    private boolean hasRevision(Item item) {
        return data.revisions().stream().anyMatch(revision -> revision.itemId().equals(item.id()));
    }

    void showItem(Item item) {
        List<Revision> revisions = data.revisions().stream().filter(entry -> entry.itemId().equals(item.id())).toList();
        JPanel detail = ItemDetails.create(item, data.courseName(item.courseId()), revisions);
        var popup = new AppDialog(this, item.kind().label + " 상세", ItemDetails.WIDTH, detail);
        JButton close = popup.closeButton("닫기");
        JButton edit = button("수정", () -> {
            popup.dispose();
            editItem(item, item.kind());
        });
        JButton delete = danger("삭제", () -> {
            popup.dispose();
            app.delete(item);
        });
        if (item.url().isBlank()) {
            popup.actions(row(0, delete), close, edit, close);
        } else {
            JButton source = primary("원본 열기", Glyph.NORTH_EAST, () -> {
                popup.dispose();
                app.browse(item.url());
            });
            popup.actions(row(0, delete), null, edit, close, source);
        }
        popup.open(close);
    }

    void editItem(Item item, Kind kind) {
        if (data == null) return;
        if (data.courses().isEmpty()) {
            AppDialog.message(this, "과목 필요", "일정을 연결할 과목을 먼저 추가해 주세요.");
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

    void petSettings() {
        var popup = new AppDialog(this, "펫 설정", 450, petSettingsContent());
        JButton close = popup.closeButton("완료");
        popup.actions(row(0), close, close);
        popup.open(close);
    }

    private JPanel petSettingsContent() {
        JSlider size = new JSlider(PetWindow.MIN_SIZE, PetWindow.MAX_SIZE, app.petSize());
        size.getAccessibleContext().setAccessibleName("펫 크기");
        size.setOpaque(false);
        JLabel value = label(size.getValue() + " px", 13, Font.BOLD, BLUE);
        JPanel preview = new JPanel() {
            @Override
            protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                Graphics2D pen = (Graphics2D) graphics.create();
                pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                pen.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                int icon = Math.round(size.getValue() * 0.43f);
                PetWindow.drawAvatar(pen, app.petPhoto(), (getWidth() - icon) / 2, (getHeight() - icon) / 2, icon);
                pen.dispose();
            }
        };
        preview.setBackground(PALE_BLUE);
        preview.setPreferredSize(new Dimension(112, 112));
        preview.setBorder(BorderFactory.createLineBorder(LINE));
        size.addChangeListener(event -> {
            int pixels = size.getValue();
            value.setText(pixels + " px");
            preview.repaint();
            if (!size.getValueIsAdjusting()) app.resizePet(pixels);
        });
        JPanel controls = stack();
        JPanel heading = bar(label("화면에 표시할 크기", 14, Font.BOLD, INK), value);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        size.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel actions = row(8, primary("사진 선택", () -> app.choosePhoto(preview, preview::repaint)),
                button("기본 캐릭터", () -> app.resetPhoto(preview::repaint)));
        actions.setAlignmentX(Component.LEFT_ALIGNMENT);
        controls.add(heading);
        controls.add(size);
        controls.add(Box.createVerticalStrut(8));
        controls.add(actions);
        controls.add(Box.createVerticalStrut(5));
        controls.add(label("PNG 투명 배경 지원", 12, Font.PLAIN, MUTED));
        JPanel panel = new JPanel(new BorderLayout(GUTTER, 0));
        panel.setOpaque(false);
        panel.add(preview, BorderLayout.WEST);
        panel.add(controls, BorderLayout.CENTER);
        return panel;
    }

    private void schoolDialog() {
        if (app.hasSchoolSession()) {
            app.syncSchool(null, null);
            return;
        }
        JTextField id = new JTextField(22);
        JPasswordField password = new JPasswordField(22);
        JPanel fields = stack();
        JLabel student = label("학번", 13, Font.BOLD, INK);
        student.setLabelFor(id);
        JLabel secretLabel = label("비밀번호", 13, Font.BOLD, INK);
        secretLabel.setLabelFor(password);
        for (Component entry : List.of(label("한국공학대 포털 계정", 20, Font.BOLD, INK), Box.createVerticalStrut(16),
                student, Box.createVerticalStrut(4), id, Box.createVerticalStrut(12),
                secretLabel, Box.createVerticalStrut(4), password)) {
            if (entry instanceof JComponent component) component.setAlignmentX(Component.LEFT_ALIGNMENT);
            fields.add(entry);
        }
        var popup = new AppDialog(this, "학교 연결", 450, fields);
        JButton connect = primary("기록 가져오기", Glyph.LINK, () -> {
            char[] secret = password.getPassword();
            password.setText("");
            popup.dispose();
            app.syncSchool(id.getText().strip(), secret);
        });
        JButton portal = button("포털 열기", Glyph.NORTH_EAST, () -> {
            popup.dispose();
            app.browse(PORTAL.toString());
        });
        popup.actions(row(0, portal), connect, popup.closeButton("취소"), connect);
        popup.open(id);
        password.setText("");
    }

    private static void fixedWidth(JTable table, int index, int width) {
        var column = table.getColumnModel().getColumn(index);
        column.setMinWidth(width);
        column.setMaxWidth(width);
        column.setPreferredWidth(width);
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
