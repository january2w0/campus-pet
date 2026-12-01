package campuspet;

import campuspet.school.SchoolBrowser;
import campuspet.school.ElectronicAttendance;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.options.FormData;
import com.microsoft.playwright.options.RequestOptions;
import com.microsoft.playwright.Dialog;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.WaitUntilState;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static campuspet.AcademicData.*;
import static campuspet.school.SchoolBrowser.*;

/** 화면별 학교 조회 범위를 정하고 수강 과목, 출결 및 온라인 강의 데이터를 가져온다. */
final class SchoolSync {
    record Board(String courseId, Kind kind) {}

    /** 조회 결과와 완료된 범위를 함께 전달해, DB가 덜 읽은 목록의 기존 기록을 보존할 수 있게 한다. */
    record Download(List<Course> courses, List<Item> items, List<OnlineAttendance> onlineAttendance,
                    List<String> warnings, Map<String, AttendanceTotals> electronicAttendance,
                    Map<String, List<ElectronicAttendance.Lesson>> weeklyAttendance, Set<String> replacedVideoIds,
                    boolean checkedNoticeExams, boolean fullRoster, Set<Board> completeBoards) {
        Download(List<Course> courses, List<Item> items, List<OnlineAttendance> onlineAttendance,
                 List<String> warnings, Map<String, AttendanceTotals> electronicAttendance,
                 Map<String, List<ElectronicAttendance.Lesson>> weeklyAttendance) {
            this(courses, items, onlineAttendance, warnings, electronicAttendance, weeklyAttendance, Set.of(), false, false, Set.of());
        }
    }

    record OnlineAttendance(String courseId, String counts, String source) {}

    enum Scope {
        CALENDAR("캘린더"), ATTENDANCE("출결"), VIDEOS("온라인 강의"), NOTICES("공지");

        final String label;
        Scope(String label) { this.label = label; }
    }

    enum CoursePage {
        ASSIGNMENTS("report", "report_list_form.acl"),
        NOTICES("notice", "notice_list_form.acl"),
        VIDEOS("lecture_weeks", "online_list_form.acl"),
        PLAN("plan", "plan_form.acl"),
        ONLINE_ATTENDANCE("attend", "attendance_list_form.acl"),
        ELECTRONIC_ATTENDANCE("", "");

        final String menu;
        final String path;

        CoursePage(String menu, String path) {
            this.menu = menu;
            this.path = path;
        }
    }

    record Request(Scope scope, String courseId, String courseName) {
        static Request page(Scope scope) { return new Request(scope, "", ""); }
        static Request attendance(Course course) { return new Request(Scope.ATTENDANCE, course.id(), course.name()); }

        boolean covers(Request other) {
            return equals(other) || scope == Scope.CALENDAR && other.scope() == Scope.NOTICES;
        }
    }

    record CourseEntry(String id, String name) {}

    private record Plan(Course course, int weeks) {}

    private static final String COURSE_SELECTOR = "em.sub_open[onclick^='eclassRoom(']";
    private static final Pattern COURSE_KEY = Pattern.compile("eclassRoom\\('([A-Z0-9]+)'\\)");
    private static final Pattern POINTS = Pattern.compile("출석\\s*\\(\\s*(\\d+(?:\\.\\d+)?)\\s*%\\s*\\)");
    private static final Pattern VIDEO_ID = Pattern.compile(
            "viewGo\\(\\s*'([0-9]+)',\\s*'([0-9]+)',\\s*'([0-9]{12})'(?:\\s*,\\s*'[^']*'\\s*,\\s*'([^']*)')?");
    private static final Pattern EMPTY_VIDEO_LIST = Pattern.compile("^조회할 자료가 없습니다[.]?$");
    private static final Pattern OUTSIDE_STUDY_PERIOD = Pattern.compile("^학습 기간이 아닙니다[.]?$");
    private static final String VIDEO_WEEKS = "#contents .wb-on[id^='week-']:visible";
    private static final Pattern VIDEO_WEEK_TITLE = Pattern.compile("^(\\d+)주차 · ");
    private static final String VIDEO_LINKS = "#contents span[onclick^='viewGo(']:visible";
    private static final Pattern PROGRESS = Pattern.compile("(?<!\\d)([0-9]{1,3})\\s*%");
    private static final Pattern TOTAL = Pattern.compile("총\\s*수업\\s*(?:교시|시수)\\s*[:：]?\\s*(\\d{1,3})");
    private static final Pattern WEEK = Pattern.compile("^(?:제\\s*)?(\\d{1,2})(?:\\s*주(?:차)?)?$");
    private static final Pattern WEEK_FIELD = Pattern.compile("(?:주요학습내용|학습목표|수업운영방법|학습준비사항|교재\\s*,\\s*참고도서)\\s*[:：]");
    private static final DateTimeFormatter VIDEO_DATE = DateTimeFormatter.ofPattern("uuuuMMddHHmm").withResolverStyle(ResolverStyle.STRICT);

