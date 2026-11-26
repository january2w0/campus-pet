package campuspet;

import campuspet.school.SchoolBrowser;
import campuspet.school.ElectronicAttendance;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.WaitUntilState;

import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static campuspet.AcademicData.*;
import static campuspet.school.SchoolBrowser.*;

final class SchoolSync {
    record Download(List<Course> courses, List<Item> items, List<OnlineAttendance> onlineAttendance,
                    List<String> warnings, Map<String, AttendanceTotals> electronicAttendance, String session) {}

    record OnlineAttendance(String courseId, String counts, String source) {}

    private record CourseEntry(String id, String name) {}

    private static final String COURSE_SELECTOR = "em.sub_open[onclick^='eclassRoom(']";
    private static final Pattern COURSE_KEY = Pattern.compile("eclassRoom\\('([A-Z0-9]+)'\\)");
    private static final Pattern DATE = Pattern.compile("(20\\d{2})[.\\-/](\\d{1,2})[.\\-/](\\d{1,2})\\s*(?:(오전|오후|AM|PM)\\s*)?(\\d{1,2}):(\\d{2})", Pattern.CASE_INSENSITIVE);
    private static final Pattern POINTS = Pattern.compile("출석\\s*\\(\\s*(\\d+(?:\\.\\d+)?)\\s*%\\s*\\)");
    private static final Pattern SUBMITTED_DATE = Pattern.compile("제출\\s*(?:일시|일자|시간)\\s*[:：]?\\s*(20\\d{2}[^\\r\\n]{0,32})");
    private static final Pattern VIDEO_ID = Pattern.compile("viewGo\\('([0-9]+)',\\s*'([0-9]+)',\\s*'([0-9]{12})'");
    private static final Pattern PROGRESS = Pattern.compile("(?<!\\d)([0-9]{1,3})\\s*%");
    private static final Pattern TOTAL = Pattern.compile("총\\s*수업\\s*(?:교시|시수)\\s*[:：]?\\s*(\\d{1,3})");
    private static final Pattern WEEK = Pattern.compile("^(?:제\\s*)?(\\d{1,2})(?:\\s*주(?:차)?)?$");
    private static final Pattern WEEK_FIELD = Pattern.compile("(?:주요학습내용|학습목표|수업운영방법|학습준비사항|교재\\s*,\\s*참고도서)\\s*[:：]");
    private static final DateTimeFormatter VIDEO_DATE = DateTimeFormatter.ofPattern("uuuuMMddHHmm").withResolverStyle(ResolverStyle.STRICT);

    static Download read(String account, char[] password, String storedSession, Consumer<String> progress) {
        try (SchoolBrowser browser = new SchoolBrowser(storedSession)) {
            if (password != null) browser.signIn(account, password);
            browser.openClassHome();
            List<CourseEntry> entries = courseEntries(browser.page);
            List<Course> courses = new ArrayList<>();
            List<Item> activities = new ArrayList<>();
            List<OnlineAttendance> attendance = new ArrayList<>();
            List<String> warnings = new ArrayList<>();
            Map<String, Integer> weeks = new HashMap<>();
            for (int index = 0; index < entries.size(); index++) {
                CourseEntry course = entries.get(index);
                progress.accept("e-Class 가져오는 중 · " + (index + 1) + "/" + entries.size() + " 과목");
                Page page = browser.page;
                try {
                    openCourse(page, course);
                } catch (PlaywrightException failure) {
                    warnings.add(course.name() + " 강의실");
                    continue;
                }
                String syllabus = "";
                BigDecimal points = null;
                BigDecimal absenceDeduction = null;
                BigDecimal lateDeduction = null;
                BigDecimal earlyDeduction = null;
                Integer totalPeriods = null;
                try {
                    if (menu(page, "plan", "plan_form.acl")) {
                        syllabus = reference(page.url(), course.id());
                        String plan = page.locator("#contents").innerText();
                        points = points(plan);
                        absenceDeduction = perPeriodDeduction(plan, Mark.ABSENT);
                        lateDeduction = perPeriodDeduction(plan, Mark.LATE);
                        earlyDeduction = perPeriodDeduction(plan, Mark.EARLY);
                        Matcher hours = TOTAL.matcher(plan);
                        if (hours.find()) totalPeriods = Integer.valueOf(hours.group(1));
                        int count = plannedWeeks(page);
                        if (count > 0) weeks.put(course.id(), count);
                    }
                } catch (PlaywrightException failure) {
                    warnings.add(course.name() + " 강의계획서");
                }
                courses.add(new Course(course.id(), course.name(), totalPeriods, points,
                        absenceDeduction, lateDeduction, earlyDeduction, syllabus));
                readSection(warnings, course, "출석", () -> {
                    if (menu(page, "attend", "attendance_list_form.acl")) {
                        String overview = onlineCounts(page.locator("#contents").innerText());
                        if (!overview.isBlank()) attendance.add(new OnlineAttendance(course.id(), overview, reference(page.url(), course.id())));
                    }
                });
                readSection(warnings, course, "온라인 강의", () -> {
                    if (menu(page, "lecture_weeks", "online_list_form.acl")) readVideos(page, course, activities);
                });
                readSection(warnings, course, "과제", () -> {
                    if (menu(page, "report", "report_list_form.acl")) readList(page, course, Kind.ASSIGNMENT, activities, warnings);
                });
                readSection(warnings, course, "시험", () -> {
                    if (menu(page, "test", "test_list_form.acl")) readList(page, course, Kind.EXAM, activities, warnings);
                });
                readSection(warnings, course, "공지", () -> {
                    if (menu(page, "notice", "notice_list_form.acl")) readList(page, course, Kind.NOTICE, activities, warnings);
                });
            }
            if (courses.isEmpty()) throw new IllegalStateException("학생 강의실을 읽지 못했습니다. e-Class 상태를 확인해 주세요.");
            progress.accept("학교 전자출결을 가져오는 중…");
            List<ElectronicAttendance.CourseRow> electronic = ElectronicAttendance.read(browser.page);
            Map<String, AttendanceTotals> totals = new HashMap<>();
            List<Course> planned = courses.stream().map(course -> {
                ElectronicAttendance.CourseRow row = electronic.stream()
                        .filter(entry -> !entry.code().isBlank() && !entry.section().isBlank()
                                && course.id().endsWith(entry.code() + entry.section()))
                        .findFirst().orElse(null);
                if (row == null) return course;
                totals.put(course.id(), new AttendanceTotals(row.present(), row.late(), row.early(), row.absent()));
                Integer totalPeriods = course.totalPeriods();
                if (totalPeriods == null && weeks.containsKey(course.id()) && row.weeklyPeriods() > 0) {
                    totalPeriods = weeks.get(course.id()) * row.weeklyPeriods();
                }
                return new Course(course.id(), course.name(), totalPeriods, course.points(), course.absenceDeduction(),
                        course.lateDeduction(), course.earlyDeduction(), course.syllabusUrl());
            }).toList();
            return new Download(planned, activities, attendance, warnings, Map.copyOf(totals), browser.session());
        } catch (PlaywrightException failure) {
            throw new IllegalStateException("학교 화면을 불러오지 못했습니다. 잠시 뒤 다시 시도해 주세요.");
        } finally {
            if (password != null) Arrays.fill(password, '\0');
        }
    }

