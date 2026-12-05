package campuspet;

import campuspet.school.SchoolBrowser;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

import static campuspet.AcademicData.*;

/** 대화형 콘솔로 학교에 연결해 실제 조회 범위와 소요 시간을 확인하는 수동 검증 도구다. */
final class LiveSchoolCheck {
    public static void main(String[] arguments) throws Exception {
        var console = System.console();
        if (console == null) throw new IllegalStateException("대화형 콘솔에서 실행해 주세요.");
        char[] accountEntry = console.readPassword("학생 계정: ");
        if (accountEntry == null) return;
        String account = new String(accountEntry);
        Arrays.fill(accountEntry, '\0');
        char[] password = console.readPassword("비밀번호: ");
        if (account == null || password == null) return;
        try {
            String owner = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(account.strip().getBytes(StandardCharsets.UTF_8)));
            Path db = arguments.length == 0 ? Path.of(System.getenv("LOCALAPPDATA"), "CampusPet", "campus.db")
                    : Path.of(arguments[0]);
            long start = System.nanoTime();
            AcademicStore store;
            try (var browser = new SchoolBrowser(null)) {
                browser.signIn(account.strip(), password);
                store = new AcademicStore(db).forSchoolOwner(owner);
                System.out.printf("학교 인증 완료 %.1f초%n", (System.nanoTime() - start) / 1e9);
                if (arguments.length >= 4 && arguments[1].equals("--assignment-examples")) {
                    var calendar = check(browser, SchoolSync.Request.page(SchoolSync.Scope.CALENDAR));
                    store.importSchool(calendar, owner);
                    for (String id : java.util.List.of(arguments[2], arguments[3])) {
                        var item = calendar.items().stream().filter(row -> row.url().contains("RT_SEQ=" + id)).findFirst().orElseThrow();
                        store.saveSchoolDetail(SchoolBoards.readDetail(browser, item), owner);
                    }
                    checkAssignmentExamples(store.read().items(), arguments[2], arguments[3]);
                    if (arguments.length == 5) checkNotices(browser, store, owner, arguments[4]);
                    return;
                }
                checkNotices(browser, store, owner, null);
                var calendar = check(browser, SchoolSync.Request.page(SchoolSync.Scope.CALENDAR));
                store.importSchool(calendar, owner);
                if (calendar.items().stream().anyMatch(item -> item.kind() == Kind.VIDEO)
                        || !calendar.electronicAttendance().isEmpty() || !calendar.weeklyAttendance().isEmpty()) {
                    throw new AssertionError("캘린더 동기화에서 선택 전 항목을 조회했습니다.");
                }
                for (Course course : calendar.courses().stream().limit(2).toList()) {
                    var attendance = check(browser, SchoolSync.Request.attendance(course));
                    if (!attendance.electronicAttendance().keySet().equals(java.util.Set.of(course.id()))
                            || !attendance.weeklyAttendance().keySet().equals(java.util.Set.of(course.id()))) {
                        throw new AssertionError("선택한 과목의 출결만 가져와야 합니다.");
                    }
                    store.importSchool(attendance, owner);
                }
                var videos = check(browser, SchoolSync.Request.page(SchoolSync.Scope.VIDEOS));
                if (videos.items().stream().anyMatch(item -> item.kind() != Kind.VIDEO)) {
                    throw new AssertionError("온라인 강의 화면의 자료만 가져와야 합니다.");
                }
                store.importSchool(videos, owner);
            }
            var result = store.read();
            System.out.printf("주차별 전자출결 %d과목 · %d교시%n", result.weekly().size(),
                    result.weekly().values().stream().mapToInt(java.util.List::size).sum());
            System.out.printf("출결 배점 %d과목 · e-Class 출석 %d과목%n",
                    result.courses().stream().filter(course -> course.points() != null).count(), result.onlineAttendanceCourseIds().size());
            System.out.printf("F 기준 계산 가능 %d과목%n", result.courses().stream().filter(course ->
                    result.electronic().containsKey(course.id()) && course.totalPeriods() != null).count());
            for (Kind kind : Kind.values()) {
                System.out.printf("%s %d건%n", kind.label, result.items().stream().filter(item -> item.kind() == kind).count());
            }
            System.out.printf("제출 완료 %d건 · 시청 진도 %d건 · 마감 입력 %d건%n",
                    result.items().stream().filter(item -> item.displayState() == State.SUBMITTED).count(),
                    result.items().stream().filter(item -> item.progress() != null).count(),
                    result.items().stream().filter(item -> item.due() != null).count());
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    /** 평가가 공개된 과제와 코드가 있는 과제를 각각 골라 통계와 줄바꿈의 보존을 확인한다. */
    private static void checkAssignmentExamples(java.util.List<Item> items, String assessedId, String codeId) {
        Item assessed = items.stream().filter(item -> item.url().contains("RT_SEQ=" + assessedId)).findFirst().orElseThrow();
        AssignmentStats stats = assessed.statistics();
        if (stats == null || stats.score().isBlank() || stats.summary().size() < 6 || stats.distribution().isEmpty()) {
            throw new AssertionError("실제 과제의 평가점수, 통계 요약 또는 점수 분포를 저장하지 못했습니다.");
        }
        Item code = items.stream().filter(item -> item.url().contains("RT_SEQ=" + codeId)).findFirst().orElseThrow();
        String body = ItemDetails.portalContent(code).body().replace('\u00a0', ' ');
        if (!body.contains("public class HelloWorld {\n  public static void main(String[] args) {\n    System.out.println(")) {
            throw new AssertionError("원본 코드의 연속 줄바꿈 또는 들여쓰기를 저장하지 못했습니다.");
        }
        if (code.statistics() != null) throw new AssertionError("점수를 공개하지 않은 과제에 통계가 추가됐습니다.");
        System.out.printf("요약 통계 %d개 · 점수별 분포 %d행 · 코드 줄바꿈·들여쓰기 확인%n",
                stats.summary().size(), stats.distribution().size());
    }

    /** 목록을 열 때 상세 요청이 나가지 않고, 선택한 공지 한 건만 조회되는지 확인한다. */
    private static void checkNotices(SchoolBrowser browser, AcademicStore store, String owner, String tableNoticeId) throws Exception {
        var detailRequests = new java.util.ArrayList<String>();
        java.util.function.Consumer<com.microsoft.playwright.Request> countDetails = request -> {
            if (request.url().contains("/notice_view_form.acl?")) detailRequests.add(request.url());
        };
        browser.page.context().onRequest(countDetails);
        try {
            var notices = check(browser, SchoolSync.Request.page(SchoolSync.Scope.NOTICES));
            if (notices.items().isEmpty() || !detailRequests.isEmpty()
                    || notices.items().stream().anyMatch(item -> item.kind() != Kind.NOTICE || !item.detail().isBlank())) {
                throw new AssertionError("공지 화면 진입 시 목록만 가져와야 합니다.");
            }
            store.importSchool(notices, owner);
            long start = System.nanoTime();
            Item selected = tableNoticeId == null ? notices.items().get(0)
                    : notices.items().stream().filter(item -> item.url().contains("ARTL_NUM=" + tableNoticeId)).findFirst().orElseThrow();
            Item notice = SchoolBoards.readDetail(browser, selected);
            if (notice.detail().isBlank() || detailRequests.size() != 1) {
                throw new AssertionError("선택한 공지 한 건의 본문만 가져와야 합니다.");
            }
            store.saveSchoolDetail(notice, owner);
            if (tableNoticeId != null) {
                Item saved = store.read().items().stream().filter(item -> item.id().equals(notice.id())).findFirst().orElseThrow();
                if (saved.formattedBody() == null) throw new AssertionError("공지 본문의 표 구조를 저장하지 못했습니다.");
                var tables = saved.formattedBody().blocks().stream().map(PostBody.Block::table)
                        .filter(java.util.Objects::nonNull).toList();
                if (tables.isEmpty() || tables.get(0).rows().size() < 2 || tables.get(0).rows().get(0).size() < 2) {
                    throw new AssertionError("공지 본문의 표를 행과 열로 읽지 못했습니다.");
                }
                var first = tables.get(0);
                System.out.printf("공지 본문 표 %d개 · 첫 표 %d행 × %d열%n", tables.size(),
                        first.rows().size(), first.rows().get(0).size());
            }
            System.out.printf("클릭한 공지 본문 %.1f초 · 상세 요청 %d건%n", (System.nanoTime() - start) / 1e9, detailRequests.size());
        } finally {
            browser.page.context().offRequest(countDetails);
        }
    }

    /** 조회 경로에서 보고한 시간을 항목별로 합산해 병목을 확인할 수 있게 출력한다. */
    private static SchoolSync.Download check(SchoolBrowser browser, SchoolSync.Request request) {
        Map<String, Long> timings = new LinkedHashMap<>();
        long start = System.nanoTime();
        var result = SchoolSync.read(browser, request, stage -> {}, (stage, elapsed) -> timings.merge(stage, elapsed, Long::sum));
        System.out.printf("%s %.1f초 · 일정 %d건 · 전자출결 %d과목 · 경고 %d건%n", request.scope().label,
                (System.nanoTime() - start) / 1e9, result.items().size(), result.electronicAttendance().size(),
                result.warnings().size());
        timings.forEach((stage, elapsed) -> System.out.printf("구간 %-22s %5.2f초%n", stage, elapsed / 1e9));
        return result;
    }
}