    /** 출결은 과목 하나를, 그 외 화면은 현재 수강 목록에 속한 과목들을 읽는다. */
    static Download read(SchoolBrowser browser, Request request, Consumer<String> progress,
                         BiConsumer<String, Long> timing) {
        try {
            if (request.scope() == Scope.ATTENDANCE) {
                return readAttendance(browser, new CourseEntry(request.courseId(), request.courseName()), progress, timing);
            }
            long homeStart = System.nanoTime();
            browser.openClassHome();
            List<CourseEntry> entries = courseEntries(browser.page);
            timing.accept("e-Class 로그인·과목 목록", System.nanoTime() - homeStart);
            return readPage(browser, request.scope(), entries, progress, timing);
        } catch (PlaywrightException failure) {
            throw new IllegalStateException("학교 화면을 불러오지 못했습니다. 잠시 뒤 다시 시도해 주세요.");
        }
    }

    /** 캘린더에서만 과제 목록의 양식을 받아, 같은 과목의 시험·공지 첫 페이지 조회에 재사용한다. */
    private static Download readPage(SchoolBrowser browser, Scope scope, List<CourseEntry> entries,
                                     Consumer<String> progress, BiConsumer<String, Long> timing) {
        var assignmentListForm = new AtomicReference<String>();
        Consumer<com.microsoft.playwright.Request> captureAssignmentForm = request -> {
            if (request.method().equals("POST") && request.url().equals(ECLASS + "/ilos/st/course/report_list.acl")) {
                assignmentListForm.set(request.postData());
            }
        };
        if (scope == Scope.CALENDAR) browser.page.onRequest(captureAssignmentForm);
        try {
            return readCourses(browser.page, scope, entries, progress, timing, assignmentListForm);
        } finally {
            if (scope == Scope.CALENDAR) browser.page.offRequest(captureAssignmentForm);
        }
    }

