package campuspet;

import campuspet.SchoolSync.Scope;
import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.ScaledImageIcon;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import static campuspet.AcademicData.*;
import static campuspet.Theme.*;

/** 로그인과 학사 화면을 배치하고 사용자 조작을 앱의 조회·저장 동작에 연결하는 Swing 창이다. */
final class Dashboard extends JFrame {
    private static final int MASTHEAD = 44;
    private static final int SIDEBAR_WIDTH = 200;
    private static final Pattern VIDEO_TITLE = Pattern.compile("^(\\d+주차) · (.+)$", Pattern.DOTALL);

    private final CampusPet app;
    private final JLabel pageTitle = label("", 30, Font.BOLD, INK);
    private final JPanel body = new JPanel(new BorderLayout());
    private final CardLayout screens = new CardLayout();
    private final JPanel screen = new JPanel(screens);
    private final Map<Scope, JToggleButton> navigation = new EnumMap<>(Scope.class);
    private final CalendarPage calendar;
    private final LoginPage login;
    private final JButton connect;
    private final SyncStatus sync;
    private AcademicStore.Snapshot data;
    private Scope page = Scope.CALENDAR;
    private DeadlineScope noticeScope = DeadlineScope.UPCOMING;
    private final Map<Kind, String> courseFilters = new EnumMap<>(Kind.class);
    private JScrollPane itemScroll;
    private List<Item> displayedItems;
    private boolean unfinishedVideos = true;
    private Course selectedCourse;

