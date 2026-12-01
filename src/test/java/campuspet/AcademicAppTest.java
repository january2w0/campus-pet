package campuspet;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.ui.FlatUIUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComponent;

import static campuspet.AcademicData.*;
import static org.junit.jupiter.api.Assertions.*;

/** 학교 응답 해석, DB 반영, Swing 상호작용을 검증하는 회귀 테스트다. */
class AcademicAppTest {
    @Test
    void keepsCourseNamesAndSectionsOnOneLine() {
        var course = new Course("java", "  자바 프로그래밍\n  \n\t\u00a0(02)  ", null, null, null, null, null, "");
        assertEquals("자바 프로그래밍 (02)", course.name());
        assertEquals(course.name(), SchoolSync.Request.attendance(course).courseName());
    }

    @Test
    void capsCoursePickerWidthAndKeepsTheSelectedNameAvailable() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            Theme.setup();
            String name = "객체 지향 설계 및 프로그래밍 실습 ".repeat(5).strip() + " (02)";
            var course = new Course("java", name, null, null, null, null, null, "");
            var picker = new javax.swing.JComboBox<>(new Object[]{"모든 과목", course});
            Theme.coursePicker(picker, 146, 236);
            assertEquals(236, picker.getPreferredSize().width);
            assertEquals(146, picker.getMinimumSize().width);
            picker.setSelectedItem(course);
            assertEquals(name, picker.getToolTipText());
            picker.setSelectedIndex(0);
            assertEquals("모든 과목", picker.getToolTipText());
        });
    }

    @Test
    void calendarUsesTheExamDateInAnAnnouncement() {
        var posted = java.time.LocalDate.of(2026, 11, 24);
        assertEquals("2026-12-10 17:50", ExamNotice.find("[기말고사]12월 10일(목) 17:50 / E동 222호", "", posted).display());
        assertEquals("2026-12-14 6교시", ExamNotice.find("기말고사 안내", "일시 : 12/14(월) 6교시(50분간)", posted).display());
        assertEquals("2026-09-30", ExamNotice.find("조편성 및 수시고사", "기한 : 9월 29일까지\n일정 : 9월 30일 수업 시간", posted).display());
        assertEquals("2026-12-11 13:30", ExamNotice.find("퀴즈 일정 변경", "변경 전 12/10 → 변경 후 12/11 오후 1시 30분", posted).display());
        assertNull(ExamNotice.find("수시고사 3 점수", "11월 21일 오후 4시", posted));
        assertNull(ExamNotice.find("중간고사 준비", "범위 : 교재 2-3장", posted));
        assertEquals("2026-12-10", ExamNotice.find("기말고사 일정", "1. 12월 10일", posted).display());
        assertNull(ExamNotice.find("중간고사 안내", "시험일은 추후 공지합니다.", posted));
    }

    @Test
    void refreshingNoticeListKeepsScheduleUntilCalendarConfirmsAChange() throws Exception {
        var store = new AcademicStore(temp.resolve("notice-calendar.db"));
        Course course = new Course("course", "자바", null, null, null, null, null, "");
        var base = new Item("notice", course.id(), Kind.NOTICE, "기말고사 안내", null, State.UNKNOWN, null, null, "", "", now());
        var scheduled = new Item(base.id(), base.courseId(), base.kind(), base.title(), null, base.state(), null, null,
                "", "", now(), null, null, now(), null, new ExamNotice(java.time.LocalDate.of(2026, 12, 10), "17:50"));
        store.importSchool(new SchoolSync.Download(List.of(course), List.of(scheduled), List.of(), List.of(),
                Map.of(), Map.of(), java.util.Set.of(), true, false, java.util.Set.of()), "owner");
        store.importSchool(new SchoolSync.Download(List.of(course), List.of(base), List.of(), List.of(), Map.of(), Map.of()), "owner");
        assertEquals(scheduled.noticeExam(), CalendarPage.schedule(store.read().items()).get(0).noticeExam());
        store.importSchool(new SchoolSync.Download(List.of(course), List.of(base), List.of(), List.of(),
                Map.of(), Map.of(), java.util.Set.of(), true, false, java.util.Set.of()), "owner");
        assertTrue(CalendarPage.schedule(store.read().items()).isEmpty());
    }

    @Test
    /** 게시판 조회 실패와 글 삭제를 구별하고, 과목이 빠져도 개인 일정을 보존하는지 확인한다. */
    void reconcilesOnlyCompleteBoardsAndKeepsPersonalSchedulesAcrossEnrollmentChanges() throws Exception {
        var store = new AcademicStore(temp.resolve("refresh.db"));
        var java = new Course("java", "자바", null, null, null, null, null, "");
        var math = new Course("math", "확통", null, null, null, null, null, "");
        var notice = new Item("eclass-n", "java", Kind.NOTICE, "공지", null, State.UNKNOWN, null, null, "", "", now());
        var exam = new Item("eclass-e", "java", Kind.EXAM, "시험", now(), State.UNKNOWN, null, null, "", "", now());
        var other = new Item("eclass-m", "math", Kind.NOTICE, "다른 과목 공지", null, State.UNKNOWN, null, null, "", "", now());
        var personal = new Item(UUID.randomUUID().toString(), "math", Kind.EXAM, "내 시험", now(),
                State.UNKNOWN, null, null, "", "", now());
        var own = new Item(UUID.randomUUID().toString(), "java", Kind.EXAM, "내 일정", now(),
                State.UNKNOWN, null, null, "", "", now());
        store.importSchool(new SchoolSync.Download(List.of(java, math), List.of(notice, exam, other), List.of(), List.of(),
                Map.of(), Map.of()), "owner");
        store.savePersonalSchedule(personal, "owner");
        store.savePersonalSchedule(own, "owner");

        var noticeBoard = new SchoolSync.Board("java", Kind.NOTICE);
        var partial = new SchoolSync.Download(List.of(java), List.of(), List.of(), List.of("시험 조회 실패"),
                Map.of(), Map.of(), Set.of(), false, false, Set.of(noticeBoard));
        store.importSchool(partial, "owner");
        assertEquals(Set.of(exam, other, personal, own), Set.copyOf(store.read().items()));
        assertEquals(2, store.read().courses().size());

        var roster = new SchoolSync.Download(List.of(java), List.of(), List.of(), List.of(), Map.of(), Map.of(),
                Set.of(), false, true, Set.of(new SchoolSync.Board("java", Kind.EXAM)));
        store.importSchool(roster, "owner");
        store.importSchool(roster, "owner");
        var current = store.read();
        assertEquals(List.of(java), current.courses());
        assertEquals(Set.of(personal, own), Set.copyOf(current.items()));
        assertEquals("확통", current.courseName(personal.courseId()));
        store.importSchool(new SchoolSync.Download(List.of(math), List.of(), List.of(), List.of(), Map.of(), Map.of()), "owner");
        assertEquals(List.of(java), store.read().courses(), "과목 하나의 출결 조회는 수강 목록을 바꾸지 않는다");

        store.importSchool(new SchoolSync.Download(List.of(java, math), List.of(), List.of(), List.of(),
                Map.of(), Map.of(), Set.of(), false, true, Set.of()), "owner");
        assertEquals(Set.of(other, personal, own), Set.copyOf(store.read().items()));
        assertEquals(2, store.read().courses().size());
    }

    @Test
    void bothBoardsCanDescribeTheSameExamWithoutHidingASecondSitting() {
        var start = LocalDateTime.of(2026, 12, 10, 17, 50);
        var exam = new Item("exam", "java", Kind.EXAM, "기말고사", start.plusHours(1), State.UNKNOWN,
                null, null, "", "", now(), null, null, null, new ExamInfo(start, null));
        var same = new Item("post", "java", Kind.NOTICE, "[기말고사] 시험안내", null, State.UNKNOWN, null, null, "", "",
                now(), null, null, null, null, new ExamNotice(start.toLocalDate(), "17:50"));
        var other = new Item("later", "java", Kind.NOTICE, "기말고사 2분반", null, State.UNKNOWN, null, null, "", "",
                now(), null, null, null, null, new ExamNotice(start.toLocalDate(), "19:00"));
        assertEquals(List.of(exam, other), CalendarPage.schedule(List.of(same, other, exam)));
    }
    private static final int BUTTON_RENDER_SCALE = 4;
    @TempDir Path temp;

    @Test
    void usesOnlyMatchingSchoolDetailLinks() {
        assertEquals("https://eclass.tukorea.ac.kr/ilos/st/course/notice_view_form.acl?ARTL_NUM=123",
                SchoolBoards.detailUrl("pageMove('/ilos/st/course/notice_view_form.acl?ARTL_NUM=123'); return false;", Kind.NOTICE));
        assertNull(SchoolBoards.detailUrl("pageMove('/ilos/st/course/report_view_form.acl?ARTL_NUM=123');", Kind.NOTICE));
        assertNull(SchoolBoards.detailUrl("pageMove('//example.org/ilos/st/course/notice_view_form.acl?x=1');", Kind.NOTICE));
        assertNull(SchoolBoards.detailUrl("openNotice(123)", Kind.NOTICE));
        assertEquals("https://eclass.tukorea.ac.kr/ilos/st/course/test_view_form.acl?exam_setup_seq=2&start=&display=",
                SchoolBoards.detailUrl("location.href='/ilos/st/course/test_view_form.acl?exam_setup_seq=2&start=&display='", Kind.EXAM));
        assertNull(SchoolBoards.detailUrl("location.href='/ilos/st/course/test_start_form.acl?exam_setup_seq=2'", Kind.EXAM));
    }

    @Test
    void keepsOfficialExamTimesAndAnnouncementAcrossListRefresh() throws Exception {
        var store = new AcademicStore(temp.resolve("exams.db"));
        var course = new Course("course", "시험 과목", null, null, null, null, null, "");
        var start = LocalDateTime.of(2026, 12, 14, 10, 30);
        var end = start.plusHours(1);
        String release = "2026.12.15 오전 12:00 ~ 2026.12.18 오후 11:59";
        var exam = new Item("eclass-exam", course.id(), Kind.EXAM, "기말고사", end, State.UNKNOWN,
                null, null, "", "", start, null, null, null, new ExamInfo(start, null));
        var detail = new Item(exam.id(), course.id(), Kind.EXAM, exam.title(), end, State.UNKNOWN,
                null, null, "시험 안내", "", start, null, null, null, new ExamInfo(start, release));
        var download = new SchoolSync.Download(List.of(course), List.of(exam), List.of(), List.of(), Map.of(), Map.of());
        store.importSchool(download, "account");
        store.saveSchoolDetail(detail, "account");
        store.importSchool(download, "account");
        assertEquals(List.of(detail), store.read().items());
    }

    @Test
    void separatesRecognizedPortalFieldsAndPreservesTheBody() {
        String stored = "실습과제\n과제\n제목\t과제 안내\n\n게시일\t어제\n마감일\t2026.12.07 오후 11:59\n점수공개\t\n미공개\n\n"
                + "첫 문단\n\n게시일\t본문에 작성한 항목\n목록\n 댓글 0";
        LocalDateTime due = LocalDateTime.of(2026, 12, 7, 23, 59);
        var portal = new Item("eclass-test", "course", Kind.ASSIGNMENT, "과제 안내", due,
                State.NOT_SUBMITTED, null, null, stored, "", due);
        assertEquals(List.of(new ItemDetails.Fact("게시일", "어제"), new ItemDetails.Fact("점수공개", "미공개")),
                ItemDetails.portalContent(portal).facts());
        assertEquals("첫 문단\n\n게시일\t본문에 작성한 항목", ItemDetails.portalContent(portal).body());

        var manual = new Item("manual", "course", Kind.ASSIGNMENT, "과제 안내", due,
                State.NOT_SUBMITTED, null, null, stored, "", due);
        assertEquals(stored, ItemDetails.portalContent(manual).body());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    /** 서버 오류와 타임아웃, 요청 제한을 실제 로그인 화면으로의 이동과 구분하는지 확인한다. */
    void distinguishesSchoolErrorsFromAnExplicitLoginRequest() {
        try (var browser = new campuspet.school.SchoolBrowser(null)) {
            var page = browser.page;
            String login = "https://ksc.tukorea.ac.kr/sso/login_stand.jsp";
            var response = new java.util.concurrent.atomic.AtomicInteger(503);
            page.route(campuspet.school.SchoolBrowser.ECLASS + "/**", route -> {
                var data = new com.microsoft.playwright.Route.FulfillOptions().setContentType("text/html");
                if (!route.request().url().contains("/sso/")) {
                    route.fulfill(data.setBody("<p>e-Class</p>"));
                } else if (response.get() == 302) {
                    route.fulfill(data.setStatus(302).setHeaders(Map.of("Location", login)));
                } else if (response.get() == 0) {
                    route.abort("timedout");
                } else {
                    route.fulfill(data.setStatus(response.get()).setBody("<p>School unavailable</p>"));
                }
            });
            page.route(login, route -> route.fulfill(new com.microsoft.playwright.Route.FulfillOptions()
                    .setContentType("text/html").setBody("<input id='internalId'><input type='password'>")));

            var unavailable = assertThrows(campuspet.school.SchoolBrowser.ClassHomeUnavailable.class, browser::openClassHome);
            assertTrue(unavailable.getMessage().contains("503"));
            page.navigate("about:blank");
            response.set(429);
            assertThrows(campuspet.school.SchoolBrowser.RequestLimited.class, browser::openClassHome);
            page.navigate("about:blank");
            response.set(302);
            assertThrows(campuspet.school.SchoolBrowser.SessionExpired.class, browser::openClassHome);
            page.navigate("about:blank");
            response.set(0);
            assertThrows(campuspet.school.SchoolBrowser.ClassHomeUnavailable.class, browser::openClassHome);
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    /** 시험·공지 첫 페이지 동시 조회는 같은 과목에서만 사용하고, 페이지가 더 있으면 일반 조회로 돌아간다. */
    void calendarBoardShortcutRespectsCoursePaginationAndSchoolLimits() {
        try (var browser = new campuspet.school.SchoolBrowser(null)) {
            var page = browser.page;
            String origin = "https://example.invalid";
            String form = "ky=course-a&ud=student&start=&display=1&SCH_VALUE=";
            String emptyTable = "<table class='bbslist'><tbody><tr><td>자료가 없습니다</td></tr></tbody></table>";
            var noticeRequests = new java.util.concurrent.atomic.AtomicInteger();
            page.route(origin + "/**", route -> {
                String path = java.net.URI.create(route.request().url()).getPath();
                var response = new com.microsoft.playwright.Route.FulfillOptions().setContentType("text/html; charset=utf-8");
                if (path.endsWith("/notice_list.acl")) {
                    assertEquals("POST", route.request().method());
                    assertEquals(form, route.request().postData());
                    if (noticeRequests.incrementAndGet() == 1) {
                        response.setBody(emptyTable + "<a onclick='listPage(2)'>2</a>");
                    } else response.setStatus(429);
                } else if (path.endsWith("/test_list_form.acl")) {
                    response.setBody("<main id='contents'>" + emptyTable + "</main>");
                } else response.setBody("<a id='menu_notice' href='/ilos/st/course/notice_list_form.acl'>공지</a>"
                        + "<a id='menu_test' href='/ilos/st/course/test_list_form.acl'>시험</a>");
                route.fulfill(response);
            });
            page.navigate(origin + "/course");
            assertTrue(SchoolBoards.prefetchCalendarBoards(page, "course-b", form).isEmpty());
            assertEquals(0, noticeRequests.get());
            var boards = SchoolBoards.prefetchCalendarBoards(page, "course-a", form);
            assertEquals(java.util.Set.of(Kind.EXAM), boards.keySet());
            assertTrue(boards.get(Kind.EXAM).isEmpty());
            assertThrows(campuspet.school.SchoolBrowser.RequestLimited.class,
                    () -> SchoolBoards.prefetchCalendarBoards(page, "course-a", form));
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void recognizesAnEmptyEnrollmentListAndRejectsUnrecognizedCourseRows() {
        try (var browser = new campuspet.school.SchoolBrowser(null)) {
            var page = browser.page;
            String roster = "<main id='contentsIndex'><div class='m-box2'><div class='title-01'><strong>수강과목</strong></div><ol>%s</ol></div></main>";
            String course = "<li><em class='sub_open' onclick=\"eclassRoom('A1')\">자바</em></li>";
            page.setContent(roster.formatted("<li>조회할 자료가 없습니다.</li>"));
            assertTrue(SchoolSync.courseEntries(page).isEmpty());
            page.setContent(roster.formatted(course + "<li></li>"));
            assertEquals(1, SchoolSync.courseEntries(page).size());
            page.setContent(roster.formatted(course + "<li>형식이 변경된 과목</li>"));
            assertThrows(IllegalStateException.class, () -> SchoolSync.courseEntries(page));
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void distinguishesAnUnstyledPostTitleFromAnIncompleteBoard() {
        try (var browser = new campuspet.school.SchoolBrowser(null)) {
            var page = browser.page;
            var body = new java.util.concurrent.atomic.AtomicReference<>("""
                    <main id="contents"><table class="bbslist"><tbody><tr><td><a class="site-link">
                    <div>기말시험 안내</div><div class="subjt_bottom">작성자와 조회수</div>
                    </a></td></tr></tbody></table></main>
                    """);
            page.route("https://example.invalid/**", route -> route.fulfill(new com.microsoft.playwright.Route.FulfillOptions()
                    .setContentType("text/html; charset=utf-8").setBody(route.request().url().endsWith("/home")
                            ? "<a id='menu_test' href='/ilos/st/course/test_list_form.acl'>시험</a>" : body.get())));
            page.navigate("https://example.invalid/home");
            String form = "ky=course&ud=current&SCH_VALUE=&start=1&display=1";
            assertEquals(1, SchoolBoards.prefetchCalendarBoards(page, "course", form).get(Kind.EXAM).size());
            body.set("<main id='contents'><table class='bbslist'><tr><td>제목 없음</td><td>정보</td></tr></table></main>");
            assertFalse(SchoolBoards.prefetchCalendarBoards(page, "course", form).containsKey(Kind.EXAM));
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void readsEveryPublishedVideoWeekBeforeReplacingTheCourseList() {
        try (var browser = new campuspet.school.SchoolBrowser(null)) {
            var page = browser.page;
            String origin = campuspet.school.SchoolBrowser.ECLASS;
            String initial = """
                    <main id="contents">
                      <button id="week-4" class="wb-on wb-choice">4주</button>
                      <button id="week-11" class="wb-on">11주</button>
                      <button id="week-13" class="wb-on">13주</button>
                      <div id="lecture_form">
                        <div class="lecture-box">
                          <span onclick="viewGo('4', '1', '202612062359')">완료 영상</span> 100%
                        </div>
                      </div>
                    </main>
                    <script>
                      document.querySelectorAll('.wb-on').forEach(tab => tab.onclick = async () => {
                        document.querySelector('.wb-choice').classList.remove('wb-choice');
                        tab.classList.add('wb-choice');
                        const result = await fetch('online_list.acl', {method: 'POST', body: tab.id.slice(5)});
                        document.querySelector('#lecture_form').innerHTML = await result.text();
                      });
                    </script>
                    """;
            var failLastWeek = new java.util.concurrent.atomic.AtomicBoolean();
            page.route(origin + "/ilos/st/course/**", route -> {
                var response = new com.microsoft.playwright.Route.FulfillOptions().setContentType("text/html; charset=utf-8");
                if (route.request().url().endsWith("/online_list.acl")) {
                    String week = route.request().postData();
                    if (week.equals("13") && failLastWeek.get()) {
                        route.fulfill(response.setStatus(503).setBody("Unavailable"));
                    } else {
                        route.fulfill(response.setBody("""
                                <div class="lecture-box">
                                  <span onclick="viewGo('%s', '1', '202612062359')">남은 영상</span> 0%%
                                </div>
                                """.formatted(week)));
                    }
                } else {
                    route.fulfill(response.setBody(initial));
                }
            });
            var videos = new java.util.ArrayList<Item>();
            var completed = new java.util.HashSet<SchoolSync.Board>();
            var course = new SchoolSync.CourseEntry("java", "자바");
            String list = origin + "/ilos/st/course/online_list_form.acl";
            page.navigate(list);
            SchoolSync.readVideos(page, course, videos, new java.util.HashSet<>(), completed);
            assertEquals(List.of("4주차 · 완료 영상", "11주차 · 남은 영상", "13주차 · 남은 영상"),
                    videos.stream().map(Item::title).toList());
            assertEquals(List.of(100, 0, 0), videos.stream().map(Item::progress).toList());
            assertEquals(Set.of(new SchoolSync.Board("java", Kind.VIDEO)), completed);

            failLastWeek.set(true);
            completed.clear();
            videos.clear();
            page.navigate(list);
            assertThrows(IllegalArgumentException.class,
                    () -> SchoolSync.readVideos(page, course, videos, new java.util.HashSet<>(), completed));
            assertEquals(2, videos.size());
            assertTrue(completed.isEmpty());
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    /** 코드 블록과 표가 섞인 본문에서 들여쓰기와 줄 구분을 유지하는지 확인한다. */
    void keepsEditorLineBreaksAndIndentation() {
        try (var browser = new campuspet.school.SchoolBrowser(null)) {
            var page = browser.page;
            page.route("https://example.invalid/**", route -> route.fulfill(new com.microsoft.playwright.Route.FulfillOptions()
                    .setContentType("text/html; charset=utf-8").setBody("""
                    <style>p{margin:0}</style><main id="contents"><table><tr><td class="textviewer">
                    <p>첫 줄</p><p><br></p><ul><li>목록 A</li><li>목록 B</li></ul><div><p>class C {</p>
                    <p>&nbsp;&nbsp;go();</p><p>}</p></div><table><tr><td><p>열 1</p><p>열 2</p></td></tr></table>
                    <pre>  조회수 코드\n    두 번째 줄</pre></td></tr></table></main>
                    """)));
            page.navigate("https://example.invalid/article");
            var item = new Item("school", "java", Kind.ASSIGNMENT, "과제", null, State.UNKNOWN, null, null, "", "", now());
            var detail = SchoolPost.item(page, item);
            var blocks = detail.formattedBody().blocks();
            assertEquals("첫 줄\n\n목록 A\n목록 B\nclass C {\n  go();\n}", blocks.get(0).text().replace('\u00a0', ' '));
            assertEquals("열 1\n열 2", blocks.get(1).table().rows().get(0).get(0).text());
            assertEquals("  조회수 코드\n    두 번째 줄", blocks.get(2).text());
            assertTrue(detail.detail().contains("조회수 코드"));
        }
    }

    @Test
    void appliesLocalAttendanceRulesAfterSchoolRefreshAndClearsIndividualOverrides() throws Exception {
        Path file = temp.resolve("rules.db");
        var store = new AcademicStore(file);
        var course = new Course("course", "과목", 48, new BigDecimal("20"), null, null, null, "");
        var totals = new AttendanceTotals(10, 2, 1, 3);
        var initial = new SchoolSync.Download(List.of(course), List.of(), List.of(), List.of(),
                Map.of(course.id(), totals), Map.of());
        store.importSchool(initial, "account");
        var rules = new AttendanceRules(40, null, new BigDecimal("2"), new BigDecimal("0.5"), BigDecimal.ZERO);
        store.saveAttendanceRules(course.id(), rules, "account");
        var schoolUpdate = new Course(course.id(), course.name(), 52, new BigDecimal("25"),
                BigDecimal.ONE, null, null, "");
        store.importSchool(new SchoolSync.Download(List.of(schoolUpdate), List.of(), List.of(), List.of(), Map.of(), Map.of()),
                "account");

        var saved = new AcademicStore(file).read();
        assertEquals(schoolUpdate, saved.courses().get(0));
        var effective = saved.courses().get(0).withAttendanceRules(saved.attendanceRules().get(course.id()));
        var summary = summarize(effective, saved.electronic().get(course.id()));
        assertEquals(new BigDecimal("18.0"), summary.score());
        assertEquals(6, summary.untilF());
        var cleared = new AttendanceRules(null, null, null, new BigDecimal("0.5"), BigDecimal.ZERO);
        assertThrows(IllegalStateException.class, () -> store.saveAttendanceRules(course.id(), cleared, "other-account"));
        store.saveAttendanceRules(course.id(), cleared, "account");
        var afterClear = store.read();
        assertEquals(52, afterClear.courses().get(0).withAttendanceRules(afterClear.attendanceRules().get(course.id())).totalPeriods());
    }

    @Test
    /** 계정별 파일이 구분되며 기존 형식의 DB도 같은 계정에서 다시 쓸 수 있는지 확인한다. */
    void isolatesSchoolRecordsByAccountAndReopensLegacyRecords() throws Exception {
        Path file = temp.resolve("accounts.db");
        var preferences = new AcademicStore(file);
        String originalOwner = "a".repeat(64);
        String otherOwner = "b".repeat(64);
        var course = new Course("shared-course", "공통 과목", null, null, null, null, null, "");
        var personal = new Item(java.util.UUID.randomUUID().toString(), course.id(), Kind.EXAM, "첫 계정의 시험", now(),
                State.UNKNOWN, null, null, "직접 추가", "", now());
        var notice = new Item("notice", course.id(), Kind.NOTICE, "두 번째 계정의 공지", null,
                State.UNKNOWN, null, null, "", "https://eclass.tukorea.ac.kr/notice", now());
        preferences.importSchool(new SchoolSync.Download(List.of(course), List.of(), List.of(), List.of(),
                Map.of(), Map.of()), originalOwner);
        preferences.savePersonalSchedule(personal, originalOwner);
        preferences.setPetVisible(false);

        var other = preferences.forSchoolOwner(otherOwner);
        assertTrue(other.read().courses().isEmpty());
        assertTrue(other.read().items().isEmpty());
        other.importSchool(new SchoolSync.Download(List.of(course), List.of(notice), List.of(), List.of(),
                Map.of(), Map.of()), otherOwner);
        assertThrows(IllegalStateException.class, () -> other.savePersonalSchedule(personal, originalOwner));

        var reopened = new AcademicStore(file);
        assertEquals(List.of(personal.title()), reopened.forSchoolOwner(originalOwner).read().items().stream().map(Item::title).toList());
        assertEquals(List.of(notice.title()), reopened.forSchoolOwner(otherOwner).read().items().stream().map(Item::title).toList());
        assertFalse(reopened.readPet().visible());
    }

    @Test
    void preservesPersonalCalendarItemsAcrossSchoolRefreshAndRestrictsEditsToLocalItems() throws Exception {
        Path file = temp.resolve("schedules.db");
        var store = new AcademicStore(file);
        var course = new Course("course", "과목", null, null, null, null, null, "");
        var due = EntryForms.scheduleTime("2026-12-14", "14:30");
        assertThrows(IllegalArgumentException.class, () -> EntryForms.scheduleTime("2026-02-30", "14:30"));
        assertThrows(IllegalArgumentException.class, () -> EntryForms.scheduleTime("2026-12-14", "24:00"));
        var official = new Item("eclass-exam", course.id(), Kind.EXAM, "학교 시험", due, State.UNKNOWN,
                null, null, "", "", due);
        var download = new SchoolSync.Download(List.of(course), List.of(official), List.of(), List.of(), Map.of(), Map.of());
        store.importSchool(download, "account");
        var personal = new Item(java.util.UUID.randomUUID().toString(), course.id(), Kind.EXAM, "기말고사", due,
                State.UNKNOWN, null, null, "강의실 확인", "", due);
        assertThrows(IllegalArgumentException.class, () -> store.savePersonalSchedule(official, "account"));
        assertThrows(IllegalStateException.class, () -> store.savePersonalSchedule(personal, "other-account"));
        store.savePersonalSchedule(personal, "account");
        store.importSchool(download, "account");
        assertTrue(new AcademicStore(file).read().items().contains(personal));

        var edited = new Item(personal.id(), course.id(), Kind.EXAM, "기말고사", due.plusDays(1),
                State.UNKNOWN, null, null, "강의실 확인", "", due.plusMinutes(1));
        store.savePersonalSchedule(edited, "account");
        assertEquals(1, store.read().items().stream().filter(Item::isPersonalSchedule).count());
        assertTrue(store.read().items().contains(edited));
        assertThrows(IllegalArgumentException.class, () -> store.deletePersonalSchedule(official, "account"));
        store.deletePersonalSchedule(edited, "account");
        assertEquals(List.of(official), store.read().items());
    }

    @Test
    void restoresStructuredAssignmentStatisticsFromTheDatabase() throws Exception {
        var store = new AcademicStore(temp.resolve("stats.db"));
        var course = new Course("course", "과목", null, null, null, null, null, "");
        var stats = new AssignmentStats("0", "", "대상 인원 10명",
                List.of(new AssignmentStats.Metric("평균", "69.3")),
                List.of(new AssignmentStats.ScoreGroup("0", "1", "10%")));
        var item = new Item("eclass-report", course.id(), Kind.ASSIGNMENT, "과제", null, State.NOT_SUBMITTED,
                null, null, "안내", "", now(), stats, null, null);
        var latest = new SchoolSync.Download(List.of(course), List.of(item), List.of(), List.of(), Map.of(), Map.of());
        store.importSchool(latest, "account-key");
        Item saved = store.read().items().get(0);
        assertEquals(stats, saved.statistics());
        assertEquals(State.NOT_SUBMITTED, saved.state());
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            Theme.setup();
            var detail = ItemDetails.create(saved, course.name(), "");
            assertNull(findComponent(detail, javax.swing.JTabbedPane.class));
            assertNull(findComponent(detail, DataTable.class));
            var chart = findComponent(detail, ScoreDistributionChart.class);
            assertNotNull(chart);
            var body = findComponent(detail, javax.swing.JTextPane.class);
            assertNotNull(body);
            var scroll = javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, chart);
            assertNotNull(scroll);
            assertSame(scroll, javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, body));
            assertSame(scroll, findComponent(detail, javax.swing.JScrollPane.class));
            assertNull(findComponent(((javax.swing.JScrollPane) scroll).getViewport(), javax.swing.JScrollPane.class));
            var readingArea = scroll.getParent();
            var columns = (java.awt.BorderLayout) readingArea.getLayout();
            var sidebar = (java.awt.Container) columns.getLayoutComponent(java.awt.BorderLayout.EAST);
            assertNotNull(sidebar);
            assertEquals(course.name(), findComponent(sidebar, javax.swing.JTextArea.class).getText());
            chart.setSize(chart.getPreferredSize());
            var mouse = new java.awt.event.MouseEvent(chart, java.awt.event.MouseEvent.MOUSE_MOVED,
                    0, 0, chart.getWidth() / 2, 90, 0, false);
            assertEquals("0점 · 1명 · 분포율 10%", chart.getToolTipText(mouse));
            var image = new BufferedImage(chart.getWidth(), chart.getHeight(), BufferedImage.TYPE_INT_RGB);
            var graphics = image.createGraphics();
            try { chart.paint(graphics); } finally { graphics.dispose(); }
            assertEquals(ScoreDistributionChart.BAR.getRGB(), image.getRGB(chart.getWidth() / 2, 90));
            chart.dispatchEvent(mouse);
            var hovering = image.createGraphics();
            try { chart.paint(hovering); } finally { hovering.dispose(); }
            assertEquals(Theme.BLUE.getRGB(), image.getRGB(chart.getWidth() / 2, 90));
        });
    }

    @Test
    void buttonBordersStayStableDuringMouseAndProgrammaticFocus() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            Theme.setup();
            var root = new javax.swing.JRootPane();
            for (var variant : Theme.ButtonVariant.values()) {
                var button = Theme.button("시험", null, variant, null);
                root.getContentPane().add(button);
                root.setDefaultButton(button);
                button.setSize(100, 36);
                int[] resting = buttonColors(button, false);
                int[] hovered = buttonColors(button, true);
                assertNotEquals(resting[1], hovered[1], variant.name());
                if (variant == Theme.ButtonVariant.OUTLINE) {
                    assertEquals(resting[0], hovered[0]);
                    assertNotEquals(hovered[0], hovered[1]);
                } else {
                    assertEquals(hovered[1], hovered[0], variant.name());
                }
                assertKeyboardFocusKeepsBorder(button);
                root.getContentPane().remove(button);
            }
            var toggle = Theme.toggle("전체", null, true);
            Theme.toggleStyle(toggle, Theme.SURFACE, true);
            toggle.setSize(100, 36);
            assertKeyboardFocusKeepsBorder(toggle);
        });
    }

    /** 마우스 클릭, 키보드 이동, 팝업에서 돌아오는 포커스를 각각 재현해 경계 픽셀을 비교한다. */
    private static void assertKeyboardFocusKeepsBorder(AbstractButton button) {
        button.getModel().setRollover(false);
        int restingEdge = buttonEdge(button);
        int restingMark = buttonFocusMark(button);
        button.putClientProperty(FlatClientProperties.COMPONENT_FOCUS_OWNER, (Predicate<JComponent>) component -> true);
        grantButtonFocus(button, FocusEvent.Cause.UNKNOWN);
        assertEquals(restingEdge, buttonEdge(button), "Programmatic focus");
        assertEquals(restingMark, buttonFocusMark(button));

        grantButtonFocus(button, FocusEvent.Cause.TRAVERSAL_FORWARD);
        assertEquals(restingMark, buttonFocusMark(button), "Swing can traverse automatically without a Tab key");
        tabKey(button);
        grantButtonFocus(button, FocusEvent.Cause.TRAVERSAL_FORWARD);
        assertEquals(restingEdge, buttonEdge(button), "Keyboard focus keeps the border");
        assertNotEquals(restingMark, buttonFocusMark(button), "Keyboard focus is visible");
        grantButtonFocus(button, FocusEvent.Cause.ACTIVATION);
        assertEquals(restingEdge, buttonEdge(button), "Focus restored after closing a dialog");
        assertEquals(restingMark, buttonFocusMark(button), "Window activation does not keep the keyboard mark");

        grantButtonFocus(button, FocusEvent.Cause.TRAVERSAL_FORWARD);
        button.dispatchEvent(new MouseEvent(button, MouseEvent.MOUSE_PRESSED,
                0, InputEvent.BUTTON1_DOWN_MASK, 50, 18, 1, false, MouseEvent.BUTTON1));
        assertFalse(Theme.keyboardNavigation(), "Mouse press ends keyboard navigation throughout the window");
        button.dispatchEvent(new MouseEvent(button, MouseEvent.MOUSE_RELEASED,
                0, 0, 50, 18, 1, false, MouseEvent.BUTTON1));
        assertEquals(restingEdge, buttonEdge(button), "After click");

        grantButtonFocus(button, FocusEvent.Cause.TRAVERSAL_BACKWARD);
        assertEquals(restingMark, buttonFocusMark(button), "Automatic traversal after a click");
        tabKey(button);
        grantButtonFocus(button, FocusEvent.Cause.TRAVERSAL_BACKWARD);
        assertEquals(restingEdge, buttonEdge(button), "Keyboard focus after click");
        assertNotEquals(restingMark, buttonFocusMark(button));
        button.dispatchEvent(new MouseEvent(button, MouseEvent.MOUSE_PRESSED, 0,
                InputEvent.BUTTON1_DOWN_MASK, 50, 18, 1, false, MouseEvent.BUTTON1));
    }

    private static void tabKey(javax.swing.AbstractButton button) {
        var tab = new java.awt.event.KeyEvent(button, java.awt.event.KeyEvent.KEY_PRESSED, 1L, 0,
                java.awt.event.KeyEvent.VK_TAB, '\t');
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().dispatchEvent(tab);
    }

    private static void grantButtonFocus(AbstractButton button, FocusEvent.Cause cause) {
        var event = new FocusEvent(button, FocusEvent.FOCUS_GAINED, false, null, cause);
        for (var listener : button.getFocusListeners()) listener.focusGained(event);
    }

    private static int[] buttonColors(JButton button, boolean hovered) {
        button.getModel().setRollover(hovered);
        var image = paintButton(button);
        int fillStart = (int) Math.ceil(FlatUIUtils.getBorderFocusWidth(button) * BUTTON_RENDER_SCALE);
        return new int[]{image.getRGB(fillStart + 1, 18 * BUTTON_RENDER_SCALE),
                image.getRGB(10 * BUTTON_RENDER_SCALE, 18 * BUTTON_RENDER_SCALE)};
    }

    private static int buttonEdge(AbstractButton button) {
        return paintButton(button).getRGB(0, 18 * BUTTON_RENDER_SCALE);
    }

    private static int buttonFocusMark(AbstractButton button) {
        return paintButton(button).getRGB(button.getWidth() / 2 * BUTTON_RENDER_SCALE,
                (button.getHeight() - 5) * BUTTON_RENDER_SCALE);
    }

    private static BufferedImage paintButton(AbstractButton button) {
        var image = new BufferedImage(button.getWidth() * BUTTON_RENDER_SCALE,
                button.getHeight() * BUTTON_RENDER_SCALE, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(Theme.SURFACE);
            graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
            graphics.scale(BUTTON_RENDER_SCALE, BUTTON_RENDER_SCALE);
            button.paint(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    @Test
    void keepsTableStructureAcrossNoticeListRefreshAndRendersCellTextSafely() throws Exception {
        var store = new AcademicStore(temp.resolve("tables.db"));
        var course = new Course("course", "과목", null, null, null, null, null, "");
        var post = new Item("eclass-notice", course.id(), Kind.NOTICE, "공지", null, State.UNKNOWN,
                null, null, "", "", now());
        var list = new SchoolSync.Download(List.of(course), List.of(post), List.of(), List.of(), Map.of(), Map.of());
        var body = new PostBody(List.of(new PostBody.Block("표 앞 안내", null), new PostBody.Block(null,
                new PostBody.Table("", List.of(List.of(new PostBody.Cell("구분", 1, 2, true),
                                new PostBody.Cell("결과", 2, 1, true)),
                        List.of(new PostBody.Cell("<img src='https://example.com/image.png'>", 1, 1, false),
                                new PostBody.Cell("", 1, 1, false))))), new PostBody.Block("표 뒤 안내", null)));
        store.importSchool(list, "account-key");
        store.saveSchoolDetail(withDetail(post, "표 앞 안내와 결과", body), "account-key");
        store.importSchool(list, "account-key");
        Item saved = store.read().items().get(0);
        assertEquals(body, saved.formattedBody());
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            Theme.setup();
            var panel = ItemDetails.create(saved, course.name(), "");
            var reader = findComponent(panel, javax.swing.JEditorPane.class);
            assertNotNull(reader);
            var scroll = findComponent(panel, javax.swing.JScrollPane.class);
            assertNotNull(scroll);
            assertSame(scroll, javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, reader));
            assertFalse(scroll.getViewport().getView() instanceof javax.swing.JEditorPane);
            String rendered = reader.getText();
            assertTrue(rendered.contains("rowspan=\"2\""));
            assertTrue(rendered.contains("colspan=\"2\""));
            assertTrue(rendered.contains("&lt;img"));
            assertFalse(rendered.contains("<img"));
            var document = reader.getDocument();
            String visible = assertDoesNotThrow(() -> document.getText(0, document.getLength()));
            assertTrue(visible.indexOf("표 앞 안내") >= 0 && visible.indexOf("표 앞 안내") < visible.indexOf("구분"));
            assertTrue(visible.indexOf("표 뒤 안내") > visible.indexOf("결과"));
        });
    }

    private static <T extends java.awt.Component> T findComponent(java.awt.Container parent, Class<T> type) {
        for (var component : parent.getComponents()) {
            if (type.isInstance(component)) return type.cast(component);
            if (component instanceof java.awt.Container container) {
                T found = findComponent(container, type);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test
    void calculatesByPeriodAndWaitsForMissingRules() {
        Course course = new Course("course", "과목", 45, new BigDecimal("20"), new BigDecimal("2"), null, null, "");
        var absence = new AttendanceTotals(0, 0, 0, 1);
        assertEquals(11, summarize(course, absence).untilF());
        assertEquals(new BigDecimal("18"), summarize(course, absence).score());
        assertNull(summarize(course, new AttendanceTotals(0, 1, 0, 1)).score());
        assertNull(summarize(course, new AttendanceTotals(0, 0, 0, 0)).score());
        Course exact = new Course("exact", "과목", 4, null, null, null, null, "");
        assertEquals(0, summarize(exact, absence).untilF());
    }

    @Test
    void usesTheSameConvertedAbsencesForDisplayAndFailingGradeThreshold() {
        var course = new Course("course", "과목", 45, new BigDecimal("20"), new BigDecimal("2"),
                new BigDecimal("0.5"), BigDecimal.ONE, "");
        assertEquals(8, summarize(course, new AttendanceTotals(30, 2, 0, 4)).untilF());
        assertEquals(7, summarize(course, new AttendanceTotals(30, 3, 0, 4)).untilF());
        assertEquals(7, summarize(course, new AttendanceTotals(30, 5, 0, 4)).untilF());
        var mixed = summarize(course, new AttendanceTotals(30, 5, 1, 4));
        assertEquals(6, mixed.absencesForF());
        assertEquals(6, mixed.untilF());
        assertEquals(new BigDecimal("8.5"), mixed.score());
        assertEquals(0, summarize(course, new AttendanceTotals(30, 1, 2, 11)).untilF());
    }

    @Test
    void readsSchoolDateSubmissionAndPlanSeparately() {
        assertEquals(LocalDateTime.of(2026, 12, 7, 23, 59),
                SchoolBoards.lastDateTime("2026.12.01 오전 12:00 ~ 2026.12.07 오후 11:59"));
        assertEquals(LocalDateTime.of(2026, 12, 7, 0, 0), SchoolBoards.lastDateTime("2026.12.07 오전 12:00"));
        assertEquals(State.SUBMITTED, SchoolBoards.parseSubmissionState("제출"));
        assertEquals(State.NOT_SUBMITTED, SchoolBoards.parseSubmissionState("미제출"));
        assertEquals(State.UNKNOWN, SchoolBoards.parseSubmissionState("진행중"));
        assertEquals(new BigDecimal("6"), SchoolSync.points("수시(10%), 출석(6%), 발표(10%)"));
        assertEquals(new BigDecimal("0.5"), SchoolSync.perPeriodDeduction("결석 1교시당 0.5점 감점", Mark.ABSENT));
        assertNull(SchoolSync.perPeriodDeduction("결석 1회당 0.5점 감점", Mark.ABSENT));
        assertEquals("출석 2 · 지각 1 · 결석 0", SchoolSync.onlineCounts("출석(\n2\n) 지각(1) 결석(0)"));
        assertEquals(2, SchoolSync.populatedWeeks(List.of(List.of("주차", "강의범위 및 내용"),
                List.of("제 1주", "학습목표 : 오리엔테이션"), List.of("제 2주", "학습목표 : 시험"),
                List.of("제 3주", "주요학습내용 :\u00a0\n학습목표 :\n수업운영방법 :\n학습준비사항 :\n교재,참고도서 :\u00a0"))));
    }

    @Test
    void readsPortalPublicationTimesIncludingShortDatesAndSeconds() {
        assertEquals(LocalDateTime.of(2026, 11, 17, 11, 28), SchoolBoards.parsePostedAt("11.17 오전 11:28", 2026));
        assertEquals(LocalDateTime.of(2025, 12, 11, 16, 13, 43),
                SchoolBoards.parsePostedAt("2025.12.11 오후 4:13:43", 2026));
        assertNull(SchoolBoards.parsePostedAt("11.31 오후 4:13", 2026));
        assertNull(SchoolBoards.parsePostedAt("12.01 오후 1:00 ~ 12.08 오후 11:59", 2026));
    }

    @Test
    void sortsAllNoticesByPostedTimeAndFiltersEachTabByCourse() throws Exception {
        var store = new AcademicStore(temp.resolve("posted.db"));
        var first = new Course("first", "첫 과목", null, null, null, null, null, "");
        var second = new Course("second", "둘째 과목", null, null, null, null, null, "");
        var current = LocalDateTime.of(2026, 11, 27, 12, 0);
        var old = new Item("old", first.id(), Kind.ASSIGNMENT, "마감이 가까운 과제", current.plusHours(3),
                State.UNKNOWN, null, null, "", "", current, null, null, current.minusDays(2));
        var recent = new Item("recent", second.id(), Kind.NOTICE, "방금 게시한 공지", null,
                State.UNKNOWN, null, null, "", "", current, null, null, current.minusMinutes(5));
        var unknown = new Item("unknown", first.id(), Kind.EXAM, "게시 시간이 없는 시험", current.plusDays(4),
                State.UNKNOWN, null, null, "", "", current.plusMinutes(1));
        store.importSchool(new SchoolSync.Download(List.of(first, second), List.of(old, recent, unknown), List.of(),
                List.of(), Map.of(), Map.of()), "account-key");
        var withoutDate = new Item(recent.id(), recent.courseId(), recent.kind(), recent.title(), recent.due(),
                recent.state(), null, null, "", "", current.plusMinutes(2));
        store.importSchool(new SchoolSync.Download(List.of(), List.of(withoutDate), List.of(), List.of(), Map.of(), Map.of()),
                "account-key");
        var items = store.read().items();
        assertEquals(recent.postedAt(), items.stream().filter(item -> item.id().equals(recent.id())).findFirst().orElseThrow().postedAt());
        assertEquals(List.of("recent", "old", "unknown"),
                Dashboard.visibleNotices(items, null, DeadlineScope.ALL, current).stream().map(Item::id).toList());
        assertEquals(List.of(old, unknown), Dashboard.visibleNotices(items, first.id(), DeadlineScope.ALL, current));
        assertEquals(List.of(old), Dashboard.visibleNotices(items, first.id(), DeadlineScope.THIS_WEEK, current));
        assertTrue(Dashboard.visibleNotices(items, second.id(), DeadlineScope.UPCOMING, current).isEmpty());
    }

    @Test
    void keepsPublicationTiesInTheSameOrderAfterReadingDetails() {
        var posted = LocalDateTime.of(2026, 11, 27, 12, 0);
        var a = new Item("a", "course", Kind.NOTICE, "공지 가", null, State.UNKNOWN,
                null, null, "", "", posted, null, null, posted);
        var b = new Item("b", "course", Kind.NOTICE, "공지 나", null, State.UNKNOWN,
                null, null, "", "", posted, null, null, posted);
        assertEquals(List.of("a", "b"), Dashboard.visibleNotices(List.of(b, withDetail(a, "가져온 본문", null)),
                null, DeadlineScope.ALL, posted).stream().map(Item::id).toList());
    }

    @Test
    void keepsLatestAssignmentAndSubmissionAcrossRepeatedSyncs() throws Exception {
        var store = new AcademicStore(temp.resolve("academic.db"));
        var course = new Course("course", "과목", 45, null, null, null, null, "");
        LocalDateTime submitted = LocalDateTime.of(2026, 11, 26, 12, 0);
        Item original = new Item("item", course.id(), Kind.ASSIGNMENT, "과제", submitted.plusDays(3),
                State.UNKNOWN, submitted, null, "초기 안내", "", submitted);
        Item updated = new Item("item", course.id(), Kind.ASSIGNMENT, "과제", submitted.plusDays(4),
                State.UNKNOWN, submitted, null, "수정 안내", "", submitted.plusHours(1));

        var before = new SchoolSync.Download(List.of(course), List.of(original), List.of(), List.of(), Map.of(), Map.of());
        var after = new SchoolSync.Download(List.of(course), List.of(updated), List.of(), List.of(), Map.of(), Map.of());
        store.importSchool(before, "account-key");
        store.importSchool(after, "account-key");
        store.importSchool(after, "account-key");
        store.setPetLocation(12, 17);
        var persisted = new AcademicStore(temp.resolve("academic.db")).read();
        assertEquals(State.SUBMITTED, persisted.items().get(0).displayState());
        assertEquals(List.of(updated), persisted.items());
        assertEquals(12, persisted.pet().x());
    }

    @Test
    /** 과제 목록의 새 제출 상태를 반영하면서 이미 받은 본문을 유지하는지 확인한다. */
    void calendarSummaryUpdatesSubmissionWithoutErasingTheOpenedAssignment() throws Exception {
        var store = new AcademicStore(temp.resolve("assignment-detail.db"));
        var due = LocalDateTime.of(2026, 12, 7, 23, 59);
        var course = new Course("course", "과목", null, null, null, null, null, "");
        var stats = new AssignmentStats("10", "", "", List.of(), List.of());
        var full = new Item("eclass-report", course.id(), Kind.ASSIGNMENT, "과제", due, State.SUBMITTED,
                due.minusDays(3), null, "본문", "", due, stats, null, null);
        store.importSchool(new SchoolSync.Download(List.of(course), List.of(), List.of(), List.of(), Map.of(), Map.of()), "account");
        store.saveSchoolDetail(full, "account");
        var summary = new Item(full.id(), course.id(), Kind.ASSIGNMENT, "수정된 과제", due.plusDays(1),
                State.NOT_SUBMITTED, null, null, "", "", due);
        store.importSchool(new SchoolSync.Download(List.of(course), List.of(summary), List.of(), List.of(), Map.of(), Map.of()), "account");
        var latest = store.latestItem(summary.id());
        assertEquals(full.detail(), latest.detail());
        assertEquals(stats, latest.statistics());
        assertEquals(summary.title(), latest.title());
        assertEquals(summary.due(), latest.due());
        assertEquals(State.NOT_SUBMITTED, latest.displayState());
        assertNull(latest.submittedAt());
        store.saveSchoolDetail(withDetail(summary, "새 본문", null), "account");
        assertNull(store.latestItem(summary.id()).statistics());
    }

    @Test
    void replacesOnlyTheLegacyVideoKeyWhenAWeekContainsTwoVideos() throws Exception {
        var store = new AcademicStore(temp.resolve("old-video-key.db"));
        var course = new Course("course", "과목", null, null, null, null, null, "");
        var due = LocalDateTime.of(2026, 12, 1, 10, 0);
        Item legacy = new Item("eclass-week-seq", course.id(), Kind.VIDEO, "파트 2", due, State.WATCHED,
                null, 100, "", "", due);
        Item other = new Item("eclass-other-week", course.id(), Kind.VIDEO, "다음 주", due, State.NOT_WATCHED,
                null, 0, "", "", due);
        store.importSchool(new SchoolSync.Download(List.of(course), List.of(legacy, other), List.of(), List.of(),
                Map.of(), Map.of()), "account");
        Item partOne = new Item("eclass-content-one", course.id(), Kind.VIDEO, "파트 1", due, State.WATCHING,
                null, 25, "", "", due);
        Item partTwo = new Item("eclass-content-two", course.id(), Kind.VIDEO, "파트 2", due, State.WATCHED,
                null, 100, "", "", due);
        var download = new SchoolSync.Download(List.of(course), List.of(partOne, partTwo), List.of(), List.of(),
                Map.of(), Map.of(), java.util.Set.of(legacy.id()), false, false, java.util.Set.of());
        store.importSchool(download, "account");
        store.importSchool(download, "account");
        assertEquals(java.util.Set.of(partOne, partTwo, other), java.util.Set.copyOf(store.read().items()));
    }

    @Test
    void aDetailUpdateProducesTheSameOrderedItemsAsReadingTheDatabase() throws Exception {
        var store = new AcademicStore(temp.resolve("detail-update.db"));
        var course = new Course("course", "과목", null, null, null, null, null, "");
        var date = LocalDateTime.of(2026, 12, 8, 0, 0);
        Item first = new Item("first", course.id(), Kind.EXAM, "시험", date, State.UNKNOWN, null, null, "", "", date);
        Item other = new Item("other", course.id(), Kind.EXAM, "다른 시험", date.plusDays(1), State.UNKNOWN, null, null, "", "", date);
        store.importSchool(new SchoolSync.Download(List.of(course), List.of(first, other), List.of(), List.of(), Map.of(), Map.of()), "account");
        var snapshot = store.read();
        Item later = new Item(first.id(), course.id(), Kind.EXAM, first.title(), date.plusDays(2), State.UNKNOWN, null, null, "안내", "", date);
        var updated = snapshot.withUpdatedItem(store.saveSchoolDetail(later, "account"));
        assertEquals(store.read().items(), updated.items());
        assertSame(snapshot.weekly(), updated.weekly());
        assertSame(snapshot.pet(), updated.pet());
    }

    @Test
    void refreshesCurrentVideoDeadlineAndProgress() throws Exception {
        var store = new AcademicStore(temp.resolve("video.db"));
        var course = new Course("course", "과목", null, null, null, null, null, "");
        var oldDue = LocalDateTime.of(2026, 12, 7, 23, 59);
        var old = new Item("eclass-video", course.id(), Kind.VIDEO, "이전 제목", oldDue,
                State.NOT_WATCHED, null, 0, "", "", oldDue);
        var current = new Item(old.id(), course.id(), Kind.VIDEO, "현재 제목", oldDue.plusDays(1),
                State.WATCHING, null, 35, "", "", oldDue.plusMinutes(1));
        for (Item video : List.of(old, current)) {
            store.importSchool(new SchoolSync.Download(List.of(course), List.of(video), List.of(), List.of(), Map.of(), Map.of()),
                    "account-key");
        }
        var saved = store.read();
        assertEquals(List.of(current), saved.items());
    }

    @Test
    void keepsLatestNoticeBodyDuringListRefresh() throws Exception {
        var store = new AcademicStore(temp.resolve("notices.db"));
        var course = new Course("course", "과목", null, null, null, null, null, "");
        Item summary = new Item("notice", course.id(), Kind.NOTICE, "공지", null, State.UNKNOWN,
                null, null, "", "", now());
        var list = new SchoolSync.Download(List.of(course), List.of(summary), List.of(), List.of(), Map.of(), Map.of());
        store.importSchool(list, "account-key");
        store.saveSchoolDetail(withDetail(summary, "첫 본문", null), "account-key");
        store.importSchool(list, "account-key");
        assertEquals("첫 본문", store.read().items().get(0).detail());

        store.saveSchoolDetail(withDetail(summary, "수정된 본문", null), "account-key");
        store.importSchool(list, "account-key");
        var saved = store.read();
        assertEquals("수정된 본문", saved.items().get(0).detail());
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            Theme.setup();
            var detail = ItemDetails.create(saved.items().get(0), course.name(), "");
            assertNull(findComponent(detail, javax.swing.JTabbedPane.class));
            assertEquals("수정된 본문", findComponent(detail, javax.swing.JTextPane.class).getText());
        });
    }

    @Test
    void retainsCachedRulesAndKeepsSchoolAccountsSeparate() throws Exception {
        var store = new AcademicStore(temp.resolve("school.db"));
        var course = new Course("school-course", "과목", 45, null, new BigDecimal("1.5"), null, null, "https://example.test/plan");
        store.importSchool(new SchoolSync.Download(List.of(course), List.of(), List.of(), List.of(),
                Map.of(), Map.of()), "account-key");
        var imported = new Course(course.id(), "새 과목 이름", null, new BigDecimal("6"), null, null, null, "\t ");
        var official = new AttendanceTotals(29, 1, 0, 8);
        var lesson = new campuspet.school.ElectronicAttendance.Lesson(10, 2,
                LocalDate.of(2026, 11, 10), "09:00-09:50", "출석");
        var download = new SchoolSync.Download(List.of(imported), List.of(), List.of(), List.of(),
                Map.of(course.id(), official), Map.of(course.id(), List.of(lesson)));
        store.importSchool(download, "account-key");
        var saved = store.read().courses().get(0);
        assertEquals(45, saved.totalPeriods());
        assertEquals(new BigDecimal("6"), saved.points());
        assertEquals(new BigDecimal("1.5"), saved.absenceDeduction());
        assertEquals(imported.name(), saved.name());
        assertEquals(course.syllabusUrl(), saved.syllabusUrl());
        assertEquals(official, store.read().electronic().get(course.id()));
        assertEquals(List.of(lesson), store.read().weekly().get(course.id()));
        store.importSchool(new SchoolSync.Download(List.of(imported), List.of(), List.of(), List.of(),
                Map.of(), Map.of()), "account-key");
        assertEquals(List.of(lesson), store.read().weekly().get(course.id()));
        assertEquals(4, summarize(saved, official).untilF());
        assertThrows(IllegalStateException.class, () -> store.importSchool(download, "another-account"));
    }

    @Test
    void filtersNoticeDeadlinesAtTheCurrentTimeAndWeekBoundary() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 27, 12, 0);
        Item past = deadline(now.minusMinutes(1));
        Item sunday = deadline(LocalDateTime.of(2026, 11, 29, 23, 59));
        Item monday = deadline(LocalDateTime.of(2026, 11, 30, 0, 0));
        assertFalse(DeadlineScope.THIS_WEEK.includes(past, now));
        assertTrue(DeadlineScope.THIS_WEEK.includes(sunday, now));
        assertFalse(DeadlineScope.THIS_WEEK.includes(monday, now));
        assertTrue(DeadlineScope.UPCOMING.includes(monday, now));
        assertFalse(DeadlineScope.UPCOMING.includes(deadline(null), now));
        assertTrue(DeadlineScope.ALL.includes(deadline(null), now));
    }

    private Item deadline(LocalDateTime due) {
        return new Item("due", "course", Kind.ASSIGNMENT, "일정", due, State.UNKNOWN, null, null, "", "", now());
    }

    private static Item withDetail(Item item, String body, PostBody format) {
        return new Item(item.id(), item.courseId(), item.kind(), item.title(), item.due(), item.state(), item.submittedAt(),
                item.progress(), body, item.url(), item.updatedAt(), item.statistics(), format, item.postedAt(), item.exam(), item.noticeExam());
    }

    @Test
    void preservesPngTransparencyAndRestoresPetSizeFromAnExistingDatabase() throws Exception {
        Path photo = temp.resolve("pet.png");
        var image = new BufferedImage(600, 300, BufferedImage.TYPE_INT_ARGB);
        var brush = image.createGraphics();
        brush.setColor(java.awt.Color.BLUE);
        brush.fillRect(0, 0, 200, 100);
        brush.dispose();
        ImageIO.write(image, "png", photo.toFile());
        BufferedImage thumbnail = CampusPet.readPhoto(photo);
        assertEquals(256, thumbnail.getWidth());
        assertEquals(128, thumbnail.getHeight());
        var display = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        var pen = display.createGraphics();
        PetWindow.drawAvatar(pen, thumbnail, 0, 0, 128);
        pen.dispose();
        assertEquals(java.awt.Color.BLUE.getRGB(), display.getRGB(0, 32));
        assertEquals(0, display.getRGB(127, 95));

        Path file = temp.resolve("pet.db");
        try (var database = java.sql.DriverManager.getConnection("jdbc:sqlite:" + file);
             var sql = database.createStatement()) {
            sql.executeUpdate("CREATE TABLE preferences (id INTEGER PRIMARY KEY, pet_image BLOB, pet_x INTEGER, pet_y INTEGER)");
            sql.executeUpdate("INSERT INTO preferences (id, pet_x, pet_y) VALUES (1, 100, 200)");
        }
        try (var output = new java.io.ByteArrayOutputStream()) {
            ImageIO.write(thumbnail, "png", output);
            var store = new AcademicStore(file);
            assertEquals(PetWindow.DEFAULT_SIZE, store.read().pet().size());
            assertTrue(store.read().pet().visible());
            assertEquals(100, store.read().pet().x());
            store.setPetImage(output.toByteArray());
            store.setPetSize(160, -20, 500);
            store.setPetVisible(false);
            AcademicStore.Pet pet = new AcademicStore(file).read().pet();
            assertArrayEquals(output.toByteArray(), pet.image());
            assertEquals(-20, pet.x());
            assertEquals(500, pet.y());
            assertEquals(160, pet.size());
            assertFalse(pet.visible());
        }
    }

    @Test
    void changingPetSizeKeepsTheSamePixelCenter() {
        var initial = new Rectangle(50, 100, 82, 82);
        Point larger = PetWindow.centeredLocation(initial, 199);
        assertEquals(new Point(-8, 42), larger);
        assertEquals(initial.getLocation(), PetWindow.centeredLocation(new Rectangle(larger.x, larger.y, 199, 199), 82));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    /** DPAPI로 연결을 복원할 수 있고, 로그아웃에 쓰는 삭제가 이전 형식의 파일까지 지우는지 확인한다. */
    void restoresEncryptedSchoolSessionAndRemovesSavedLoginOnLogout() throws Exception {
        Path database = temp.resolve("test.db");
        var login = new SavedSchoolLogin(database);
        var session = new SavedSchoolLogin.Session("a".repeat(64), "{\"cookies\":[{\"value\":\"test-cookie\"}]}");
        Path legacyCredentials = temp.resolve("test.db.login");
        assertFalse(login.hasSession());
        login.saveSession(session);
        assertFalse(Files.exists(legacyCredentials));
        Files.writeString(legacyCredentials, "old credential file");
        var restarted = new SavedSchoolLogin(database);
        assertEquals(session, restarted.loadSession());
        assertFalse(Files.readString(temp.resolve("test.db.session"), StandardCharsets.ISO_8859_1).contains("test-cookie"));
        restarted.clear();
        assertFalse(restarted.hasSession());
        assertFalse(Files.exists(legacyCredentials));
    }
}