    /** 과목을 순서대로 열어 필요한 메뉴를 읽고, 실패한 과목은 경고로 남긴다. */
    private static Download readCourses(Page page, Scope scope, List<CourseEntry> entries, Consumer<String> progress,
                                        BiConsumer<String, Long> timing, AtomicReference<String> assignmentListForm) {
        List<Course> courses = new ArrayList<>();
        List<Item> activities = new ArrayList<>();
        Set<String> replacedVideoIds = new HashSet<>();
        List<String> warnings = new ArrayList<>();
        Set<Board> completeBoards = new HashSet<>();
        CoursePage firstPage = switch (scope) {
            case CALENDAR -> CoursePage.ASSIGNMENTS;
            case VIDEOS -> CoursePage.VIDEOS;
            case NOTICES -> CoursePage.NOTICES;
            case ATTENDANCE -> throw new IllegalArgumentException("출결은 과목을 선택해 조회해야 합니다.");
        };
        for (int index = 0; index < entries.size(); index++) {
            CourseEntry course = entries.get(index);
            courses.add(emptyCourse(course));
            progress.accept(scope.label + " 가져오는 중 · " + (index + 1) + "/" + entries.size() + " 과목");
            assignmentListForm.set(null);
            long courseStart = System.nanoTime();
            boolean menuOpened;
            try {
                menuOpened = openCourseMenu(page, course.id(), firstPage);
            } catch (PlaywrightException | IllegalArgumentException failure) {
                warnings.add(course.name() + " 강의실");
                continue;
            } finally {
                timing.accept("e-Class 강의실 열기", System.nanoTime() - courseStart);
            }
            switch (scope) {
                case CALENDAR -> {
                    if (menuOpened) readSection(warnings, course, "과제", timing,
                            () -> SchoolBoards.readBoard(page, course, Kind.ASSIGNMENT, activities, warnings, completeBoards, timing, false, null));
                    long boardsStart = System.nanoTime();
                    var boards = SchoolBoards.prefetchCalendarBoards(page, course.id(), assignmentListForm.get());
                    timing.accept("e-Class 시험·공지 목록 병렬 조회", System.nanoTime() - boardsStart);
                    readSection(warnings, course, "시험", timing,
                            () -> SchoolBoards.readBoard(page, course, Kind.EXAM, activities, warnings, completeBoards, timing, false, boards.get(Kind.EXAM)));
                    readSection(warnings, course, "시험 공지", timing,
                            () -> SchoolBoards.readBoard(page, course, Kind.NOTICE, activities, warnings, completeBoards, timing, true, boards.get(Kind.NOTICE)));
                }
                case VIDEOS -> {
                    if (menuOpened) readSection(warnings, course, "온라인 강의", timing,
                            () -> readVideos(page, course, activities, replacedVideoIds, completeBoards));
                }
                case NOTICES -> {
                    if (menuOpened) readSection(warnings, course, "공지", timing,
                            () -> SchoolBoards.readBoard(page, course, Kind.NOTICE, activities, warnings, completeBoards, timing, false, null));
                }
                case ATTENDANCE -> throw new IllegalArgumentException("출결은 과목을 선택해 조회해야 합니다.");
            }
        }
        return new Download(courses, activities, List.of(), warnings, Map.of(), Map.of(), Set.copyOf(replacedVideoIds),
                scope == Scope.CALENDAR, true, Set.copyOf(completeBoards));
    }

    /** 강의계획서의 규칙과 e-Class 출석, 학교 전자출결 합계 및 차시 기록을 조합한다. */
    private static Download readAttendance(SchoolBrowser browser, CourseEntry entry, Consumer<String> progress,
                                           BiConsumer<String, Long> timing) {
        progress.accept(entry.name() + " 출결 가져오는 중…");
        Page page = browser.page;
        List<String> warnings = new ArrayList<>();
        List<OnlineAttendance> online = new ArrayList<>();
        Plan plan;
        ElectronicAttendance.CourseRow row;
        // Let the attendance site's course list load while e-Class serves the syllabus.
        try (Page attendanceList = ElectronicAttendance.openList(page)) {
            plan = readPlan(page, entry, warnings, timing);
            readOnlineAttendance(page, entry, warnings, timing, plan, online);
            long attendanceStart = System.nanoTime();
            progress.accept(entry.name() + " 전자출결 가져오는 중…");
            row = ElectronicAttendance.read(attendanceList, entry.id());
            timing.accept("전자출결 상세", System.nanoTime() - attendanceStart);
        }
        if (row == null) {
            warnings.add(entry.name() + " 전자출결");
            return new Download(List.of(plan.course()), List.of(), online, warnings, Map.of(), Map.of());
        }
        Course course = plan.course();
        // 총 교시가 명시되지 않았으면 확인된 수업 주 수와 주간 교시로 계산한다.
        if (course.totalPeriods() == null && plan.weeks() > 0 && row.weeklyPeriods() > 0) {
            course = new Course(course.id(), course.name(), plan.weeks() * row.weeklyPeriods(), course.points(),
                    course.absenceDeduction(), course.lateDeduction(), course.earlyDeduction(), course.syllabusUrl());
        }
        Map<String, List<ElectronicAttendance.Lesson>> weekly = Map.of();
        if (row.lessons() == null) warnings.add(entry.name() + " 주차별 출결");
        else weekly = Map.of(entry.id(), row.lessons());
        var totals = new AttendanceTotals(row.present(), row.late(), row.early(), row.absent());
        return new Download(List.of(course), List.of(), online, warnings, Map.of(entry.id(), totals), weekly);
    }

