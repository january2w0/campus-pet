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
import com.microsoft.playwright.options.WaitForSelectorState;
import com.microsoft.playwright.options.WaitUntilState;

import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static campuspet.AcademicData.*;
import static campuspet.school.SchoolBrowser.*;

final class SchoolSync {
    record Download(List<Course> courses, List<Item> items, List<OnlineAttendance> onlineAttendance,
                    List<String> warnings, Map<String, AttendanceTotals> electronicAttendance,
                    Map<String, List<ElectronicAttendance.Lesson>> weeklyAttendance, Set<String> replacedVideoIds,
                    boolean checkedNoticeExams) {
        Download(List<Course> courses, List<Item> items, List<OnlineAttendance> onlineAttendance,
                 List<String> warnings, Map<String, AttendanceTotals> electronicAttendance,
                 Map<String, List<ElectronicAttendance.Lesson>> weeklyAttendance, Set<String> replacedVideoIds) {
            this(courses, items, onlineAttendance, warnings, electronicAttendance, weeklyAttendance, replacedVideoIds, false);
        }
        Download(List<Course> courses, List<Item> items, List<OnlineAttendance> onlineAttendance,
                 List<String> warnings, Map<String, AttendanceTotals> electronicAttendance,
                 Map<String, List<ElectronicAttendance.Lesson>> weeklyAttendance) {
            this(courses, items, onlineAttendance, warnings, electronicAttendance, weeklyAttendance, Set.of());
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
    }

    private record CourseEntry(String id, String name) {}

    private record Plan(Course course, int weeks) {}

    private record ListEntry(String title, String deadline, String submission, String action, String posted) {}

    private record DetailText(String screen, String body, String description,
                              AssignmentStats statistics, PostBody formattedBody, String posted, String title) {}

    private static final String COURSE_SELECTOR = "em.sub_open[onclick^='eclassRoom(']";
    private static final Pattern COURSE_KEY = Pattern.compile("eclassRoom\\('([A-Z0-9]+)'\\)");
    private static final Pattern DETAIL_LINK = Pattern.compile(
            "pageMove\\(\\s*(['\"])(/ilos/st/course/(report|notice)_view_form\\.acl\\?[^'\"\\r\\n]+)\\1\\s*\\)");
    private static final Pattern EXAM_LINK = Pattern.compile(
            "\\blocation\\.href\\s*=\\s*(['\"])(/ilos/st/course/test_view_form\\.acl\\?exam_setup_seq=[0-9]+(?:&[^'\"\\r\\n]*)?)\\1");
    private static final Pattern DATE = Pattern.compile("(20\\d{2})[.\\-/](\\d{1,2})[.\\-/](\\d{1,2})\\s*(?:(오전|오후|AM|PM)\\s*)?(\\d{1,2}):(\\d{2})", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHORT_POSTED_DATE = Pattern.compile("^\\d{1,2}[.\\-/]\\d{1,2}\\s");
    private static final Pattern SECONDS = Pattern.compile(":\\d{2}:(\\d{2})$");
    private static final Pattern POINTS = Pattern.compile("출석\\s*\\(\\s*(\\d+(?:\\.\\d+)?)\\s*%\\s*\\)");
    private static final Pattern SUBMITTED_DATE = Pattern.compile("제출\\s*(?:일시|일자|시간)\\s*[:：]?\\s*(20\\d{2}[^\\r\\n]{0,32})");
    private static final Pattern VIDEO_ID = Pattern.compile(
            "viewGo\\(\\s*'([0-9]+)',\\s*'([0-9]+)',\\s*'([0-9]{12})'(?:\\s*,\\s*'[^']*'\\s*,\\s*'([^']*)')?");
    private static final String VIDEO_LINKS = "#contents span[onclick^='viewGo(']:visible";
    private static final Pattern PROGRESS = Pattern.compile("(?<!\\d)([0-9]{1,3})\\s*%");
    private static final Pattern TOTAL = Pattern.compile("총\\s*수업\\s*(?:교시|시수)\\s*[:：]?\\s*(\\d{1,3})");
    private static final Pattern WEEK = Pattern.compile("^(?:제\\s*)?(\\d{1,2})(?:\\s*주(?:차)?)?$");
    private static final Pattern WEEK_FIELD = Pattern.compile("(?:주요학습내용|학습목표|수업운영방법|학습준비사항|교재\\s*,\\s*참고도서)\\s*[:：]");
    private static final DateTimeFormatter VIDEO_DATE = DateTimeFormatter.ofPattern("uuuuMMddHHmm").withResolverStyle(ResolverStyle.STRICT);

    static Download read(SchoolBrowser browser, Request request, Consumer<String> progress,
                         BiConsumer<String, Long> timing) {
        try {
            if (request.scope() == Scope.ATTENDANCE) {
                return readAttendance(browser, new CourseEntry(request.courseId(), request.courseName()), progress, timing);
            }
            long homeStart = System.nanoTime();
            browser.openClassHome();
            browser.page.locator(COURSE_SELECTOR + "[onclick^=\"eclassRoom('A\"]:visible").first()
                    .waitFor(new Locator.WaitForOptions().setTimeout(12_000));
            List<CourseEntry> entries = courseEntries(browser.page);
            timing.accept("e-Class 로그인·과목 목록", System.nanoTime() - homeStart);
            return readPage(browser, request.scope(), entries, progress, timing);
        } catch (PlaywrightException failure) {
            throw new IllegalStateException("학교 화면을 불러오지 못했습니다. 잠시 뒤 다시 시도해 주세요.");
        }
    }

    private static Download readPage(SchoolBrowser browser, Scope scope, List<CourseEntry> entries,
                                     Consumer<String> progress, BiConsumer<String, Long> timing) {
        List<Course> courses = new ArrayList<>();
        List<Item> activities = new ArrayList<>();
        Set<String> replacedVideoIds = new HashSet<>();
        List<String> warnings = new ArrayList<>();
        CoursePage firstPage = switch (scope) {
            case CALENDAR -> CoursePage.ASSIGNMENTS;
            case VIDEOS -> CoursePage.VIDEOS;
            case NOTICES -> CoursePage.NOTICES;
            case ATTENDANCE -> throw new IllegalArgumentException("출결은 과목을 선택해 조회해야 합니다.");
        };
        for (int index = 0; index < entries.size(); index++) {
            CourseEntry course = entries.get(index);
            progress.accept(scope.label + " 가져오는 중 · " + (index + 1) + "/" + entries.size() + " 과목");
            Page page = browser.page;
            long courseStart = System.nanoTime();
            boolean available;
            try {
                available = openCourseMenu(page, course.id(), firstPage);
            } catch (PlaywrightException | IllegalArgumentException failure) {
                warnings.add(course.name() + " 강의실");
                continue;
            } finally {
                timing.accept("e-Class 강의실 열기", System.nanoTime() - courseStart);
            }
            courses.add(emptyCourse(course));
            switch (scope) {
                case CALENDAR -> {
                    if (available) readSection(warnings, course, "과제", timing,
                            () -> readList(page, course, Kind.ASSIGNMENT, activities, warnings, timing, false));
                    readSection(warnings, course, "시험", timing,
                            () -> readList(page, course, Kind.EXAM, activities, warnings, timing, false));
                    readSection(warnings, course, "시험 공지", timing,
                            () -> readList(page, course, Kind.NOTICE, activities, warnings, timing, true));
                }
                case VIDEOS -> {
                    if (available) readSection(warnings, course, "온라인 강의", timing,
                            () -> readVideos(page, course, activities, replacedVideoIds));
                }
                case NOTICES -> {
                    if (available) readSection(warnings, course, "공지", timing,
                            () -> readList(page, course, Kind.NOTICE, activities, warnings, timing, false));
                }
                case ATTENDANCE -> throw new IllegalArgumentException("출결은 과목을 선택해 조회해야 합니다.");
            }
        }
        if (courses.isEmpty()) throw new IllegalStateException("학생 강의실을 읽지 못했습니다. e-Class 상태를 확인해 주세요.");
        return new Download(courses, activities, List.of(), warnings, Map.of(), Map.of(), Set.copyOf(replacedVideoIds), scope == Scope.CALENDAR);
    }

    private static Download readAttendance(SchoolBrowser browser, CourseEntry entry, Consumer<String> progress,
                                           BiConsumer<String, Long> timing) {
        progress.accept(entry.name() + " 출결 가져오는 중…");
        Page page = browser.page;
        List<String> warnings = new ArrayList<>();
        Plan plan = readPlan(page, entry, warnings, timing);
        List<OnlineAttendance> online = new ArrayList<>();
        readSection(warnings, entry, "출석", timing, () -> {
            var attendance = CoursePage.ONLINE_ATTENDANCE;
            if (plan.course().syllabusUrl().isEmpty()) {
                // A pending redirect on the failed plan page can interrupt the next navigation.
                try (Page fresh = page.context().newPage()) {
                    if (openCourseMenu(fresh, entry.id(), attendance)) addOnlineAttendance(fresh, entry, online);
                }
            } else if (menu(page, attendance.menu, attendance.path)) {
                addOnlineAttendance(page, entry, online);
            }
        });

        long attendanceStart = System.nanoTime();
        progress.accept(entry.name() + " 전자출결 가져오는 중…");
        ElectronicAttendance.CourseRow row = ElectronicAttendance.read(page, entry.id());
        timing.accept("전자출결", System.nanoTime() - attendanceStart);
        if (row == null) {
            warnings.add(entry.name() + " 전자출결");
            return new Download(List.of(plan.course()), List.of(), online, warnings, Map.of(), Map.of());
        }
        Course course = plan.course();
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

    private static void addOnlineAttendance(Page page, CourseEntry course, List<OnlineAttendance> online) {
        String overview = onlineCounts(page.locator("#contents").innerText());
        if (!overview.isBlank()) online.add(new OnlineAttendance(course.id(), overview, reference(page.url(), course.id())));
    }

    private static Plan readPlan(Page page, CourseEntry entry, List<String> warnings, BiConsumer<String, Long> timing) {
        long start = System.nanoTime();
        try {
            if (openCourseMenu(page, entry.id(), CoursePage.PLAN)) {
                String text = page.locator("#contents").innerText();
                Matcher hours = TOTAL.matcher(text);
                Integer total = hours.find() ? Integer.valueOf(hours.group(1)) : null;
                Course course = new Course(entry.id(), entry.name(), total, points(text),
                        perPeriodDeduction(text, Mark.ABSENT), perPeriodDeduction(text, Mark.LATE),
                        perPeriodDeduction(text, Mark.EARLY), reference(page.url(), entry.id()));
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
    private static List<CourseEntry> courseEntries(Page page) {
        var rows = (List<List<String>>) page.locator(COURSE_SELECTOR + ":visible").evaluateAll(
                "links => links.map(link => [link.getAttribute('onclick'), link.innerText])");
        var entries = new java.util.LinkedHashMap<String, CourseEntry>();
        for (var row : rows) {
            Matcher key = COURSE_KEY.matcher(row.get(0));
            if (!key.find() || !key.group(1).startsWith("A")) continue;
            String id = key.group(1);
            entries.putIfAbsent(id, new CourseEntry(id, row.get(1).strip()));
        }
        return List.copyOf(entries.values());
    }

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
        if (!menu(page, target.menu, target.path)) return false;
        if (target == CoursePage.VIDEOS && !videoCourseMatches(page, courseId)) {
            throw new IllegalArgumentException("학교 강의 목록에서 선택한 과목을 확인하지 못했습니다.");
        }
        return true;
    }

    private static boolean videoCourseMatches(Page page, String courseId) {
        return courseId.equals(page.locator("input[name=KJ_KEY], input[name=_KJKEY]")
                .evaluateAll("fields => fields.find(field => field.value)?.value || ''"));
    }

    private static void selectCourseFromHome(Page page, String courseId) {
        if (!page.url().equals(COURSE_HOME)) openClassHome(page);
        page.locator(COURSE_SELECTOR + "[onclick*='" + courseId + "']:visible").first()
                .click(new Locator.ClickOptions().setNoWaitAfter(true));
        waitPath(page, "submain_form.acl");
        page.locator("#menu_plan").waitFor();
    }

    // The e-Class selector changes the active course in the server session before opening its menu.
    private static boolean selectClassroom(Page page, String courseId) {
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

    private static boolean menu(Page page, String menu, String path) {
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
        waitPath(page, path);
        page.locator("#contents").waitFor();
        return true;
    }

    private static void waitPath(Page page, String path) {
        Pattern url = Pattern.compile("^https://eclass\\.tukorea\\.ac\\.kr/ilos/st/course/" + Pattern.quote(path) + "(?:\\?.*)?$");
        page.waitForURL(url, new Page.WaitForURLOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
    }

    private static void readSection(List<String> warnings, CourseEntry course, String section,
                                    BiConsumer<String, Long> timing, Runnable read) {
        long start = System.nanoTime();
        try { read.run(); }
        catch (PlaywrightException | IllegalArgumentException failure) { warnings.add(course.name() + " " + section); }
        finally { timing.accept("e-Class " + section, System.nanoTime() - start); }
    }

    @SuppressWarnings("unchecked")
    private static void readVideos(Page page, CourseEntry course, List<Item> activities, Set<String> replacedVideoIds) {
        var lessons = (List<List<String>>) videoLessons(page).evaluateAll("""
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
        for (var lesson : lessons) {
            Matcher match = VIDEO_ID.matcher(lesson.get(0));
            if (!match.find()) continue;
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
                    due, state, null, percent, "", reference(page.url(), course.id()), now()));
        }
    }

    static void openVideo(Page page, Item video, Predicate<String> confirm) {
        if (!openCourseMenu(page, video.courseId(), CoursePage.VIDEOS)) {
            throw new IllegalStateException("학교 온라인 강의 목록을 열 수 없습니다.");
        }
        Locator lessons = videoLessons(page);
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

    private static Locator videoLessons(Page page) {
        // e-Class fills #lecture_form after the initial document has loaded.
        Locator links = page.locator(VIDEO_LINKS);
        Locator empty = page.locator("#contents").getByText(Pattern.compile("^조회할 자료가 없습니다[.]?$"));
        links.or(empty).first().waitFor();
        return links;
    }

    static void openCoursePage(Page page, String course, CoursePage target) {
        if (target == CoursePage.ELECTRONIC_ATTENDANCE) {
            ElectronicAttendance.openCourse(page, course);
            return;
        }
        if (!openCourseMenu(page, course, target)) throw new IllegalStateException("학교에서 이 과목의 페이지를 열 수 없습니다.");
    }

    private static String board(Kind kind) {
        return switch (kind) {
            case ASSIGNMENT -> "report";
            case EXAM -> "test";
            case NOTICE -> "notice";
            case VIDEO -> throw new IllegalArgumentException("온라인 강의는 영상 플레이어에서 엽니다.");
        };
    }

    static void openOriginal(Page page, Item item) {
        String section = board(item.kind());
        String detailPath = section + "_view_form.acl";
        String listPath = section + "_list_form.acl";
        String listUrl = ECLASS + "/ilos/st/course/" + listPath;
        Locator contents = page.locator("#contents :is(th, td.textviewer, .bbs_content, .view_content, .bbsContent, .view_con, .board-view-content)").first();
        String destination = item.url();
        boolean direct = destination.startsWith(ECLASS + "/ilos/st/course/" + detailPath + "?");
        if (direct && selectClassroom(page, item.courseId())) {
            try {
                if (item.kind() == Kind.EXAM) navigate(page, listUrl);
                navigate(page, destination, listUrl);
                if (page.url().equals(destination) && contents.count() > 0) return;
            } catch (PlaywrightException unavailable) {
                // A saved detail link can stop working while the official list still links to the post.
            }
        }
        selectCourseFromHome(page, item.courseId());
        if (!menu(page, section, listPath)) {
            throw new IllegalStateException("학교에서 이 과목의 게시물 목록을 열 수 없습니다.");
        }
        var entries = listEntries(page, null);
        if (entries == null) throw new IllegalStateException("학교 게시물 목록을 읽을 수 없습니다.");
        if (item.kind() == Kind.NOTICE) entries = noticePages(page, entries, null);
        var matches = entries.stream().filter(entry -> entry.title().strip().equals(item.title())).distinct().toList();
        if (matches.isEmpty()) throw new IllegalStateException("학교 목록에서 이 게시물을 찾을 수 없습니다.");
        if (matches.size() > 1) throw new IllegalStateException("같은 제목의 게시물이 여러 개 있어 원본을 열 수 없습니다.");
        String fresh = detailUrl(matches.get(0).action(), item.kind());
        if (fresh != null) {
            navigate(page, fresh, listUrl);
        } else {
            var title = workRows(page).getByText(item.title(), new Locator.GetByTextOptions().setExact(true));
            if (item.kind() == Kind.NOTICE && title.count() == 0) {
                navigate(page, listUrl);
                noticePages(page, listEntries(page, null), item.title());
            }
            title.click();
        }
        waitPath(page, detailPath);
        contents.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.ATTACHED));
    }

    private static String videoId(String courseId, Matcher match) {
        String itemId = match.group(4);
        if (itemId == null || itemId.isBlank()) return legacyVideoId(courseId, match);
        return id(courseId, Kind.VIDEO, match.group(1) + ":" + match.group(2) + ":" + itemId);
    }

    private static String legacyVideoId(String courseId, Matcher match) {
        return id(courseId, Kind.VIDEO, match.group(1) + ":" + match.group(2));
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

    private static void readList(Page page, CourseEntry course, Kind kind, List<Item> activities,
                                 List<String> warnings, BiConsumer<String, Long> timing, boolean checkNoticeExams) {
        long start = System.nanoTime();
        String listUrl = page.url();
        List<ListEntry> entries = null;
        if (checkNoticeExams) {
            if (!menu(page, CoursePage.NOTICES.menu, CoursePage.NOTICES.path)) return;
            listUrl = page.url();
        } else if (kind == Kind.EXAM) {
            String section = board(kind);
            String path = section + "_list_form.acl";
            String href = "/ilos/st/course/" + path;
            Locator link = page.locator("#menu_" + section);
            if (link.count() == 0) return;
            listUrl = ECLASS + href;
            if (href.equals(link.getAttribute("href")) && link.isVisible()) entries = listEntries(page, listUrl);
            if (entries == null) {
                if (!menu(page, section, path)) return;
                listUrl = page.url();
            }
        }
        if (entries == null) entries = listEntries(page, null);
        if (entries == null) throw new IllegalArgumentException("학교 게시물 목록을 읽을 수 없습니다.");
        if (kind == Kind.NOTICE) entries = noticePages(page, entries, null);
        int year = today().getYear();
        timing.accept("  " + kind.label + " 목록 읽기", System.nanoTime() - start);
        Set<String> noticeKeys = new HashSet<>();
        for (ListEntry entry : entries) {
            String title = entry.title().strip();
            if (title.isEmpty()) continue;
            String link = detailUrl(entry.action(), kind);
            String key = link == null || kind == Kind.EXAM ? title : URI.create(link).getQuery();
            if (kind == Kind.NOTICE) {
                // Keep IDs compatible with existing first-page records when an article moves to another page.
                if (link != null) key = key.replaceAll("(^|&)start=\\d+(?=&|$)", "$1start=1");
                if (!noticeKeys.add(key)) continue;
            }
            String url = reference(link == null ? listUrl : link, course.id());
            LocalDateTime due = kind == Kind.NOTICE ? null : lastDate(entry.deadline());
            LocalDateTime posted = postedTime(entry.posted(), year);
            State state = kind == Kind.ASSIGNMENT ? submission(entry.submission()) : State.UNKNOWN;
            LocalDateTime submitted = null;
            ExamInfo exam = null;
            ExamNotice noticeExam = null;
            if (checkNoticeExams && ExamNotice.candidate(title)) {
                String body = link == null ? null : (String) readBoardHtml(page, link, NOTICE_TEXT);
                if (body == null) {
                    // A legacy list may only expose its link after the school runs the page scripts.
                    Item summary = new Item(id(course.id(), kind, key), course.id(), kind, title, null, state,
                            null, null, "", url, now());
                    try {
                        openOriginal(page, summary);
                        body = (String) readBoardHtml(page, null, NOTICE_TEXT);
                    } catch (SchoolBrowser.RequestLimited | SchoolBrowser.SessionExpired stop) {
                        throw stop;
                    } catch (PlaywrightException | IllegalStateException unavailable) { body = null; }
                }
                var referenceDate = posted == null ? today() : posted.toLocalDate();
                if (body == null) {
                    warnings.add(course.name() + " 시험 공지 일정");
                    noticeExam = ExamNotice.find(title, "", referenceDate);
                    if (noticeExam == null) continue;
                } else {
                    noticeExam = ExamNotice.find(title, body, referenceDate);
                }
            }
            if (kind == Kind.EXAM) {
                var times = dates(entry.deadline());
                if (times.size() >= 2) exam = new ExamInfo(times.get(0), null);
            } else if (kind == Kind.ASSIGNMENT) {
                long detailStart = System.nanoTime();
                try {
                    List<String> fields = link == null ? List.of() : assignmentDates(page, link);
                    if (!fields.isEmpty()) {
                        if (posted == null) posted = postedTime(fields.get(0), year);
                        submitted = lastDate(fields.get(1));
                    }
                    if (fields.isEmpty() || state == State.SUBMITTED && submitted == null) {
                        Item summary = new Item(id(course.id(), kind, key), course.id(), kind, title, due, state,
                                null, null, "", url, now());
                        openOriginal(page, summary);
                        url = reference(page.url(), course.id());
                        String query = URI.create(page.url()).getQuery();
                        if (link == null && query != null && !query.isBlank()) key = query;
                        var content = detailText(page);
                        if (posted == null) posted = postedTime(content.posted(), year);
                        var stamp = SUBMITTED_DATE.matcher(content.screen());
                        if (stamp.find()) submitted = lastDate(stamp.group(1));
                    }
                    if (submitted != null) state = State.SUBMITTED;
                } catch (SchoolBrowser.RequestLimited | SchoolBrowser.SessionExpired stop) {
                    throw stop;
                } catch (PlaywrightException | IllegalStateException failure) {
                    warnings.add(course.name() + " 과제 제출·게시 시각");
                } finally {
                    timing.accept("  과제 제출·게시 시각", System.nanoTime() - detailStart);
                }
            }
            activities.add(new Item(id(course.id(), kind, key), course.id(), kind, title, due, state,
                    submitted, null, "", url, now(), null, null, posted, exam, noticeExam));
        }
    }

    private static final String NOTICE_TEXT = """
            doc => {
              const body = doc.querySelector('#contents td.textviewer, #contents .bbs_content, #contents .view_content, #contents .bbsContent, #contents .view_con, #contents .board-view-content');
              if (!body) return null;
              const copy = body.cloneNode(true);
              copy.querySelectorAll('br').forEach(br => br.replaceWith('\\n'));
              copy.querySelectorAll('p,div,tr,li').forEach(block => block.append('\\n'));
              return copy.textContent;
            }
            """;

    @SuppressWarnings("unchecked")
    private static List<String> assignmentDates(Page page, String url) {
        // The school sends these two fields before any chart or attachment scripts run.
        List<String> fields = (List<String>) readBoardHtml(page, url, """
                doc => {
                  const field = (cells, label) => [...cells].find(cell => label.test(cell.textContent.replace(/\\s/g, '')))
                    ?.nextElementSibling?.textContent.trim();
                  const posted = field(doc.querySelectorAll('#contents th'), /^(게시|등록|공개|작성)(일|일시|일자|시간)$/);
                  const report = doc.querySelector('#contents #submit_div');
                  if (posted == null || !report) return null;
                  return [posted, field(report.querySelectorAll('th'), /^제출(일시|일자|시간)$/) || ''];
                }
                """);
        return fields == null ? List.of() : fields;
    }

    private static Object readBoardHtml(Page page, String url, String extract) {
        if (url == null) return page.evaluate("() => (" + extract + ")(document)");
        Object result = page.evaluate("""
                async url => {
                  try {
                    const res = await fetch(url, {signal: AbortSignal.timeout(13000)});
                    if (res.status === 429 || (res.status === 503 && res.headers.has('Retry-After'))) return 'limited';
                    if (!res.ok || res.redirected) return null;
                    const doc = new DOMParser().parseFromString(await res.text(), 'text/html');
                    return (%s)(doc);
                  } catch { return null; }
                }
                """.formatted(extract), url);
        if ("limited".equals(result)) throw new SchoolBrowser.RequestLimited();
        return result;
    }

    static Item readAssignment(SchoolBrowser browser, Item item) {
        openOriginal(browser.page, item);
        return assignmentDetail(browser.page, item);
    }

    static Item assignmentDetail(Page page, Item item) {
        Locator chart = page.locator("#contents #chart1-div");
        if (chart.count() > 0) {
            try {
                chart.locator(".c3-chart-text .c3-texts-data1 > text").first().waitFor(
                        new Locator.WaitForOptions().setState(WaitForSelectorState.ATTACHED).setTimeout(1_200));
            } catch (TimeoutError unavailable) {
                // The school can publish summary scores without a rendered distribution.
            }
        }
        var content = detailText(page);
        var submittedDate = SUBMITTED_DATE.matcher(content.screen());
        var submitted = submittedDate.find() ? lastDate(submittedDate.group(1)) : null;
        var posted = item.postedAt() != null ? item.postedAt() : postedTime(content.posted(), today().getYear());
        return new Item(item.id(), item.courseId(), Kind.ASSIGNMENT, item.title(), item.due(),
                submitted != null ? State.SUBMITTED : item.state(), submitted, null, content.description(),
                reference(page.url(), item.courseId()), now(), content.statistics(), content.formattedBody(), posted);
    }

    static Item readNotice(SchoolBrowser browser, Item notice) {
        Page page = browser.page;
        openOriginal(page, notice);
        return openedNotice(notice, reference(page.url(), notice.courseId()), detailText(page));
    }

    static Item readExam(SchoolBrowser browser, Item exam) {
        Page page = browser.page;
        openOriginal(page, exam);
        String url = reference(page.url(), exam.courseId());
        @SuppressWarnings("unchecked")
        var fields = (Map<String, String>) page.locator("#contents th").evaluateAll("""
                cells => Object.fromEntries(cells.filter(cell => cell.getClientRects().length &&
                  ['시작시간', '종료시간', '점수공개'].includes(cell.innerText.replace(/\\s/g, '')))
                  .map(cell => [cell.innerText.replace(/\\s/g, ''), cell.nextElementSibling?.innerText.trim() || '']))
                """);
        LocalDateTime startsAt = lastDate(fields.getOrDefault("시작시간", ""));
        if (startsAt == null && exam.exam() != null) startsAt = exam.exam().startsAt();
        LocalDateTime endsAt = lastDate(fields.getOrDefault("종료시간", ""));
        DetailText content = detailText(page);
        return new Item(exam.id(), exam.courseId(), Kind.EXAM, exam.title(), endsAt == null ? exam.due() : endsAt,
                exam.state(), null, null, content.body(), url, now(), null, content.formattedBody(), exam.postedAt(),
                new ExamInfo(startsAt, fields.getOrDefault("점수공개", "")));
    }

    private static Item openedNotice(Item notice, String url, DetailText content) {
        String title = content.title().isBlank() ? notice.title() : content.title();
        LocalDateTime posted = notice.postedAt() != null ? notice.postedAt() : postedTime(content.posted(), today().getYear());
        ExamNotice schedule = ExamNotice.find(title, content.body(), posted == null ? today() : posted.toLocalDate());
        return new Item(notice.id(), notice.courseId(), Kind.NOTICE, title, notice.due(), notice.state(),
                null, null, content.description(), url, now(), null, content.formattedBody(), posted, null, schedule);
    }

    private static Locator workRows(Page page) {
        return page.locator("#contents table.bbslist tbody tr").filter(new Locator.FilterOptions()
                .setHas(page.locator(".subjt_top")));
    }

    private static List<ListEntry> noticePages(Page page, List<ListEntry> first, String stopAtTitle) {
        Locator controls = page.locator("#contents [onclick*='listPage(']:visible, #contents a[href*='listPage(']:visible");
        if (controls.count() == 0) return first;
        var result = new ArrayList<>(first);
        int current = 1;
        while (true) {
            if (stopAtTitle != null && result.stream().anyMatch(entry -> entry.title().strip().equals(stopAtTitle))) return result;
            @SuppressWarnings("unchecked")
            var pages = (List<Number>) controls.evaluateAll("""
                    links => links.map(a => {
                      const action = a.getAttribute('onclick') || a.getAttribute('href') || '';
                      return Number(action.match(/\\blistPage\\(\\s*['"]?(\\d+)/)?.[1] || 0);
                    })
                    """);
            int next = Integer.MAX_VALUE;
            int index = -1;
            for (int i = 0; i < pages.size(); i++) {
                int number = pages.get(i).intValue();
                if (number > current && number < next) { next = number; index = i; }
            }
            if (index < 0) return result;
            Locator table = page.locator("#contents table.bbslist").first();
            String previous = table.innerText();
            controls.nth(index).click();
            page.waitForCondition(() -> table.count() > 0 && !table.innerText().equals(previous) && workRows(page).count() > 0);
            List<ListEntry> rows = listEntries(page, null);
            if (rows == null) throw new IllegalArgumentException("다음 공지 페이지를 읽을 수 없습니다.");
            result.addAll(rows);
            current = next;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<ListEntry> listEntries(Page page, String url) {
        if (url == null) page.locator("#contents table.bbslist").first().waitFor(
                new Locator.WaitForOptions().setState(WaitForSelectorState.ATTACHED));
        var entries = (List<List<String>>) readBoardHtml(page, url, """
                doc => {
                  const table = doc.querySelector('#contents table.bbslist');
                  if (!table) return null;
                  const headers = table.tHead?.rows[0]?.cells || table.rows[0]?.cells || [];
                  const postedColumn = [...headers].findIndex(cell =>
                    /^(공개|게시|등록|작성)(일|일시|일자|시간)$/.test(cell.innerText.replace(/\\s/g, '')));
                  const rows = [...table.querySelectorAll('tbody tr')].filter(row => row.querySelector('.subjt_top'));
                  if (!rows.length && doc !== document && !table.textContent.includes('없')) return null;
                  return rows.map(row => {
                    const cells = row.querySelectorAll('td');
                    const link = row.querySelector('.site-link');
                    return [row.querySelector('.subjt_top').innerText, cells[cells.length - 1]?.innerText ?? '',
                      cells[4]?.querySelector('img[alt]')?.getAttribute('alt') ?? '',
                      link?.closest('[onclick]')?.getAttribute('onclick') ?? '', cells[postedColumn]?.innerText ?? ''];
                  });
                }
                """);
        if (entries == null) return null;
        return entries.stream().map(row -> new ListEntry(row.get(0), row.get(1), row.get(2), row.get(3), row.get(4))).toList();
    }


    static String detailUrl(String action, Kind kind) {
        if (kind == Kind.EXAM) {
            Matcher exam = EXAM_LINK.matcher(action);
            return exam.find() ? ECLASS + exam.group(2) : null;
        }
        Matcher detail = DETAIL_LINK.matcher(action);
        if (!detail.find()) return null;
        String expected = switch (kind) {
            case ASSIGNMENT -> "report";
            case NOTICE -> "notice";
            default -> "";
        };
        return expected.equals(detail.group(3)) ? ECLASS + detail.group(2) : null;
    }

    @SuppressWarnings("unchecked")
    private static DetailText detailText(Page page) {
        var content = (List<String>) page.locator("#contents").evaluate("""
                root => {
                  const visible = node => node && node.getClientRects().length && getComputedStyle(node).visibility === 'visible';
                  const editor = [...root.querySelectorAll('td.textviewer')].find(visible);
                  const area = [...root.querySelectorAll('.bbs_content, .view_content, .bbsContent, .view_con, .board-view-content')].find(visible)
                    || [...root.querySelectorAll('th')].find(e =>
                      ['내용', '시험안내', '시험설명'].includes(e.innerText.replace(/\\s/g, '')))?.nextElementSibling;

                  const report = root.querySelector('#submit_div');
                  const evaluation = report && [...report.querySelectorAll('h4')]
                    .find(e => visible(e) && e.innerText.trim() === '평가')?.nextElementSibling;
                  function evaluationValue(key) {
                    const row = evaluation?.rows && [...evaluation.rows].find(row => row.cells[0]?.innerText.trim() === key);
                    return row?.cells[1]?.innerText.trim() || '';
                  }
                  const score = evaluationValue('평가점수');
                  const feedback = evaluationValue('평가의견');
                  const chart = report?.querySelector('#chartWrap');
                  const info = visible(chart) ? chart.querySelector('.info-div') : null;
                  const participation = info?.querySelector(':scope > div')?.innerText.trim() || '';
                  const rows = info?.querySelector('table')?.rows;
                  const summary = rows?.length >= 2 ? [...rows[0].cells].flatMap((cell, index) => {
                    const value = rows[1].cells[index]?.innerText.trim();
                    return value ? [{label: cell.innerText.trim(), value}] : [];
                  }) : [];
                  const svg = visible(chart) ? chart.querySelector('#chart1-div svg') : null;
                  const values = selector => svg ? [...svg.querySelectorAll(selector)].map(node => node.textContent.trim()) : [];
                  const points = values('.c3-axis.c3-axis-x .tick > text');
                  const students = values('.c3-chart-text .c3-texts-data1 > text');
                  const rates = values('.c3-chart-text .c3-texts-data2 > text');
                  const distribution = points.length === students.length && points.length === rates.length
                    ? points.flatMap((point, index) => point && students[index] && rates[index]
                      ? [{score: point, students: students[index], rate: rates[index]}] : []) : [];
                  const statistics = score || feedback || participation || summary.length || distribution.length
                    ? JSON.stringify({score, feedback, participation, summary, distribution}) : '';

                  const article = editor || area;
                  const original = article?.innerText || '';
                  let body = original;
                  let formattedBody = '';
                  if (article?.querySelector('p,table')) {
                    // innerText adds a blank line for P even when the editor sets both margins to zero.
                    const copy = document.createElement('div');
                    copy.style.cssText = 'position:fixed;left:-100000px;top:0;pointer-events:none';
                    copy.style.whiteSpace = getComputedStyle(article).whiteSpace;
                    function append(parent, node) {
                      if (node.nodeType === Node.TEXT_NODE) { parent.append(node.data); return; }
                      if (node.nodeType !== Node.ELEMENT_NODE) return;
                      const css = getComputedStyle(node);
                      if (css.display === 'none' || css.visibility === 'hidden' || /^(SCRIPT|STYLE|IFRAME|OBJECT)$/.test(node.tagName)) return;
                      const tag = node.tagName === 'HR' ? 'br' : /^(BR|TABLE|THEAD|TBODY|TFOOT|TR|TH|TD|CAPTION)$/.test(node.tagName) ? node.tagName
                        : node.tagName === 'P' && (parseFloat(css.marginTop) || parseFloat(css.marginBottom)) ? 'p'
                        : /^(block|list-item|flex|grid|flow-root)$/.test(css.display) ? 'div' : 'span';
                      const child = document.createElement(tag);
                      child.style.whiteSpace = css.whiteSpace;
                      if (node.tagName === 'TD' || node.tagName === 'TH') { child.colSpan = node.colSpan; child.rowSpan = node.rowSpan; }
                      parent.append(child);
                      for (const next of node.childNodes) append(child, next);
                    }
                    for (const node of article.childNodes) append(copy, node);
                    // A lone BR fills one editor line. innerText counts it twice inside a block.
                    for (const br of copy.querySelectorAll('div > br:only-child, p > br:only-child')) {
                      if (!br.parentElement.textContent.trim()) br.replaceWith('\\u00a0');
                    }
                    const lines = node => node.innerText.replace(/^[\\t \\u00a0]+$/gm, '');
                    document.body.append(copy);
                    try {
                      body = lines(copy);
                      const tables = [...copy.querySelectorAll('table')].filter(t => !t.parentElement.closest('table'));
                      if (tables.length) {
                        const marker = crypto.randomUUID();
                        const values = tables.map(table => {
                          const rows = [...table.rows].map((row, i) => [...row.cells].map(cell => ({
                            text: lines(cell), columns: cell.colSpan, header: cell.tagName === 'TH' || i === 0,
                            rows: Math.min(cell.rowSpan || row.parentElement.rows.length - row.sectionRowIndex, table.rows.length - i)
                          })));
                          const caption = table.caption?.innerText || '';
                          const slot = document.createElement('div');
                          slot.textContent = marker;
                          table.replaceWith(slot);
                          return {table: {caption, rows}};
                        });
                        const blocks = [];
                        lines(copy).split(marker).forEach((part, i) => {
                          if (i > 0) part = part.replace(/^\\n/, '');
                          if (i < values.length) part = part.replace(/\\n$/, '');
                          if (part) blocks.push({text: part});
                          if (i < values.length) blocks.push(values[i]);
                        });
                        formattedBody = JSON.stringify({blocks});
                      }
                    } finally { copy.remove(); }
                  }
                  const posted = [...root.querySelectorAll('th')].find(cell =>
                    /^(공개|게시|등록|작성)(일|일시|일자|시간)$/.test(cell.innerText.trim()) && visible(cell))
                    ?.nextElementSibling?.innerText || '';
                  const title = root.querySelector('td.impt-wrap')?.innerText.trim() || '';
                  const screen = root.innerText;
                  const chrome = s => s.split(/\\n(?:과제제출|목록)\\s*\\n/, 1)[0]
                    .replace(/^.*(?:조회\\s*[:：]?\\s*\\d+|작성자|조회수|학습하기).*$/gm, '');
                  const start = !area && original ? screen.lastIndexOf(original) : -1;
                  const detail = start >= 0 ? chrome(screen.slice(0, start)) + body + chrome(screen.slice(start + original.length))
                    : article ? body : chrome(screen);
                  return [screen, body, detail.replace(/^\\n+|\\n+$/g, '').slice(0, 12000), statistics, formattedBody, posted, title];
                }
                """);
        return new DetailText(content.get(0), content.get(1), content.get(2),
                AssignmentStats.fromJson(content.get(3)), PostBody.fromJson(content.get(4)), content.get(5), content.get(6));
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

    static State submission(String value) {
        if (value == null) return State.UNKNOWN;
        return switch (value.strip()) {
            case "제출", "제출완료", "제출 완료", "지각제출", "지각 제출" -> State.SUBMITTED;
            case "미제출" -> State.NOT_SUBMITTED;
            default -> State.UNKNOWN;
        };
    }

    static Integer percent(String value) {
        Matcher match = PROGRESS.matcher(value);
        if (!match.find()) return null;
        int number = Integer.parseInt(match.group(1));
        return number <= 100 ? number : null;
    }

    static LocalDateTime lastDate(String value) {
        var dates = dates(value);
        return dates.isEmpty() ? null : dates.get(dates.size() - 1);
    }

    private static List<LocalDateTime> dates(String value) {
        Matcher match = DATE.matcher(value);
        List<LocalDateTime> dates = new ArrayList<>();
        while (match.find()) {
            int hours = Integer.parseInt(match.group(5));
            String suffix = match.group(4);
            if (suffix != null) {
                if (hours < 1 || hours > 12) continue;
                boolean afternoon = suffix.equals("오후") || suffix.toUpperCase(Locale.ROOT).equals("PM");
                hours = hours % 12 + (afternoon ? 12 : 0);
            }
            try {
                dates.add(LocalDateTime.of(Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)),
                        Integer.parseInt(match.group(3)), hours, Integer.parseInt(match.group(6))));
            } catch (java.time.DateTimeException invalid) {
                // Preserve the last usable value in a date range.
            }
        }
        return dates;
    }

    static LocalDateTime postedTime(String text, int currentYear) {
        String value = text.replace('\u00a0', ' ').strip();
        if (SHORT_POSTED_DATE.matcher(value).find()) value = currentYear + "." + value;
        Matcher time = DATE.matcher(value);
        if (!time.lookingAt()) return null;
        LocalDateTime posted = lastDate(time.group());
        if (posted == null || time.end() == value.length()) return posted;
        Matcher seconds = SECONDS.matcher(value);
        if (!seconds.find() || seconds.start() + 3 != time.end()) return null;
        int second = Integer.parseInt(seconds.group(1));
        return second < 60 ? posted.withSecond(second) : null;
    }

    private static String reference(String url, String course) {
        return url.contains("KJKEY=") ? url : url + (url.contains("?") ? "&" : "?") + "KJKEY=" + course;
    }

    private static String id(String course, Kind kind, String key) {
        return "eclass-" + UUID.nameUUIDFromBytes((course + ":" + kind.name() + ":" + key).getBytes(StandardCharsets.UTF_8));
    }

    private SchoolSync() {}
}
