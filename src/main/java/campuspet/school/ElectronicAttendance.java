package campuspet.school;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;

import java.util.ArrayList;
import java.util.List;

public final class ElectronicAttendance {
    public record CourseRow(String code, String section, int weeklyPeriods, int present,
                            int late, int early, int absent) {}

    public static List<CourseRow> read(Page portalPage) {
        try (Page page = portalPage.context().newPage()) {
            page.setDefaultTimeout(8_000);
            page.setDefaultNavigationTimeout(12_000);
            SchoolBrowser.navigate(page, SchoolBrowser.ATTENDANCE);
            Locator table = page.locator("table").filter(new Locator.FilterOptions().setHasText("교과목코드")).last();
            Locator rows = table.locator("tbody tr:not(.tr-no-data):visible");
            rows.first().waitFor();
            List<String> headers = table.locator("thead th").allInnerTexts();
            int codeColumn = headers.indexOf("교과목코드");
            int sectionColumn = headers.indexOf("분반");
            int hoursColumn = headers.indexOf("학점및강의시간");
            int presentColumn = headers.indexOf("출석");
            int lateColumn = headers.indexOf("지각");
            int earlyColumn = headers.indexOf("조퇴");
            int absentColumn = headers.indexOf("결석");
            if (List.of(codeColumn, sectionColumn, hoursColumn, presentColumn, lateColumn, earlyColumn, absentColumn).contains(-1)) {
                return List.of();
            }
            List<CourseRow> result = new ArrayList<>();
            for (Locator row : rows.all()) {
                var cells = row.locator("td").allInnerTexts();
                if (cells.size() != headers.size()) continue;
                try {
                    String hours = cells.get(hoursColumn).strip();
                    int weekly = hours.matches("\\d+\\s*/\\s*\\d+")
                            ? count(hours.substring(hours.indexOf('/') + 1)) : 0;
                    result.add(new CourseRow(cells.get(codeColumn).strip(), cells.get(sectionColumn).strip(), weekly,
                            count(cells.get(presentColumn)), count(cells.get(lateColumn)),
                            count(cells.get(earlyColumn)), count(cells.get(absentColumn))));
                } catch (NumberFormatException unconfirmed) {
                    // An incomplete course row is not a confirmed attendance total.
                }
            }
            return List.copyOf(result);
        } catch (PlaywrightException unavailable) {
            return List.of();
        }
    }

    private static int count(String text) {
        int count = Integer.parseInt(text.strip());
        if (count < 0) throw new NumberFormatException("Negative attendance count");
        return count;
    }

    private ElectronicAttendance() {}
}