    private static void readOnlineAttendance(Page page, CourseEntry entry, List<String> warnings,
                                             BiConsumer<String, Long> timing, Plan plan, List<OnlineAttendance> online) {
        readSection(warnings, entry, "출석", timing, () -> {
            var attendance = CoursePage.ONLINE_ATTENDANCE;
            if (plan.course().syllabusUrl().isEmpty()) {
                // A pending redirect on the failed plan page can interrupt the next navigation.
                try (Page fresh = page.context().newPage()) {
                    if (openCourseMenu(fresh, entry.id(), attendance)) addOnlineAttendance(fresh, entry, online);
                }
            } else if (openCourseMenuPage(page, attendance.menu, attendance.path)) {
                addOnlineAttendance(page, entry, online);
            }
        });
    }

    private static void addOnlineAttendance(Page page, CourseEntry course, List<OnlineAttendance> online) {
        String overview = onlineCounts(page.locator("#contents").innerText());
        if (!overview.isBlank()) online.add(new OnlineAttendance(course.id(), overview, courseReference(page.url(), course.id())));
    }

    /** 출석 배점, 교시당 감점과 확인 가능한 수업 주 수를 강의계획서에서 읽는다. */
    private static Plan readPlan(Page page, CourseEntry entry, List<String> warnings, BiConsumer<String, Long> timing) {
        long start = System.nanoTime();
        try {
            if (openCourseMenu(page, entry.id(), CoursePage.PLAN)) {
                String text = page.locator("#contents").innerText();
                Matcher hours = TOTAL.matcher(text);
                Integer total = hours.find() ? Integer.valueOf(hours.group(1)) : null;
                Course course = new Course(entry.id(), entry.name(), total, points(text),
                        perPeriodDeduction(text, Mark.ABSENT), perPeriodDeduction(text, Mark.LATE),
                        perPeriodDeduction(text, Mark.EARLY), courseReference(page.url(), entry.id()));
                return new Plan(course, plannedWeeks(page));
            }
        } catch (PlaywrightException failure) {
            warnings.add(entry.name() + " 강의계획서");
        } finally {
            timing.accept("e-Class 강의계획서", System.nanoTime() - start);
        }
        return new Plan(emptyCourse(entry), 0);
    }

    private static Course emptyCourse(CourseEntry entry) {
        return new Course(entry.id(), entry.name(), null, null, null, null, null, "");
    }

    @SuppressWarnings("unchecked")
    private static int plannedWeeks(Page page) {
        var tables = (List<List<List<String>>>) page.locator("#contents table").evaluateAll("""
                tables => tables.map(table => [...table.rows].map(row => [...row.cells].map(cell => cell.innerText)))
                """);
        for (List<List<String>> rows : tables) {
            int count = populatedWeeks(rows);
            if (count > 0) return count;
        }
        return 0;
    }

    /** 내용이 입력되어 있고 1주차부터 이어지는 주차만 수업 주로 인정한다. */
    static int populatedWeeks(List<List<String>> rows) {
        if (rows.stream().noneMatch(row -> !row.isEmpty() && row.get(0).strip().equals("주차"))) return 0;
        List<Integer> weeks = new ArrayList<>();
        for (var row : rows) {
            if (row.size() < 2) continue;
            String content = WEEK_FIELD.matcher(row.get(1)).replaceAll("").replace('\u00a0', ' ').replace('\u200b', ' ');
            if (content.isBlank()) continue;
            Matcher match = WEEK.matcher(row.get(0).strip());
            if (match.matches()) weeks.add(Integer.parseInt(match.group(1)));
        }
        var distinct = weeks.stream().distinct().sorted().toList();
        if (distinct.isEmpty() || distinct.get(0) != 1 || distinct.get(distinct.size() - 1) != distinct.size()) return 0;
        return distinct.size();
    }

