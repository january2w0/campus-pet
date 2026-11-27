package campuspet;

import campuspet.SchoolSync.Scope;
import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.ui.FlatLineBorder;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.format.DateTimeFormatter;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import static campuspet.AcademicData.*;
import static campuspet.Theme.*;

final class Dashboard extends JFrame {
    private static final int MASTHEAD = 48;
    private static final int SIDEBAR_WIDTH = 200;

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
    private String noticeCourseId;
    private JScrollPane itemScroll;
    private List<Item> displayedItems;
    private boolean unfinishedVideos = true;
    private Course selectedCourse;

    Dashboard(CampusPet app) {
        super("캠퍼스 펫");
        this.app = app;
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent event) {
                if (app.isPetVisible()) setVisible(false);
                else app.exit();
            }
        });
        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentHidden(java.awt.event.ComponentEvent event) { app.schoolWindowHidden(); }
        });
        Rectangle bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(1140, bounds.width - 30), Math.min(740, bounds.height - 24));
        setMinimumSize(new Dimension(Math.min(950, bounds.width - 30), Math.min(625, bounds.height - 24)));
        setLocationRelativeTo(null);
        calendar = new CalendarPage(this);
        login = new LoginPage(app);
        connect = iconButton(Glyph.ACCOUNT, "학교 계정", this::schoolMenu);
        connect.setPreferredSize(new Dimension(32, 32));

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
        navigate(Scope.CALENDAR);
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
        JPanel brand = row(12, tile, label("캠퍼스 펫", 15, MEDIUM, INK), school);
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

        JPanel bottom = stack();
        bottom.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, LINE), new EmptyBorder(8, 0, 0, 0)));
        JButton settings = button("펫 설정", Glyph.PET, this::petSettings);
        styleMenuButton(settings);
        bottom.add(settings);
        bottom.add(Box.createVerticalStrut(4));
        JButton exit = button("앱 종료", Glyph.EXIT, ButtonVariant.DESTRUCTIVE, app::exit);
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
    }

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

    SchoolSync.Request schoolRequest() {
        if (page != Scope.ATTENDANCE) return SchoolSync.Request.page(page);
        return selectedCourse == null ? null : SchoolSync.Request.attendance(selectedCourse);
    }

    boolean hasLoadedVideos() { return app.loadedSchool(SchoolSync.Request.page(Scope.VIDEOS)); }

    void setSchoolBusy(boolean busy) {
        login.setBusy(busy);
        if (!busy) sync.clear();
        String description = busy ? "학교 기록을 가져오는 중" : app.hasSchoolSession() ? "학교 계정 · 로그인됨" : "학교 계정 · 로그아웃됨";
        connect.setToolTipText(description);
        connect.getAccessibleContext().setAccessibleName(description);
        connect.setForeground(app.hasSchoolSession() ? BLUE : MUTED);
    }

    void showLogin() {
        for (Window child : getOwnedWindows()) if (child instanceof AppDialog && child.isShowing()) child.dispose();
        screens.show(screen, "login");
        selectedCourse = null;
        selectPage(Scope.CALENDAR);
        noticeCourseId = null;
        connect.setVisible(false);
        sync.clear();
        updateSavedLogin();
        SwingUtilities.invokeLater(login::focusAccount);
    }

    void updateSavedLogin() { login.setSavedLogin(app.hasSavedLogin()); }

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

    void schoolError(String message, boolean manual) {
        if (login.isVisible()) login.showError(message);
        else if (manual) AppDialog.message(this, "학교 계정", message);
        else {
            sync.display(message, true);
            connect.setToolTipText(message);
        }
    }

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
        selection.setCursor(HAND);
        if (selectedCourse != null) courses.stream().filter(course -> course.id().equals(selectedCourse.id()))
                .findFirst().ifPresent(selection::setSelectedItem);
        Course course = (Course) selection.getSelectedItem();
        selectedCourse = course;
        selection.addActionListener(ignored -> {
            selectedCourse = (Course) selection.getSelectedItem();
            render();
            app.loadSchoolView();
        });

        selection.setPreferredSize(new Dimension(Math.min(268, Math.max(172, selection.getPreferredSize().width)), CONTROL));
        AttendanceRules rules = data.attendanceRules().get(course.id());
        JButton settings = button("출결 계산 기준", () -> {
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
        links.add(button("전자출결 원본", Glyph.NORTH_EAST,
                () -> app.openCoursePage(course.id(), SchoolSync.CoursePage.ELECTRONIC_ATTENDANCE)));
        JPanel top = section(new BorderLayout(0, GUTTER), 0);
        top.add(bar(row(8, selection, settings), links), BorderLayout.NORTH);

        Course calculation = course.withAttendanceRules(rules);
        AttendanceTotals official = data.electronic().get(course.id());
        AttendanceSummary result = official == null ? null : summarize(calculation, official);
        Integer untilF = result == null ? null : result.untilF();
        String limit = untilF == null ? "확인 필요" : untilF == 0 ? "기준 도달" : untilF + "교시";
        top.add(metricStrip(
                metric("출결 배점", pointsText(calculation.points()), INK),
                metric("출결 예상 점수", pointsText(result == null ? null : result.score()), INK),
                metric("기록된 결석", official == null ? "확인 필요" : official.absent() + "교시", INK),
                metric("F 기준까지", limit, untilF != null && untilF == 0 ? RED : BLUE)), BorderLayout.CENTER);
        page.add(top, BorderLayout.NORTH);

        var schoolRows = data.weekly().getOrDefault(course.id(), List.of());
        JPanel weekly = tableSurface();
        JLabel caption = label("주차별 전자출결", 13, MEDIUM, INK);
        caption.setBorder(new EmptyBorder(10, TABLE_INSET, 10, TABLE_INSET));
        weekly.add(caption, BorderLayout.NORTH);
        if (schoolRows.isEmpty()) {
            JLabel empty = label("학교 기록을 갱신하면 주차별 전자출결이 여기에 표시됩니다.", 14, Font.PLAIN, MUTED);
            empty.setBorder(new EmptyBorder(INSET, INSET, INSET, INSET));
            empty.setVerticalAlignment(SwingConstants.TOP);
            weekly.add(empty, BorderLayout.CENTER);
        } else {
            var rows = new java.util.ArrayList<Object[]>();
            int priorWeek = 0;
            for (var lesson : schoolRows) {
                String week = lesson.week() == priorWeek ? "" : lesson.week() + "주차";
                priorWeek = lesson.week();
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
        page.add(weekly, BorderLayout.CENTER);
        return page;
    }

    private static String pointsText(java.math.BigDecimal points) {
        return points == null ? "확인 필요" : points.stripTrailingZeros().toPlainString() + "점";
    }

    private JPanel itemPage(Kind kind) {
        boolean videos = kind == Kind.VIDEO;
        JPanel page = tableSurface();
        JPanel listArea = new JPanel(new BorderLayout());
        listArea.setOpaque(false);
        JLabel count = label("", 13, Font.PLAIN, MUTED);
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
        JPanel controls = row(12, count, choices);
        JComboBox<Object> courseFilter = videos ? null : noticeCourseFilter();
        JPanel toolbar = videos ? controls : bar(controls, courseFilter);
        toolbar.setBorder(new EmptyBorder(10, TABLE_INSET, 10, TABLE_INSET));
        page.add(toolbar, BorderLayout.NORTH);
        page.add(listArea, BorderLayout.CENTER);
        Runnable list = () -> {
            List<Item> candidates = itemCandidates(data, videos);
            List<Item> visible = filteredItems(candidates, videos);
            displayedItems = visible.isEmpty() ? null : visible;
            count.setText(visible.size() + "건");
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
        if (courseFilter != null) courseFilter.addActionListener(event -> {
            noticeCourseId = courseFilter.getSelectedItem() instanceof Course course ? course.id() : null;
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
        return videos ? candidates.stream().filter(item -> !unfinishedVideos || item.needsAction()).toList()
                : visibleNotices(candidates, noticeCourseId, noticeScope, now());
    }

    private static boolean sameRows(List<Item> displayed, List<Item> updated, boolean videos, boolean showPosted) {
        if (displayed.size() != updated.size()) return false;
        for (int i = 0; i < displayed.size(); i++) {
            Item before = displayed.get(i);
            Item after = updated.get(i);
            if (!before.id().equals(after.id()) || !before.courseId().equals(after.courseId())
                    || !before.title().equals(after.title()) || before.kind() != after.kind()
                    || !Objects.equals(before.due(), after.due())
                    || (videos && (before.state() != after.state() || !Objects.equals(before.progress(), after.progress())))
                    || (!videos && showPosted && !Objects.equals(before.postedAt(), after.postedAt()))) return false;
        }
        return true;
    }

    private JComboBox<Object> noticeCourseFilter() {
        var filter = new JComboBox<>();
        filter.addItem("모든 과목");
        if (data != null) {
            for (Course course : data.courses()) {
                filter.addItem(course);
                if (course.id().equals(noticeCourseId)) filter.setSelectedItem(course);
            }
        }
        filter.getAccessibleContext().setAccessibleName("공지 과목 필터");
        filter.setCursor(HAND);
        filter.setPreferredSize(new Dimension(Math.min(236, Math.max(146, filter.getPreferredSize().width)), CONTROL));
        filter.setEnabled(filter.getItemCount() > 1);
        return filter;
    }

    static List<Item> visibleNotices(List<Item> candidates, String courseId, DeadlineScope scope, LocalDateTime now) {
        var matching = candidates.stream().filter(item -> (courseId == null || courseId.equals(item.courseId()))
                && scope.includes(item, now));
        if (scope == DeadlineScope.ALL) {
            matching = matching.sorted(Comparator.comparing(Item::postedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(Item::id));
        }
        return matching.toList();
    }

    private DataTable itemTable(List<Item> items, boolean videos) {
        boolean showPosted = !videos && noticeScope == DeadlineScope.ALL;
        String[] columns = videos ? new String[]{"차시", "과목", "학습 마감", "진도", "상태"}
                : showPosted ? new String[]{"제목", "과목", "종류", "게시 시간", "마감 일시"}
                : new String[]{"제목", "과목", "종류", "마감 일시"};
        var rows = items.stream().map(item -> {
            String course = data.courseName(item.courseId());
            String due = formatDateTime(item.due());
            if (videos) return new Object[]{item.title(), course, due, new DataTable.Progress(item.progress()), item.state()};
            if (showPosted) return new Object[]{item.title(), course, item.kind(),
                    item.postedAt() == null ? "—" : formatDateTime(item.postedAt()), due};
            return new Object[]{item.title(), course, item.kind(), due};
        }).toList();
        var table = new DataTable(columns, rows, index -> showItem(items.get(index)));
        var positions = table.getColumnModel();
        positions.getColumn(0).setPreferredWidth(310);
        positions.getColumn(1).setPreferredWidth(146);
        fixedWidth(table, videos ? 2 : 3, 156);
        fixedWidth(table, videos ? 3 : 2, videos ? 108 : 88);
        if (videos || showPosted) fixedWidth(table, 4, videos ? 116 : 156);
        return table;
    }

    void saveSchedule(Item item, Runnable onSaved) { app.savePersonalSchedule(item, onSaved); }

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
            JButton edit = button("수정", () -> {
                popup.dispose();
                calendar.editSchedule(item);
            });
            JButton delete = button("삭제", null, ButtonVariant.DESTRUCTIVE, () -> confirmScheduleDeletion(popup, item));
            popup.actions(row(0, delete), close, edit);
        } else if (item.url().isBlank()) {
            popup.actions(status, close);
        } else {
            JButton source = button("원본 열기", Glyph.NORTH_EAST, ButtonVariant.OUTLINE, () -> {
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

    void petSettings() {
        var popup = new AppDialog(this, "펫 설정", 560, petSettingsContent());
        JButton close = popup.closeButton("완료");
        popup.actions(null, close);
        popup.open();
    }

    private JPanel petSettingsContent() {
        JSlider size = new JSlider(PetWindow.MIN_SIZE, PetWindow.MAX_SIZE, app.petSize());
        size.getAccessibleContext().setAccessibleName("펫 크기");
        size.setOpaque(false);
        JLabel value = label(size.getValue() + " px", 13, MEDIUM, BLUE);
        JComponent avatar = new JComponent() {
            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D pen = (Graphics2D) graphics.create();
                pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                pen.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                int pixels = Math.round(size.getValue() * 0.46f);
                PetWindow.drawAvatar(pen, app.petPhoto(), (getWidth() - pixels) / 2, (getHeight() - pixels) / 2, pixels);
                pen.dispose();
            }
        };
        JPanel preview = surface(new BorderLayout(), 12);
        preview.setBackground(PALE_BLUE);
        preview.setPreferredSize(new Dimension(156, 158));
        preview.add(avatar, BorderLayout.CENTER);
        JLabel caption = label("미리보기", 12, Font.PLAIN, MUTED);
        caption.setHorizontalAlignment(SwingConstants.CENTER);
        preview.add(caption, BorderLayout.SOUTH);
        size.addChangeListener(event -> {
            int pixels = size.getValue();
            value.setText(pixels + " px");
            avatar.repaint();
            if (!size.getValueIsAdjusting()) app.resizePet(pixels);
        });

        JButton visibility = button(app.isPetVisible() ? "펫 숨기기" : "펫 표시", null, ButtonVariant.SECONDARY, null);
        visibility.addActionListener(event -> {
            app.setPetVisible(!app.isPetVisible());
            visibility.setText(app.isPetVisible() ? "펫 숨기기" : "펫 표시");
        });
        JPanel dimensions = section(new BorderLayout(0, 6), 0);
        dimensions.add(bar(label("펫 크기", 14, MEDIUM, INK), value), BorderLayout.NORTH);
        dimensions.add(size, BorderLayout.CENTER);
        JPanel controls = section(new GridLayout(3, 1, 0, 9), 0);
        controls.add(bar(label("바탕화면 표시", 14, MEDIUM, INK), visibility));
        controls.add(dimensions);
        controls.add(bar(label("펫 사진", 14, MEDIUM, INK), row(8,
                button("초기화", null, ButtonVariant.GHOST, () -> app.resetPhoto(avatar::repaint)),
                button("사진 선택", () -> app.choosePhoto(preview, avatar::repaint)))));
        JPanel panel = section(new BorderLayout(GUTTER, 0), 0);
        panel.add(preview, BorderLayout.WEST);
        panel.add(controls, BorderLayout.CENTER);
        return panel;
    }

    private void schoolMenu() {
        if (!app.hasSchoolSession()) return;
        JPopupMenu menu = new JPopupMenu();
        JMenuItem refresh = new JMenuItem("기록 새로고침", Glyph.REFRESH);
        refresh.setCursor(HAND);
        refresh.setEnabled(!app.isSyncingSchool());
        refresh.addActionListener(event -> app.refreshSchool());
        menu.add(refresh);
        menu.addSeparator();
        JMenuItem logout = new JMenuItem("로그아웃", Glyph.EXIT);
        logout.setCursor(HAND);
        logout.setForeground(RED);
        logout.addActionListener(event -> app.logoutSchool());
        menu.add(logout);
        menu.show(connect, connect.getWidth() - menu.getPreferredSize().width, connect.getHeight() + 4);
    }

    private static void fixedWidth(JTable table, int index, int width) {
        var column = table.getColumnModel().getColumn(index);
        column.setMinWidth(width);
        column.setMaxWidth(width);
        column.setPreferredWidth(width);
    }

}