    private static int plannedWeeks(Page page) {
        for (Locator table : page.locator("#contents table").all()) {
            List<List<String>> rows = table.locator("tr").all().stream()
                    .map(row -> row.locator(":scope > td, :scope > th").allInnerTexts()).toList();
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

    private static List<CourseEntry> courseEntries(Page page) {
        List<CourseEntry> entries = new ArrayList<>();
        for (Locator item : page.locator(COURSE_SELECTOR + ":visible").all()) {
            String action = item.getAttribute("onclick");
            if (action == null) continue;
            Matcher key = COURSE_KEY.matcher(action);
            if (!key.find() || !key.group(1).startsWith("A")) continue;
            String id = key.group(1);
            if (entries.stream().noneMatch(entry -> entry.id().equals(id))) {
                entries.add(new CourseEntry(id, item.innerText().strip()));
            }
        }
        return entries;
    }

    private static void openCourse(Page page, CourseEntry course) {
        if (!page.url().startsWith(COURSE_HOME)) navigate(page, COURSE_HOME);
        page.locator(COURSE_SELECTOR + "[onclick*='" + course.id() + "']:visible").first().click();
        page.locator("#menu_plan").waitFor();
    }

    private static boolean menu(Page page, String menu, String path) {
        Locator link = page.locator("#menu_" + menu);
        if (link.count() == 0) return false;
        link.click();
        waitPath(page, path);
        page.locator("#contents").waitFor();
        return true;
    }

    private static void waitPath(Page page, String path) {
        Pattern url = Pattern.compile("^https://eclass\\.tukorea\\.ac\\.kr/ilos/st/course/" + Pattern.quote(path) + "(?:\\?.*)?$");
        page.waitForURL(url, new Page.WaitForURLOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
    }

    private static void readSection(List<String> warnings, CourseEntry course, String section, Runnable read) {
        try { read.run(); }
        catch (PlaywrightException | IllegalArgumentException failure) { warnings.add(course.name() + " " + section); }
    }

    private static void readVideos(Page page, CourseEntry course, List<Item> activities) {
        Locator lessons = page.locator("#contents span[onclick^='viewGo(']:visible");
        for (Locator lesson : lessons.all()) {
            String action = lesson.getAttribute("onclick");
            Matcher match = VIDEO_ID.matcher(action == null ? "" : action);
            if (!match.find()) continue;
            String area = (String) lesson.evaluate("""
                    el => {
                      let node = el.parentElement;
                      while (node && node.id !== 'contents') {
                        if (node.querySelectorAll('span[onclick^="viewGo("]').length > 1) break;
                        const value = node.innerText || '';
                        if (value.includes('출석인정기간') || /[0-9]+\u0025/.test(value)) return value;
                        node = node.parentElement;
                      }
                      return '';
                    }
                    """);
            Integer percent = percent(area);
            State state = percent == null ? State.UNKNOWN : percent >= 100 ? State.WATCHED
                    : percent == 0 ? State.NOT_WATCHED : State.WATCHING;
            LocalDateTime due = null;
            try { due = LocalDateTime.parse(match.group(3), VIDEO_DATE); }
            catch (java.time.DateTimeException invalidDate) { /* Some classes omit an explicit deadline. */ }
            activities.add(new Item(id(course.id(), Kind.VIDEO, match.group(1) + ":" + match.group(2)),
                    course.id(), Kind.VIDEO, match.group(1) + "주차 · " + lesson.innerText().strip(),
                    due, state, null, percent, "", reference(page.url(), course.id()), now()));
        }
    }

    private static void readList(Page page, CourseEntry course, Kind kind, List<Item> activities, List<String> warnings) {
        String listUrl = page.url();
        Locator rows = page.locator("#contents table.bbslist tbody tr").filter(new Locator.FilterOptions()
                .setHas(page.locator(".subjt_top")));
        int length = rows.count();
        for (int number = 0; number < length; number++) {
            Locator row = rows.nth(number);
            String title = row.locator(".subjt_top").innerText().strip();
            if (title.isEmpty()) continue;
            String key = title;
            LocalDateTime due = kind == Kind.NOTICE ? null : lastDate(row.locator("td").last().innerText());
            State state = State.UNKNOWN;
            if (kind == Kind.ASSIGNMENT && row.locator("td").count() > 4) {
                Locator status = row.locator("td").nth(4).locator("img[alt]");
                if (status.count() > 0) state = submission(status.first().getAttribute("alt"));
            }
            String url = reference(listUrl, course.id());
            String detail = "";
            LocalDateTime submitted = null;
            if (kind != Kind.EXAM) {
                try {
                    row.locator(".site-link").first().click();
                    waitPath(page, kind == Kind.ASSIGNMENT ? "report_view_form.acl" : "notice_view_form.acl");
                    String query = URI.create(page.url()).getQuery();
                    if (query != null && !query.isBlank()) key = query;
                    url = reference(page.url(), course.id());
                    String content = page.locator("#contents").innerText();
                    if (kind == Kind.ASSIGNMENT) {
                        Matcher submittedDate = SUBMITTED_DATE.matcher(content);
                        if (submittedDate.find()) submitted = lastDate(submittedDate.group(1));
                        if (submitted != null) state = State.SUBMITTED;
                    }
                    detail = description(page, kind, content);
                } catch (PlaywrightException failure) {
                    warnings.add(course.name() + " " + kind.label + " 상세");
                } finally {
                    if (!page.url().equals(listUrl)) navigate(page, listUrl);
                }
            }
            activities.add(new Item(id(course.id(), kind, key), course.id(), kind, title, due, state,
                    submitted, null, detail, url, now()));
        }
    }

    private static String description(Page page, Kind kind, String content) {
        String body = (String) page.locator("#contents").evaluate("""
                root => {
                  const nodes = [...root.querySelectorAll('td, div')].filter(e => e.getClientRects().length);
                  const area = nodes.find(e => /^(bbs_content|view_content|bbsContent|view_con|board-view-content)( |$)/.test(e.className));
                  if (area) return area.innerText;
                  const heading = [...root.querySelectorAll('th')].find(e => e.innerText.trim() === '내용');
                  return heading?.nextElementSibling?.innerText || '';
                }
                """);
        if (body.isBlank()) {
            String section = content.split(kind == Kind.ASSIGNMENT ? "\\n과제제출\\s*\\n" : "\\n목록\\s*\\n", 2)[0];
            body = section.replaceAll("(?m)^.*(?:조회\\s*[:：]?\\s*\\d+|작성자|조회수|학습하기).*$", "");
        }
        return body.strip().substring(0, Math.min(12_000, body.strip().length()));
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
        Matcher match = DATE.matcher(value);
        LocalDateTime last = null;
        while (match.find()) {
            int hours = Integer.parseInt(match.group(5));
            String suffix = match.group(4);
            if (suffix != null) {
                if (hours < 1 || hours > 12) continue;
                boolean afternoon = suffix.equals("오후") || suffix.toUpperCase(Locale.ROOT).equals("PM");
                hours = hours % 12 + (afternoon ? 12 : 0);
            }
            try {
                last = LocalDateTime.of(Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)),
                        Integer.parseInt(match.group(3)), hours, Integer.parseInt(match.group(6)));
            } catch (java.time.DateTimeException invalid) {
                // Preserve the last usable value in a date range.
            }
        }
        return last;
    }

    private static String reference(String url, String course) {
        return url.contains("KJKEY=") ? url : url + (url.contains("?") ? "&" : "?") + "KJKEY=" + course;
    }

    private static String id(String course, Kind kind, String key) {
        return "eclass-" + UUID.nameUUIDFromBytes((course + ":" + kind.name() + ":" + key).getBytes(StandardCharsets.UTF_8));
    }

    private SchoolSync() {}
}