    @SuppressWarnings("unchecked")
    /** 수강 목록에서 정규 과목만 선택한다. 인식할 수 없는 목록 구조는 실패로 처리한다. */
    static List<CourseEntry> courseEntries(Page page) {
        var roster = page.locator("#contentsIndex .m-box2:has(> .title-01:has-text('수강과목')) > ol");
        var empty = Pattern.compile("^(?:조회할 자료가 없습니다|(?:등록된 |수강 중인 )?(?:수강)?과목이 없습니다)[.]?$");
        roster.locator(COURSE_SELECTOR).or(roster.getByText(empty)).first()
                .waitFor(new Locator.WaitForOptions().setTimeout(12_000));
        var rows = (List<List<String>>) roster.locator(":scope > li:not(.term_info)").evaluateAll("""
                rows => rows.map(row => {
                  const link = row.querySelector('em.sub_open');
                  return [link?.getAttribute('onclick') || '', (link || row).textContent.trim()];
                })
                """);
        var entries = new java.util.LinkedHashMap<String, CourseEntry>();
        boolean confirmed = false;
        for (var row : rows) {
            String name = normalizeCourseName(row.get(1));
            if (row.get(0).isEmpty() && name.isEmpty()) continue;
            if (row.get(0).isEmpty() && empty.matcher(name).matches()) {
                confirmed = true;
                continue;
            }
            Matcher key = COURSE_KEY.matcher(row.get(0));
            if (!key.find() || name.isEmpty()) throw new IllegalStateException("수강과목 목록을 확인할 수 없습니다.");
            confirmed = true;
            String id = key.group(1);
            if (id.startsWith("A")) entries.putIfAbsent(id, new CourseEntry(id, name));
        }
        if (!confirmed) throw new IllegalStateException("수강과목 목록을 확인할 수 없습니다.");
        return List.copyOf(entries.values());
    }

    /** 강의실을 선택한 뒤 메뉴로 바로 이동한다. 바로 열 수 없으면 학교의 일반 메뉴로 이동한다. */
    private static boolean openCourseMenu(Page page, String courseId, CoursePage target) {
        if (selectClassroom(page, courseId)) {
            String destination = ECLASS + "/ilos/st/course/" + target.path;
            try {
                navigate(page, destination);
                if (page.url().equals(destination) && page.locator("#menu_" + target.menu).isVisible()
                        && page.locator("#contents").count() > 0
                        && (target != CoursePage.VIDEOS || videoCourseMatches(page, courseId))) return true;
            } catch (PlaywrightException unavailable) {
                // The normal course menu also handles pages that require navigation through the classroom.
            }
        }
        selectCourseFromHome(page, courseId);
        if (!openCourseMenuPage(page, target.menu, target.path)) return false;
        if (target == CoursePage.VIDEOS && !videoCourseMatches(page, courseId)) {
            throw new IllegalArgumentException("학교 강의 목록에서 선택한 과목을 확인하지 못했습니다.");
        }
        return true;
    }

    /** 온라인 강의 목록의 과목 키로 현재 선택된 강의실을 확인한다. */
    private static boolean videoCourseMatches(Page page, String courseId) {
        return courseId.equals(page.locator("input[name=KJ_KEY], input[name=_KJKEY]")
                .evaluateAll("fields => fields.find(field => field.value)?.value || ''"));
    }

    static void selectCourseFromHome(Page page, String courseId) {
        if (!page.url().equals(COURSE_HOME)) openClassHome(page);
        page.locator(COURSE_SELECTOR + "[onclick*='" + courseId + "']:visible").first()
                .click(new Locator.ClickOptions().setNoWaitAfter(true));
        waitForCoursePage(page, "submain_form.acl");
        page.locator("#menu_plan").waitFor();
    }

