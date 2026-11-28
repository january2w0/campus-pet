package campuspet.school;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.AriaRole;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class ElectronicAttendance {
    public record Lesson(int week, int period, LocalDate date, String time, String state) {}

    public record CourseRow(int weeklyPeriods, int present, int late, int early, int absent, List<Lesson> lessons) {}

    private static final Pattern SESSION = Pattern.compile("(\\d+)\\s*[-–]\\s*(\\d+)");
    private static final Pattern DATE = Pattern.compile("^(20\\d{2})[./-](\\d{1,2})[./-](\\d{1,2})");
    private static final String CLASSES = "tbody tr:not(.tr-no-data):visible";
    private static final String PAGINATION = "ul:visible:has(> li > a[aria-label='Next'])";

    private record Selection(Locator row, List<String> headers, List<String> values) {}

    public static Page openList(Page portalPage) {
        Page page = portalPage.context().newPage();
        try {
            page.setDefaultTimeout(12_000);
            page.setDefaultNavigationTimeout(15_000);
            SchoolBrowser.navigate(page, SchoolBrowser.ATTENDANCE);
            return page;
        } catch (PlaywrightException unavailable) {
            page.close();
            return null;
        } catch (RuntimeException failure) {
            page.close();
            throw failure;
        }
    }

    public static CourseRow read(Page page, String courseId) {
        if (page == null) return null;
        try {
            Selection course = findCourse(page, courseId);
            if (course == null) return null;
            int hours = course.headers().indexOf("학점및강의시간");
            int present = course.headers().indexOf("출석");
            int late = course.headers().indexOf("지각");
            int early = course.headers().indexOf("조퇴");
            int absent = course.headers().indexOf("결석");
            if (List.of(hours, present, late, early, absent).contains(-1)) return null;
            var row = course.values();
            String classHours = row.get(hours).strip();
            int weekly = classHours.matches("\\d+\\s*/\\s*\\d+") ? count(classHours.substring(classHours.indexOf('/') + 1)) : 0;
            return new CourseRow(weekly, count(row.get(present)), count(row.get(late)), count(row.get(early)),
                    count(row.get(absent)), lessons(page, course.row()));
        } catch (PlaywrightException | NumberFormatException unavailable) {
            return null;
        }
    }

    public static void openCourse(Page page, String courseId) {
        SchoolBrowser.navigate(page, SchoolBrowser.ATTENDANCE);
        Selection course = findCourse(page, courseId);
        if (course == null) throw new IllegalStateException("전자출결에서 선택한 과목을 찾을 수 없습니다.");
        course.row().click();
        table(page, "강의일자").waitFor();
    }

    private static Selection findCourse(Page page, String courseId) {
        Locator list = table(page, "교과목코드");
        Locator rows = list.locator(CLASSES);
        rows.first().waitFor();
        var headings = headers(list);
        int code = headings.indexOf("교과목코드");
        int section = headings.indexOf("분반");
        if (code < 0 || section < 0) return null;
        var values = cells(rows);
        for (int index = 0; index < values.size(); index++) {
            var row = values.get(index);
            if (row.size() == headings.size() && matchesCourse(courseId, row.get(code), row.get(section))) {
                return new Selection(rows.nth(index), headings, row);
            }
        }
        return null;
    }

    private static boolean matchesCourse(String courseId, String code, String section) {
        return !code.isBlank() && !section.isBlank() && courseId.endsWith(code.strip() + section.strip());
    }

    private static List<Lesson> lessons(Page page, Locator courseRow) {
        Locator detail = table(page, "강의일자");
        try {
            courseRow.click();
            Locator rows = detail.locator(CLASSES);
            rows.first().waitFor();
            var headers = headers(detail);
            int week = headers.indexOf("주차");
            int date = headers.indexOf("강의일자");
            int time = headers.indexOf("강의시간");
            int state = headers.indexOf("출결");
            if (List.of(week, date, time, state).contains(-1)) return null;
            expandPage(page, rows);
            List<Lesson> records = new ArrayList<>();
            for (int pageNumber = 1; pageNumber <= 12; pageNumber++) {
                for (var row : cells(rows)) {
                    if (row.size() != headers.size()) return null;
                    records.add(parseLesson(row.get(week), row.get(date), row.get(time), row.get(state)));
                }
                // The arrow can be disabled while the numbered pages are still available.
                Locator next = page.locator(PAGINATION).last().getByRole(AriaRole.LINK,
                        new Locator.GetByRoleOptions().setName(Integer.toString(pageNumber + 1)).setExact(true));
                if (next.count() == 0) return List.copyOf(records);
                String prior = rows.first().innerText();
                next.click();
                page.waitForCondition(() -> rows.count() != 0 && !prior.equals(rows.first().innerText()),
                        new Page.WaitForConditionOptions().setTimeout(10_000));
            }
            return null;
        } catch (PlaywrightException | IllegalArgumentException | java.time.DateTimeException unavailable) {
            return null;
        }
    }

    private static void expandPage(Page page, Locator rows) {
        Locator pagination = page.locator(PAGINATION).last();
        if (pagination.getByRole(AriaRole.LINK, new Locator.GetByRoleOptions().setName("2").setExact(true)).count() == 0) return;
        Locator size = page.locator("button.dropdown-toggle:visible").last();
        if (size.count() == 0 || !size.innerText().strip().equals("20")) return;
        size.click();
        Locator option = page.locator(".dropdown-menu:visible").getByRole(AriaRole.LINK,
                new Locator.GetByRoleOptions().setName("100").setExact(true));
        if (option.count() == 0) {
            size.click();
            return;
        }
        int previousSize = rows.count();
        option.click();
        page.waitForCondition(() -> rows.count() > previousSize, new Page.WaitForConditionOptions().setTimeout(8_000));
    }

    private static Lesson parseLesson(String session, String date, String time, String state) {
        var number = SESSION.matcher(session.strip());
        var day = DATE.matcher(date.strip());
        if (!number.matches() || !day.find()) throw new IllegalArgumentException("전자출결 주차 또는 날짜 형식이 다릅니다.");
        return new Lesson(Integer.parseInt(number.group(1)), Integer.parseInt(number.group(2)),
                LocalDate.of(Integer.parseInt(day.group(1)), Integer.parseInt(day.group(2)), Integer.parseInt(day.group(3))),
                time.strip(), state.strip());
    }

    private static Locator table(Page page, String heading) {
        Locator header = page.getByRole(AriaRole.COLUMNHEADER,
                new Page.GetByRoleOptions().setName(heading).setExact(true));
        return page.locator("table:visible").filter(new Locator.FilterOptions().setHas(header)).last();
    }

    private static List<String> headers(Locator table) {
        return table.locator("thead th").allInnerTexts().stream().map(text -> text.replaceAll("\\s+", "")).toList();
    }

    @SuppressWarnings("unchecked")
    private static List<List<String>> cells(Locator rows) {
        return (List<List<String>>) rows.evaluateAll("rows => rows.map(row => [...row.cells].map(cell => cell.innerText))");
    }

    private static int count(String text) {
        int count = Integer.parseInt(text.strip());
        if (count < 0) throw new NumberFormatException("Negative attendance count");
        return count;
    }

    private ElectronicAttendance() {}
}