    Dashboard(CampusPet app) {
        super("캠퍼스 펫");
        this.app = app;
        Image face = COMPACT_LOGO.getImage();
        setIconImages(List.of(face.getScaledInstance(16, 16, Image.SCALE_SMOOTH),
                face.getScaledInstance(32, 32, Image.SCALE_SMOOTH),
                face.getScaledInstance(COMPACT_LOGO_MAX, COMPACT_LOGO_MAX, Image.SCALE_SMOOTH),
                APP_LOGO.getImage().getScaledInstance(128, 128, Image.SCALE_SMOOTH),
                APP_LOGO.getImage().getScaledInstance(256, 256, Image.SCALE_SMOOTH)));
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent event) { app.exit(); }
        });
        Rectangle bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(1140, bounds.width - 30), Math.min(740, bounds.height - 24));
        setMinimumSize(new Dimension(Math.min(950, bounds.width - 30), Math.min(625, bounds.height - 24)));
        setLocationRelativeTo(null);
        calendar = new CalendarPage(this);
        login = new LoginPage(app);
        connect = button("학교 계정", Glyph.ACCOUNT, ButtonVariant.GHOST, this::schoolMenu);
        connect.putClientProperty("html.disable", true);
        styleMenuButton(connect);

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
        main.setBorder(new EmptyBorder(20, FRAME, 20, FRAME));
        main.add(pageTitle, BorderLayout.NORTH);
        main.add(body, BorderLayout.CENTER);
        workspace.add(main, BorderLayout.CENTER);
        screen.add(workspace, "workspace");
        screen.add(login, "login");
        root.add(screen, BorderLayout.CENTER);
        setContentPane(root);
        sync = new SyncStatus(getLayeredPane());
    }

    private JPanel masthead() {
        JLabel mark = new JLabel(new ScaledImageIcon(COMPACT_LOGO, 28, 28));
        JLabel school = label("한국공학대학교", 13, Font.PLAIN, MUTED);
        school.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 1, 0, 0, LINE), new EmptyBorder(0, 12, 0, 0)));
        JPanel brand = row(12, mark, label("캠퍼스 펫", 15, MEDIUM, INK), school);
        brand.putClientProperty(FlatClientProperties.COMPONENT_TITLE_BAR_CAPTION, true);

        JPanel windowButtons = section(new BorderLayout(), 0);
        windowButtons.putClientProperty(FlatClientProperties.FULL_WINDOW_CONTENT_BUTTONS_PLACEHOLDER, "win horizontal");
        JPanel strip = bar(brand, windowButtons);
        strip.setOpaque(true);
        strip.setBackground(SURFACE);
        strip.setPreferredSize(new Dimension(0, MASTHEAD));
        strip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, LINE), new EmptyBorder(0, 20, 0, 0)));
        return strip;
    }

    /** 학사 탭과 계정 메뉴를 배치한다. 탭 중 하나만 활성화되도록 묶는다. */
    private JPanel sidebar() {
        JPanel side = new JPanel(new BorderLayout());
        side.setPreferredSize(new Dimension(SIDEBAR_WIDTH, 0));
        side.setBackground(SIDEBAR);
        side.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 1, LINE), new EmptyBorder(20, 12, 12, 11)));

        JPanel menu = stack();
        JLabel heading = label("학사 관리", 12, Font.PLAIN, MUTED);
        heading.setBorder(new EmptyBorder(0, 12, 8, 0));
        menu.add(heading);
        ButtonGroup pages = new ButtonGroup();
        for (Scope destination : Scope.values()) {
            Glyph icon = switch (destination) {
                case CALENDAR -> Glyph.CALENDAR;
                case ATTENDANCE -> Glyph.ATTENDANCE;
                case VIDEOS -> Glyph.VIDEO;
                case NOTICES -> Glyph.NOTICE;
            };
            JToggleButton button = toggle(destination.label, icon, false);
            styleMenuButton(button);
            toggleStyle(button, SIDEBAR, false);
            button.addActionListener(event -> navigate(destination));
            pages.add(button);
            navigation.put(destination, button);
            menu.add(button);
            menu.add(Box.createVerticalStrut(4));
        }
        side.add(menu, BorderLayout.CENTER);

        side.add(connect, BorderLayout.SOUTH);
        return side;
    }

    private static void styleMenuButton(AbstractButton button) {
        button.setIconTextGap(8);
        button.setMargin(new Insets(6, 10, 6, 10));
        button.setPreferredSize(new Dimension(176, 36));
        button.setHorizontalAlignment(SwingConstants.LEFT);
        button.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
    }

    /** 표시 중인 표의 내용이 같으면 컴포넌트를 다시 만들지 않아 선택과 스크롤 위치를 유지한다. */
    void setData(AcademicStore.Snapshot snapshot) {
        if ((page == Scope.NOTICES || page == Scope.VIDEOS) && displayedItems != null
                && data != null && data.courses().equals(snapshot.courses())
                && sameRows(displayedItems, filteredItems(itemCandidates(snapshot, page == Scope.VIDEOS), page == Scope.VIDEOS),
                        page == Scope.VIDEOS, noticeScope == DeadlineScope.ALL)) {
            data = snapshot;
            return;
        }
        int scrollPosition = itemScroll == null ? 0 : itemScroll.getVerticalScrollBar().getValue();
        data = snapshot;
        render();
        JScrollPane updatedList = itemScroll;
        if (updatedList != null && scrollPosition > 0) {
            SwingUtilities.invokeLater(() -> updatedList.getVerticalScrollBar().setValue(scrollPosition));
        }
    }

    /** 상세 변경이 현재 화면에 보여 주는 정보에 영향을 줄 때만 다시 그린다. */
    void setItemDetail(AcademicStore.Snapshot snapshot, Item updated) {
        if (page == Scope.ATTENDANCE || page == Scope.CALENDAR && !calendarEntryChanged(data.currentItem(updated), updated)) {
            data = snapshot;
        } else {
            setData(snapshot);
        }
    }

    private static boolean calendarEntryChanged(Item before, Item after) {
        if (before.calendarDay() == null && after.calendarDay() == null) return false;
        return !before.title().equals(after.title()) || before.displayState() != after.displayState()
                || !Objects.equals(before.due(), after.due()) || !Objects.equals(before.noticeExam(), after.noticeExam())
                || !Objects.equals(before.exam() == null ? null : before.exam().startsAt(),
                                   after.exam() == null ? null : after.exam().startsAt());
    }

    void selectCalendar() { navigate(Scope.CALENDAR); }

    /** 캘린더·온라인 강의·공지는 화면 단위로, 출결은 현재 선택한 과목 단위로 조회한다. */
    SchoolSync.Request schoolRequest() {
        if (page != Scope.ATTENDANCE) return SchoolSync.Request.page(page);
        return selectedCourse == null ? null : SchoolSync.Request.attendance(selectedCourse);
    }

    boolean hasLoadedVideos() { return app.loadedSchool(SchoolSync.Request.page(Scope.VIDEOS)); }

    void setSchoolAccountName(String name) {
        connect.setText(name.isBlank() ? "학교 계정" : name);
    }

    void setSchoolBusy(boolean busy) {
        login.setBusy(busy);
        if (!busy) sync.clear();
        String description = connect.getText() + " · " + (busy ? "기록을 가져오는 중" : app.hasSchoolSession() ? "로그인됨" : "로그아웃됨");
        connect.setToolTipText(description);
        connect.getAccessibleContext().setAccessibleName(description);
        connect.setForeground(app.hasSchoolSession() ? BLUE : MUTED);
    }

    /** 상세 창을 닫고 이전 계정의 목록, 필터와 로그인 폼을 초기화한다. */
    void showLogin() {
        for (Window child : getOwnedWindows()) if (child instanceof AppDialog && child.isShowing()) child.dispose();
        screens.show(screen, "login");
        selectedCourse = null;
        selectPage(Scope.CALENDAR);
        courseFilters.clear();
        setData(null);
        setSchoolAccountName("");
        connect.setVisible(false);
        sync.clear();
        login.clear();
        SwingUtilities.invokeLater(login::focusAccount);
    }

    private void showWorkspace() {
        login.clear();
        screens.show(screen, "workspace");
        connect.setVisible(true);
        connect.requestFocusInWindow();
    }

    void schoolProgress(String message) {
        sync.display(message, false);
    }

    void schoolAuthenticated() { if (login.isVisible()) showWorkspace(); }

    /** 로그인 중에는 폼에, 연결 후에는 요청 방식에 따라 대화상자나 상태 메시지로 오류를 표시한다. */
    void schoolError(String message, boolean manual) {
        if (login.isVisible()) login.showError(message);
        else if (manual) AppDialog.message(this, "학교 계정", message);
        else {
            sync.display(message, true);
            connect.setToolTipText(message);
        }
    }

    /** 탭을 바꾼 뒤 CampusPet에 해당 화면의 학교 기록 조회를 요청한다. */
    private void navigate(Scope destination) {
        if (destination != page) {
            selectPage(destination);
            render();
        }
        app.loadSchoolView();
    }

    private void selectPage(Scope destination) {
        page = destination;
        pageTitle.setText(page.label);
        navigation.forEach((key, button) -> {
            button.setSelected(key == page);
            toggleStyle(button, SIDEBAR, key == page);
        });
    }

    private void render() {
        itemScroll = null;
        displayedItems = null;
        body.removeAll();
        JComponent contents = switch (page) {
            case CALENDAR -> {
                calendar.setData(data);
                yield calendar;
            }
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
        if (courses.isEmpty()) {
            selectedCourse = null;
            page.add(label("과목 목록을 가져오면 과목별 출결을 볼 수 있습니다.", 14, Font.PLAIN, MUTED), BorderLayout.NORTH);
            return page;
        }

        JComboBox<Course> selection = new JComboBox<>(courses.toArray(Course[]::new));
        selection.getAccessibleContext().setAccessibleName("과목 선택");
        if (selectedCourse != null) courses.stream().filter(course -> course.id().equals(selectedCourse.id()))
                .findFirst().ifPresent(selection::setSelectedItem);
        Course course = (Course) selection.getSelectedItem();
        selectedCourse = course;
        coursePicker(selection, 148, 300);
        selection.addActionListener(ignored -> {
            selectedCourse = (Course) selection.getSelectedItem();
            render();
            app.loadSchoolView();
        });

        AttendanceRules rules = data.attendanceRules().get(course.id());
        JPanel top = section(new BorderLayout(0, GUTTER), 0);
        top.add(attendanceToolbar(selection, course, rules), BorderLayout.NORTH);
        top.add(attendanceMetrics(course, rules), BorderLayout.CENTER);
        page.add(top, BorderLayout.NORTH);
        page.add(weeklyAttendancePanel(course), BorderLayout.CENTER);
        return page;
    }

    /** 과목 선택과 계산 기준을 왼쪽에 두고, 확인할 수 있는 학교 원본 버튼을 오른쪽에 배치한다. */
    private JPanel attendanceToolbar(JComboBox<Course> selection, Course course, AttendanceRules rules) {
        JButton settings = primary("출결 계산 기준", () -> {
            AttendanceRules updated = EntryForms.attendanceRules(this, course, rules);
            if (updated != null) app.saveAttendanceRules(course.id(), updated);
        });
        JPanel links = row(8);
        if (!course.syllabusUrl().isBlank()) {
            links.add(button("강의계획서", null, ButtonVariant.GHOST,
                    () -> app.openCoursePage(course.id(), SchoolSync.CoursePage.PLAN)));
        }
        SchoolSync.OnlineAttendance online = data.online().get(course.id());
        if (online != null) links.add(button("e-Class 출석", null, ButtonVariant.GHOST,
                () -> app.openCoursePage(course.id(), SchoolSync.CoursePage.ONLINE_ATTENDANCE)));
        links.add(button("전자출결 원본",
                () -> app.openCoursePage(course.id(), SchoolSync.CoursePage.ELECTRONIC_ATTENDANCE)));
        links.setMaximumSize(links.getPreferredSize());
        JPanel toolbar = section(new BorderLayout(), 0);
        toolbar.setLayout(new BoxLayout(toolbar, BoxLayout.X_AXIS));
        toolbar.add(selection);
        toolbar.add(Box.createHorizontalStrut(8));
        toolbar.add(settings);
        toolbar.add(Box.createHorizontalStrut(GUTTER));
        toolbar.add(Box.createHorizontalGlue());
        toolbar.add(links);
        return toolbar;
    }

    /** 과목의 기본 출결 규칙에 사용자가 입력한 기준을 적용해 예상 점수와 결석 기준을 표시한다. */
    private JPanel attendanceMetrics(Course course, AttendanceRules rules) {
        Course calculation = course.withAttendanceRules(rules);
        AttendanceTotals official = data.electronic().get(course.id());
        AttendanceSummary result = official == null ? null : summarize(calculation, official);
        Integer untilF = result == null ? null : result.untilF();
        String limit = untilF == null ? "확인 필요" : untilF == 0 ? "기준 도달" : untilF + "교시";
        return metricStrip(
                metric("출결 배점", pointsText(calculation.points()), INK),
                metric("출결 예상 점수", pointsText(result == null ? null : result.score()), INK),
                metric("기록된 결석(지각 3번 포함)", result == null ? "확인 필요" : result.absencesForF() + "교시", INK),
                metric("F 기준까지", limit, untilF != null && untilF == 0 ? RED : BLUE));
    }

    private JPanel weeklyAttendancePanel(Course course) {
        var lessons = data.weekly().getOrDefault(course.id(), List.of());
        JPanel weekly = tableSurface();
        JLabel caption = label("주차별 전자출결", 13, MEDIUM, INK);
        caption.setBorder(new EmptyBorder(10, TABLE_INSET, 10, TABLE_INSET));
        weekly.add(caption, BorderLayout.NORTH);
        if (lessons.isEmpty()) {
            JLabel empty = label("학교 기록을 갱신하면 주차별 전자출결이 여기에 표시됩니다.", 14, Font.PLAIN, MUTED);
            empty.setBorder(new EmptyBorder(INSET, INSET, INSET, INSET));
            empty.setVerticalAlignment(SwingConstants.TOP);
            weekly.add(empty, BorderLayout.CENTER);
        } else {
            var rows = new java.util.ArrayList<Object[]>();
            // 같은 주차의 첫 행에만 주차 이름을 표시해 차시별 출결이 한 묶음으로 읽히게 한다.
            int previousWeek = 0;
            for (var lesson : lessons) {
                String week = lesson.week() == previousWeek ? "" : lesson.week() + "주차";
                previousWeek = lesson.week();
                Object state = java.util.Arrays.stream(Mark.values()).filter(mark -> mark.label.equals(lesson.state()))
                        .findFirst().<Object>map(mark -> mark).orElse(lesson.state().isBlank() ? "미확정" : lesson.state());
                rows.add(new Object[]{week, lesson.period() + "차시", lesson.date() + " · " + weekday(lesson.date()),
                        lesson.time(), state});
            }
            var table = new DataTable(new String[]{"주차", "차시", "수업일", "강의시간", "출결"}, rows);
            fixedWidth(table, 0, 110);
            fixedWidth(table, 1, 105);
            weekly.add(scroll(table), BorderLayout.CENTER);
        }
        return weekly;
    }

    private static String pointsText(java.math.BigDecimal points) {
        return points == null ? "확인 필요" : points.stripTrailingZeros().toPlainString() + "점";
    }

    /** 공지와 강의에 같은 목록 틀을 쓰고 종류에 맞는 필터를 구성한다. */
    private JPanel itemPage(Kind kind) {
        boolean videos = kind == Kind.VIDEO;
        JPanel page = tableSurface();
        JPanel listArea = new JPanel(new BorderLayout());
        listArea.setOpaque(false);
        var filters = new LinkedHashMap<JToggleButton, Runnable>();
        if (videos) {
            filters.put(toggle("남은 강의", null, unfinishedVideos), () -> unfinishedVideos = true);
            filters.put(toggle("전체", null, !unfinishedVideos), () -> unfinishedVideos = false);
        } else {
            for (DeadlineScope scope : DeadlineScope.values()) {
                filters.put(toggle(scope.label, null, scope == noticeScope), () -> noticeScope = scope);
            }
        }
        JPanel choices = row(4);
        var group = new ButtonGroup();
        for (JToggleButton choice : filters.keySet()) {
            choice.setMargin(new Insets(4, 10, 4, 10));
            group.add(choice);
            choices.add(choice);
        }
        JComboBox<Object> courseFilter = courseFilter(kind);
        JPanel toolbar = bar(choices, courseFilter);
        toolbar.setBorder(new EmptyBorder(10, TABLE_INSET, 10, TABLE_INSET));
        page.add(toolbar, BorderLayout.NORTH);
        page.add(listArea, BorderLayout.CENTER);
        Runnable list = () -> {
            List<Item> candidates = itemCandidates(data, videos);
            List<Item> visible = filteredItems(candidates, videos);
            displayedItems = visible.isEmpty() ? null : visible;
            filters.keySet().forEach(tab -> toggleStyle(tab, SURFACE, tab.isSelected()));
            listArea.removeAll();
            itemScroll = null;
            if (visible.isEmpty()) {
                String message = videos ? !hasLoadedVideos() && candidates.isEmpty()
                        ? "온라인 강의 기록을 조회하면 여기에 표시됩니다." : "표시할 강의가 없습니다" : noticeScope == DeadlineScope.ALL
                        ? "표시할 공지가 없습니다" : noticeScope == DeadlineScope.THIS_WEEK
                        ? "이번 주에 남은 마감이 없습니다" : "예정된 마감이 없습니다";
                JLabel empty = label(message, 13, Font.PLAIN, MUTED);
                empty.setBorder(new EmptyBorder(INSET, TABLE_INSET, INSET, TABLE_INSET));
                listArea.add(empty, BorderLayout.NORTH);
            } else {
                var table = itemTable(visible, videos);
                itemScroll = scroll(table);
                listArea.add(itemScroll, BorderLayout.CENTER);
                table.setRowSelectionInterval(0, 0);
            }
            listArea.revalidate();
            listArea.repaint();
        };
        filters.forEach((tab, select) -> tab.addActionListener(event -> {
            select.run();
            list.run();
        }));
        courseFilter.addActionListener(event -> {
            if (courseFilter.getSelectedItem() instanceof Course course) courseFilters.put(kind, course.id());
            else courseFilters.remove(kind);
            list.run();
        });
        list.run();
        return page;
    }

    private static List<Item> itemCandidates(AcademicStore.Snapshot snapshot, boolean videos) {
        if (snapshot == null) return List.of();
        return snapshot.items().stream()
                .filter(item -> videos ? item.kind() == Kind.VIDEO : item.kind() != Kind.VIDEO && !item.isPersonalSchedule())
                .toList();
    }

    private List<Item> filteredItems(List<Item> candidates, boolean videos) {
        if (!videos) return visibleNotices(candidates, courseFilters.get(Kind.NOTICE), noticeScope, now());
        String courseId = courseFilters.get(Kind.VIDEO);
        return candidates.stream().filter(item -> (courseId == null || courseId.equals(item.courseId()))
                && (!unfinishedVideos || item.needsAction())).toList();
    }

    /** 현재 표에 표시하는 필드만 비교해 본문처럼 표에 없는 정보가 바뀌어도 재구성을 피한다. */
    private static boolean sameRows(List<Item> displayed, List<Item> updated, boolean videos, boolean showPosted) {
        if (displayed.size() != updated.size()) return false;
        for (int i = 0; i < displayed.size(); i++) {
            Item before = displayed.get(i);
            Item after = updated.get(i);
            if (!before.id().equals(after.id()) || !before.courseId().equals(after.courseId())
                    || !before.title().equals(after.title()) || before.kind() != after.kind()
                    || !Objects.equals(before.due(), after.due())
                    || (videos && !Objects.equals(before.progress(), after.progress()))
                    || (!videos && showPosted && !Objects.equals(before.postedAt(), after.postedAt()))) return false;
        }
        return true;
    }

    private JComboBox<Object> courseFilter(Kind kind) {
        var filter = new JComboBox<>();
        filter.addItem("모든 과목");
        String courseId = courseFilters.get(kind);
        if (data != null) {
            for (Course course : data.courses()) {
                filter.addItem(course);
                if (course.id().equals(courseId)) filter.setSelectedItem(course);
            }
        }
        if (filter.getSelectedIndex() == 0) courseFilters.remove(kind);
        filter.getAccessibleContext().setAccessibleName(kind.label + " 과목 필터");
        coursePicker(filter, 146, 236);
        filter.setEnabled(filter.getItemCount() > 1);
        return filter;
    }

    /** 과목과 마감 범위를 적용하고, 전체 보기에서는 게시 시각이 최신인 글부터 표시한다. */
    static List<Item> visibleNotices(List<Item> candidates, String courseId, DeadlineScope scope, LocalDateTime now) {
        var matching = candidates.stream().filter(item -> (courseId == null || courseId.equals(item.courseId()))
                && scope.includes(item, now));
        if (scope == DeadlineScope.ALL) {
            matching = matching.sorted(Comparator.comparing(Item::postedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(Item::id));
        }
        return matching.toList();
    }

    /** 온라인 강의와 공지에 필요한 열을 구성하고, 제목 클릭을 상세 또는 영상 재생과 연결한다. */
    private DataTable itemTable(List<Item> items, boolean videos) {
        boolean showPosted = !videos && noticeScope == DeadlineScope.ALL;
        String[] columns = videos ? new String[]{"주차", "영상 제목", "과목", "학습 마감", "진도"}
                : showPosted ? new String[]{"제목", "과목", "종류", "게시 시간", "마감 일시"}
                : new String[]{"제목", "과목", "종류", "마감 일시"};
        var rows = items.stream().map(item -> {
            String course = data.courseName(item.courseId());
            String due = formatDateTime(item.due());
            if (videos) {
                var title = VIDEO_TITLE.matcher(item.title());
                boolean hasWeek = title.matches();
                return new Object[]{hasWeek ? title.group(1) : "—", hasWeek ? title.group(2) : item.title(),
                        course, due, new DataTable.Progress(item.progress())};
            }
            if (showPosted) return new Object[]{item.title(), course, item.kind(),
                    item.postedAt() == null ? "—" : formatDateTime(item.postedAt()), due};
            return new Object[]{item.title(), course, item.kind(), due};
        }).toList();
        var table = new DataTable(columns, rows, videos ? 1 : 0, index -> showItem(items.get(index)));
        var positions = table.getColumnModel();
        if (videos) {
            fixedWidth(table, 0, 78);
            positions.getColumn(1).setPreferredWidth(310);
            positions.getColumn(2).setPreferredWidth(134);
            fixedWidth(table, 3, 148);
            fixedWidth(table, 4, 140);
            return table;
        }
        positions.getColumn(0).setPreferredWidth(310);
        positions.getColumn(1).setPreferredWidth(146);
        fixedWidth(table, 2, 88);
        fixedWidth(table, 3, 156);
        if (showPosted) fixedWidth(table, 4, 156);
        return table;
    }

    void saveSchedule(Item item, Runnable onSaved) { app.savePersonalSchedule(item, onSaved); }

    /** 저장된 상세를 먼저 표시하고, 학교 본문이 필요한 항목만 백그라운드에서 갱신한다. */
    void showItem(Item selected) {
        Item current = data.currentItem(selected);
        Item recent = app.recentSchoolDetail(current);
        Item item = recent == null ? current : recent;
        if (item.kind() == Kind.VIDEO) {
            app.openVideo(item);
            return;
        }
        boolean loadDetail = recent == null && app.hasSchoolSession() && !item.isPersonalSchedule() && !item.url().isBlank();
        String emptyBody = item.isPersonalSchedule() ? "등록된 메모가 없습니다" : "등록된 본문이 없습니다";
        String loading = "학교 상세 정보를 불러오는 중…";
        JPanel detail = section(new BorderLayout(), 0);
        boolean hasSavedDetail = !item.detail().isBlank() || item.formattedBody() != null || item.statistics() != null;
        renderItem(detail, item, loadDetail ? loading : emptyBody);
        var popup = new AppDialog(this, item.kind().label + " 상세", ItemDetails.WIDTH, detail);
        JButton close = popup.closeButton("닫기");
        JLabel status = label(loadDetail && hasSavedDetail ? loading : "", 13, Font.PLAIN, MUTED);
        if (item.isPersonalSchedule()) {
            JButton edit = primary("수정", () -> {
                popup.dispose();
                calendar.editSchedule(item);
            });
            JButton delete = button("삭제", null, ButtonVariant.DESTRUCTIVE, () -> confirmScheduleDeletion(popup, item));
            popup.actions(row(0, delete), close, edit);
        } else if (item.url().isBlank()) {
            popup.actions(status, close);
        } else {
            JButton source = primary("원본 열기", () -> {
                popup.dispose();
                app.openOriginal(item);
            });
            popup.actions(status, close, source);
        }
        var dialogOpen = new AtomicBoolean(true);
        if (loadDetail) {
            app.loadSchoolDetail(item, dialogOpen::get, updated -> {
                if (!popup.isDisplayable()) return;
                status.setText("");
                if (!hasSavedDetail || !ItemDetails.sameContent(item, updated)) renderItem(detail, updated, emptyBody);
            }, message -> {
                if (!popup.isDisplayable()) return;
                if (!hasSavedDetail) renderItem(detail, item, message);
                else status.setText(message);
            });
        }
        try { popup.open(); }
        finally { dialogOpen.set(false); }
    }

    private void confirmScheduleDeletion(AppDialog detail, Item item) {
        var confirm = new AppDialog(detail, "직접 추가한 일정 삭제", 420,
                prose("캘린더에서 이 일정을 삭제할까요?", 2, 28));
        JButton delete = button("삭제", null, ButtonVariant.DESTRUCTIVE, () -> {
            confirm.dispose();
            detail.dispose();
            app.deletePersonalSchedule(item);
        });
        confirm.actions(null, confirm.closeButton("취소"), delete);
        confirm.open();
    }

    private void renderItem(JPanel panel, Item item, String emptyBody) {
        panel.removeAll();
        panel.add(ItemDetails.create(item, data.courseName(item.courseId()), emptyBody));
        panel.revalidate();
        panel.repaint();
    }

    /** 현재 펫을 미리 보면서 사진, 크기, 표시 여부를 조정하는 창을 연다. */
    void petSettings() {
        JSlider size = new JSlider(PetWindow.MIN_SIZE, PetWindow.MAX_SIZE, app.petSize());
        size.getAccessibleContext().setAccessibleName("펫 크기");
        size.setOpaque(false);
        JLabel value = label(size.getValue() + " px", 13, MEDIUM, BLUE);
        JButton preview = button("", null, ButtonVariant.OUTLINE, null);
        preview.setPreferredSize(new Dimension(120, 120));
        preview.setMargin(new Insets(0, 0, 0, 0));
        preview.setToolTipText("펫 사진 변경");
        preview.getAccessibleContext().setAccessibleName("펫 사진 변경");
        preview.setIcon(new Icon() {
            @Override public int getIconWidth() { return 112; }
            @Override public int getIconHeight() { return 112; }

            @Override public void paintIcon(Component owner, Graphics graphics, int x, int y) {
                Graphics2D pen = (Graphics2D) graphics.create(x, y, getIconWidth(), getIconHeight());
                pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                pen.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                int pixels = 34 + Math.round(size.getValue() * 0.32f);
                PetWindow.drawAvatar(pen, app.petPhoto(), (getIconWidth() - pixels) / 2, (getIconHeight() - pixels) / 2, pixels);
                pen.dispose();
            }
        });
        Runnable choosePhoto = () -> app.choosePhoto(preview, preview::repaint);
        preview.addActionListener(event -> choosePhoto.run());
        size.addChangeListener(event -> {
            int pixels = size.getValue();
            value.setText(pixels + " px");
            preview.repaint();
            if (!size.getValueIsAdjusting()) app.resizePet(pixels);
        });

        JPanel photo = section(new BorderLayout(0, 8), 0);
        JPanel previewRow = section(new FlowLayout(FlowLayout.CENTER, 0, 0), 0);
        previewRow.add(preview);
        JPanel photoActions = section(new FlowLayout(FlowLayout.CENTER, 8, 0), 0);
        photoActions.add(button("사진 변경", choosePhoto));
        photoActions.add(button("사진 초기화", null, ButtonVariant.GHOST, () -> app.resetPhoto(preview::repaint)));
        photo.add(previewRow, BorderLayout.CENTER);
        photo.add(photoActions, BorderLayout.SOUTH);
        JPanel dimensions = section(new BorderLayout(0, 6), 0);
        dimensions.add(bar(label("펫 크기", 14, MEDIUM, INK), value), BorderLayout.NORTH);
        dimensions.add(size, BorderLayout.CENTER);
        JPanel panel = section(new BorderLayout(0, GUTTER), 0);
        panel.add(photo, BorderLayout.CENTER);
        panel.add(dimensions, BorderLayout.SOUTH);

        var popup = new AppDialog(this, "펫 설정", 380, panel);
        JButton visibility = button(app.isPetVisible() ? "펫 숨기기" : "펫 표시", null);
        visibility.addActionListener(event -> {
            app.setPetVisible(!app.isPetVisible());
            visibility.setText(app.isPetVisible() ? "펫 숨기기" : "펫 표시");
        });
        JPanel petActions = section(new BorderLayout(), 0);
        petActions.add(visibility, BorderLayout.EAST);
        popup.actions(petActions, primary("완료", popup::dispose));
        popup.open();
    }

    private void schoolMenu() {
        if (!app.hasSchoolSession()) return;
        JPopupMenu menu = new JPopupMenu();
        menu.add(menuItem("펫 설정", Glyph.PET, ButtonVariant.GHOST, this::petSettings));
        JMenuItem refresh = menuItem("기록 새로고침", Glyph.REFRESH, ButtonVariant.GHOST, app::refreshSchool);
        refresh.setEnabled(!app.isSyncingSchool());
        menu.add(refresh);
        menu.addSeparator();
        menu.add(menuItem("로그아웃", Glyph.EXIT, ButtonVariant.DESTRUCTIVE, app::logoutSchool));
        Dimension preferred = menu.getPreferredSize();
        menu.setPopupSize(Math.max(connect.getWidth(), preferred.width), preferred.height);
        menu.show(connect, 0, -preferred.height - 4);
    }

    private static void fixedWidth(JTable table, int index, int width) {
        var column = table.getColumnModel().getColumn(index);
        column.setMinWidth(width);
        column.setMaxWidth(width);
        column.setPreferredWidth(width);
    }

}