    // The e-Class selector changes the active course in the server session before opening its menu.
    static boolean selectClassroom(Page page, String courseId) {
        String room = "/ilos/st/course/submain_form.acl";
        var options = RequestOptions.create().setTimeout(13_000).setMaxRedirects(0)
                .setHeader("Origin", ECLASS).setHeader("Referer", COURSE_HOME).setHeader("X-Requested-With", "XMLHttpRequest")
                .setForm(FormData.create().set("KJKEY", courseId).set("returnData", "json").set("returnURI", room).set("encoding", "utf-8"));
        APIResponse response = null;
        try {
            response = page.context().request().post(ECLASS + "/ilos/st/course/eclass_room2.acl", options);
            if (response.status() == 429 || response.status() == 503 && response.headers().containsKey("retry-after"))
                throw new SchoolBrowser.RequestLimited();
            if (!response.ok()) return false;
            var selected = JSON.fromJson(response.text(), ClassroomSelection.class);
            return selected != null && !selected.isError() && (room.equals(selected.returnURL()) || (ECLASS + room).equals(selected.returnURL()));
        } catch (PlaywrightException | JsonParseException unavailable) {
            return false;
        } finally {
            if (response != null) response.dispose();
        }
    }

    private record ClassroomSelection(boolean isError, String returnURL) {}
    private static final Gson JSON = new Gson();

    static boolean openCourseMenuPage(Page page, String menu, String path) {
        Locator link = page.locator("#menu_" + menu);
        if (link.count() == 0) return false;
        String href = link.getAttribute("href");
        if (("/ilos/st/course/" + path).equals(href) && link.isVisible()) {
            try {
                navigate(page, ECLASS + href);
                if (page.url().equals(ECLASS + href)) {
                    page.locator("#contents").waitFor();
                    return true;
                }
            } catch (PlaywrightException unavailable) {
                // Try the normal menu when the linked page is not ready.
            }
        }
        link.click();
        waitForCoursePage(page, path);
        page.locator("#contents").waitFor();
        return true;
    }

    static void waitForCoursePage(Page page, String path) {
        Pattern url = Pattern.compile("^https://eclass\\.tukorea\\.ac\\.kr/ilos/st/course/" + Pattern.quote(path) + "(?:\\?.*)?$");
        page.waitForURL(url, new Page.WaitForURLOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
    }

    /** 한 메뉴의 파싱 실패를 기록하면서 다른 메뉴는 계속 읽고 조회 시간을 측정한다. */
    private static void readSection(List<String> warnings, CourseEntry course, String section,
                                    BiConsumer<String, Long> timing, Runnable read) {
        long start = System.nanoTime();
        try { read.run(); }
        catch (PlaywrightException | IllegalArgumentException failure) { warnings.add(course.name() + " " + section); }
        finally { timing.accept("e-Class " + section, System.nanoTime() - start); }
    }

    /** e-Class는 선택된 주차의 영상만 내려준다. 모든 주차를 확인한 뒤에만 기존 목록을 교체한다. */
    static void readVideos(Page page, CourseEntry course, List<Item> activities,
                           Set<String> replacedVideoIds, Set<Board> completeBoards) {
        videoResult(page).first().waitFor();
        var weeks = page.locator(VIDEO_WEEKS).all();
        boolean complete = true;
        for (var week : weeks) {
            openVideoWeek(page, week);
            complete &= readVideoWeek(page, course, activities, replacedVideoIds);
        }
        if (weeks.isEmpty()) complete = readVideoWeek(page, course, activities, replacedVideoIds);
        if (complete) completeBoards.add(new Board(course.id(), Kind.VIDEO));
    }

    @SuppressWarnings("unchecked")
    private static boolean readVideoWeek(Page page, CourseEntry course, List<Item> activities,
                                         Set<String> replacedVideoIds) {
        var lessons = (List<List<String>>) page.locator(VIDEO_LINKS).evaluateAll("""
                    links => links.map(el => {
                      let node = el.parentElement;
                      let area = '';
                      while (node && node.id !== 'contents') {
                        if (node.querySelectorAll('span[onclick^="viewGo("]').length > 1) break;
                        const value = node.innerText || '';
                        if (value.includes('출석인정기간') || /[0-9]+%/.test(value)) {
                          area = value;
                          break;
                        }
                        node = node.parentElement;
                      }
                      return [el.getAttribute('onclick'), el.innerText, area];
                    })
                    """);
        boolean complete = page.locator("#lecture_form .lecture-box").getByText(OUTSIDE_STUDY_PERIOD).count() == 0
                && (!lessons.isEmpty() || page.locator("#contents").getByText(EMPTY_VIDEO_LIST).isVisible());
        for (var lesson : lessons) {
            Matcher match = VIDEO_ID.matcher(lesson.get(0));
            if (!match.find()) {
                complete = false;
                continue;
            }
            Integer percent = percent(lesson.get(2));
            State state = percent == null ? State.UNKNOWN : percent >= 100 ? State.WATCHED
                    : percent == 0 ? State.NOT_WATCHED : State.WATCHING;
            LocalDateTime due = null;
            try { due = LocalDateTime.parse(match.group(3), VIDEO_DATE); }
            catch (java.time.DateTimeException invalidDate) { /* Some classes omit an explicit deadline. */ }
            String videoId = videoId(course.id(), match);
            String previousId = legacyVideoId(course.id(), match);
            if (!previousId.equals(videoId)) replacedVideoIds.add(previousId);
            activities.add(new Item(videoId,
                    course.id(), Kind.VIDEO, videoTitle(match, lesson.get(1)),
                    due, state, null, percent, "", courseReference(page.url(), course.id()), now()));
        }
        return complete;
    }

    /** 목록의 영상 키와 제목을 대조해 사용자가 고른 영상을 플레이어에서 연다. */
    static void openVideo(Page page, Item video, Predicate<String> confirm) {
        if (!openCourseMenu(page, video.courseId(), CoursePage.VIDEOS)) {
            throw new IllegalStateException("학교 온라인 강의 목록을 열 수 없습니다.");
        }
        videoResult(page).first().waitFor();
        var week = VIDEO_WEEK_TITLE.matcher(video.title());
        if (week.find()) {
            Locator tab = page.locator(VIDEO_WEEKS).and(page.locator("#week-" + week.group(1)));
            if (tab.count() > 0) openVideoWeek(page, tab);
        }
        Locator lessons = page.locator(VIDEO_LINKS);
        @SuppressWarnings("unchecked")
        var actions = (List<String>) lessons.evaluateAll("links => links.map(link => link.getAttribute('onclick'))");
        List<Locator> matching = new ArrayList<>();
        for (int index = 0; index < actions.size(); index++) {
            Matcher match = VIDEO_ID.matcher(actions.get(index));
            if (!match.find()) continue;
            if (!video.id().equals(videoId(video.courseId(), match))
                    && !video.id().equals(legacyVideoId(video.courseId(), match))) continue;
            Locator lesson = lessons.nth(index);
            if (video.title().equals(videoTitle(match, lesson.innerText()))) {
                openVideoPlayer(page, lesson, confirm);
                return;
            }
            matching.add(lesson);
        }
        if (matching.size() == 1) {
            openVideoPlayer(page, matching.get(0), confirm);
            return;
        }
        throw new IllegalStateException("학교 온라인 강의 목록에서 이 영상을 찾을 수 없습니다.");
    }

    /** 주차 요청이 끝나고 이전 목록 요소가 교체되면 새 영상 목록을 읽을 수 있다. */
    private static void openVideoWeek(Page page, Locator tab) {
        if (tab.and(page.locator(".wb-choice")).count() > 0) return;
        var oldResult = videoResult(page).first().elementHandle();
        try {
            var response = page.waitForResponse(ECLASS + "/ilos/st/course/online_list.acl", tab::click);
            if (response.status() == 429 || response.status() == 503 && response.headers().containsKey("retry-after")) {
                throw new SchoolBrowser.RequestLimited();
            }
            if (!response.ok() || response.finished() != null) {
                throw new IllegalArgumentException("학교에서 주차별 영상 목록을 불러오지 못했습니다.");
            }
            page.waitForFunction("oldResult => !oldResult.isConnected", oldResult);
            videoResult(page).first().waitFor();
        } finally {
            oldResult.dispose();
        }
    }

    private static Locator videoResult(Page page) {
        return page.locator(VIDEO_LINKS)
                .or(page.locator("#contents").getByText(EMPTY_VIDEO_LIST))
                .or(page.locator("#lecture_form .lecture-box").getByText(OUTSIDE_STUDY_PERIOD));
    }

    static void openCoursePage(Page page, String course, CoursePage target) {
        if (target == CoursePage.ELECTRONIC_ATTENDANCE) {
            ElectronicAttendance.openCourse(page, course);
            return;
        }
        if (!openCourseMenu(page, course, target)) throw new IllegalStateException("학교에서 이 과목의 페이지를 열 수 없습니다.");
    }

    private static String videoId(String courseId, Matcher match) {
        String itemId = match.group(4);
        if (itemId == null || itemId.isBlank()) return legacyVideoId(courseId, match);
        return schoolItemId(courseId, Kind.VIDEO, match.group(1) + ":" + match.group(2) + ":" + itemId);
    }

    /** 이전 앱의 영상 ID로 저장된 항목도 찾고, 새 ID로 바꿀 수 있게 한다. */
    private static String legacyVideoId(String courseId, Matcher match) {
        return schoolItemId(courseId, Kind.VIDEO, match.group(1) + ":" + match.group(2));
    }

    private static String videoTitle(Matcher match, String title) {
        return match.group(1) + "주차 · " + title.strip();
    }

    private static void openVideoPlayer(Page page, Locator lesson, Predicate<String> confirm) {
        var canceled = new AtomicBoolean();
        Consumer<Dialog> handler = dialog -> {
            if (("confirm".equals(dialog.type()) || "alert".equals(dialog.type())) && confirm.test(dialog.message())) dialog.accept();
            else {
                canceled.set(true);
                dialog.dismiss();
            }
        };
        page.onDialog(handler);
        try {
            page.bringToFront();
            lesson.click();
            try {
                page.waitForCondition(() -> canceled.get() || page.isClosed()
                            || page.url().startsWith(ECLASS + "/ilos/st/course/online_view_form.acl"),
                        new Page.WaitForConditionOptions().setTimeout(9_000));
            } catch (TimeoutError awaitingSchoolPrompt) {
                // Keep the school window available for any authentication prompt displayed on the page.
            }
        } finally {
            page.offDialog(handler);
        }
    }

    static String onlineCounts(String text) {
        List<String> counts = new ArrayList<>();
        for (String mark : List.of("출석", "지각", "결석")) {
            Matcher match = Pattern.compile(mark + "\\s*\\(\\s*(\\d+)\\s*\\)").matcher(text);
            if (match.find()) counts.add(mark + " " + match.group(1));
        }
        return String.join(" · ", counts);
    }

    static BigDecimal points(String plan) {
        Matcher match = POINTS.matcher(plan);
        return match.find() ? new BigDecimal(match.group(1)) : null;
    }

    static BigDecimal perPeriodDeduction(String plan, Mark mark) {
        Matcher match = Pattern.compile(mark.label + "\\s*(?:1\\s*)?교시\\s*(?:당|마다)\\s*[:：]?\\s*"
                + "(\\d+(?:\\.\\d+)?)\\s*점\\s*감점").matcher(plan);
        if (!match.find()) return null;
        BigDecimal amount = new BigDecimal(match.group(1));
        while (match.find()) if (amount.compareTo(new BigDecimal(match.group(1))) != 0) return null;
        return amount;
    }

    static Integer percent(String value) {
        Matcher match = PROGRESS.matcher(value);
        if (!match.find()) return null;
        int number = Integer.parseInt(match.group(1));
        return number <= 100 ? number : null;
    }

    static String courseReference(String url, String course) {
        return url.contains("KJKEY=") ? url : url + (url.contains("?") ? "&" : "?") + "KJKEY=" + course;
    }

    /** 같은 과목과 게시물 키에 항상 같은 ID를 만들어 새로고침에서 기존 DB 행을 갱신한다. */
    static String schoolItemId(String course, Kind kind, String key) {
        return "eclass-" + UUID.nameUUIDFromBytes((course + ":" + kind.name() + ":" + key).getBytes(StandardCharsets.UTF_8));
    }

    private SchoolSync() {}
}
