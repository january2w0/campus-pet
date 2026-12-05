package campuspet;

import campuspet.school.SchoolBrowser;
import com.microsoft.playwright.Route;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.regex.Pattern;

import static campuspet.AcademicData.*;
import static org.junit.jupiter.api.Assertions.*;

/** 학교 응답을 재현해 로그인 복원과 게시판·영상 해석을 검증한다. */
@EnabledOnOs(OS.WINDOWS)
class SchoolIntegrationTest {
    @TempDir Path temp;

    /** 서버 오류와 타임아웃, 요청 제한을 실제 로그인 화면으로의 이동과 구분하는지 확인한다. */
    @Test
    void distinguishesSchoolErrorsFromAnExplicitLoginRequest() {
        try (var browser = new SchoolBrowser(null)) {
            var page = browser.page;
            String login = "https://ksc.tukorea.ac.kr/sso/login_stand.jsp";
            var response = new AtomicInteger(503);
            page.route(SchoolBrowser.ECLASS + "/**", route -> {
                var data = new Route.FulfillOptions().setContentType("text/html");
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
            page.route(login, route -> route.fulfill(new Route.FulfillOptions()
                    .setContentType("text/html").setBody("<input id='internalId'><input id='internalPw' type='password'>")));

            var unavailable = assertThrows(SchoolBrowser.ClassHomeUnavailable.class, browser::openClassHome);
            assertTrue(unavailable.getMessage().contains("503"));
            page.navigate("about:blank");
            response.set(429);
            assertThrows(SchoolBrowser.RequestLimited.class, browser::openClassHome);
            page.navigate("about:blank");
            response.set(302);
            assertThrows(SchoolBrowser.SessionExpired.class, browser::openClassHome);
            page.navigate("about:blank");
            response.set(0);
            assertThrows(SchoolBrowser.ClassHomeUnavailable.class, browser::openClassHome);
        }
    }

    /** 시험·공지 첫 페이지 동시 조회는 같은 과목에서만 사용하고, 페이지가 더 있으면 일반 조회로 돌아간다. */
    @Test
    void calendarBoardShortcutRespectsCoursePaginationAndSchoolLimits() {
        try (var browser = new SchoolBrowser(null)) {
            var page = browser.page;
            String origin = "https://example.invalid";
            String form = "ky=course-a&ud=student&start=&display=1&SCH_VALUE=";
            String emptyTable = "<table class='bbslist'><tbody><tr><td>자료가 없습니다</td></tr></tbody></table>";
            var noticeRequests = new AtomicInteger();
            page.route(origin + "/**", route -> {
                String path = URI.create(route.request().url()).getPath();
                var response = new Route.FulfillOptions().setContentType("text/html; charset=utf-8");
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
            assertEquals(Set.of(Kind.EXAM), boards.keySet());
            assertTrue(boards.get(Kind.EXAM).isEmpty());
            assertThrows(SchoolBrowser.RequestLimited.class,
                    () -> SchoolBoards.prefetchCalendarBoards(page, "course-a", form));
        }
    }

    @Test
    void recognizesAnEmptyEnrollmentListAndRejectsUnrecognizedCourseRows() {
        try (var browser = new SchoolBrowser(null)) {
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
    void distinguishesAnUnstyledPostTitleFromAnIncompleteBoard() {
        try (var browser = new SchoolBrowser(null)) {
            var page = browser.page;
            var body = new AtomicReference<>("""
                    <main id="contents"><table class="bbslist"><tbody><tr><td><a class="site-link">
                    <div>기말시험 안내</div><div class="subjt_bottom">작성자와 조회수</div>
                    </a></td></tr></tbody></table></main>
                    """);
            page.route("https://example.invalid/**", route -> route.fulfill(new Route.FulfillOptions()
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
    void readsEveryPublishedVideoWeekBeforeReplacingTheCourseList() {
        try (var browser = new SchoolBrowser(null)) {
            var page = browser.page;
            String origin = SchoolBrowser.ECLASS;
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
            var failLastWeek = new AtomicBoolean();
            page.route(origin + "/ilos/st/course/**", route -> {
                var response = new Route.FulfillOptions().setContentType("text/html; charset=utf-8");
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
            var videos = new ArrayList<Item>();
            var completed = new HashSet<SchoolSync.Board>();
            var course = new SchoolSync.CourseEntry("java", "자바");
            String list = origin + "/ilos/st/course/online_list_form.acl";
            page.navigate(list);
            SchoolSync.readVideos(page, course, videos, new HashSet<>(), completed);
            assertEquals(List.of("4주차 · 완료 영상", "11주차 · 남은 영상", "13주차 · 남은 영상"),
                    videos.stream().map(Item::title).toList());
            assertEquals(List.of(100, 0, 0), videos.stream().map(Item::progress).toList());
            assertEquals(Set.of(new SchoolSync.Board("java", Kind.VIDEO)), completed);

            failLastWeek.set(true);
            completed.clear();
            videos.clear();
            page.navigate(list);
            assertThrows(IllegalArgumentException.class,
                    () -> SchoolSync.readVideos(page, course, videos, new HashSet<>(), completed));
            assertEquals(2, videos.size());
            assertTrue(completed.isEmpty());
        }
    }

    /** 코드 블록과 표가 섞인 본문에서 들여쓰기와 줄 구분을 유지하는지 확인한다. */
    @Test
    void keepsEditorLineBreaksAndIndentation() {
        try (var browser = new SchoolBrowser(null)) {
            var page = browser.page;
            page.route("https://example.invalid/**", route -> route.fulfill(new Route.FulfillOptions()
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

    /** DPAPI로 연결을 복원할 수 있고, 로그아웃에 쓰는 삭제가 이전 형식의 파일까지 지우는지 확인한다. */
    @Test
    void restoresEncryptedSchoolSessionAndRemovesSavedLoginOnLogout() throws Exception {
        Path database = temp.resolve("test.db");
        var login = new SavedSchoolLogin(database);
        var session = new SavedSchoolLogin.Session("a".repeat(64), "{\"cookies\":[{\"value\":\"test-cookie\"}]}");
        Path legacyCredentials = temp.resolve("test.db.login");
        assertFalse(login.hasSession());
        login.saveSession(session);
        char[] secret = "가짜-school-password".toCharArray();
        login.saveCredentials("student", secret);
        assertFalse(Files.exists(legacyCredentials));
        Files.writeString(legacyCredentials, "old credential file");
        var restarted = new SavedSchoolLogin(database);
        assertEquals(session, restarted.loadSession());
        assertFalse(Files.readString(temp.resolve("test.db.session"), StandardCharsets.ISO_8859_1).contains("test-cookie"));
        char[] restored;
        try (var credentials = restarted.loadCredentials()) {
            assertEquals("student", credentials.account());
            restored = credentials.secret();
            assertArrayEquals(secret, restored);
        }
        assertArrayEquals(new char[secret.length], restored);
        assertFalse(Files.readString(temp.resolve("test.db.remember"), StandardCharsets.ISO_8859_1).contains("school-password"));
        restarted.clearSession();
        assertFalse(restarted.hasSession());
        assertTrue(restarted.hasCredentials());
        restarted.clear();
        assertFalse(restarted.hasSession());
        assertFalse(restarted.hasCredentials());
        assertFalse(Files.exists(legacyCredentials));
    }

    @Test
    void reauthenticatesOnceOnExpiryAndPreservesSavedLoginOnServerError() throws Exception {
        var login = new SavedSchoolLogin(temp.resolve("restart.db"));
        var session = new SavedSchoolLogin.Session("a".repeat(64), "{\"cookies\":[],\"origins\":[]}");
        login.saveSession(session);
        login.saveCredentials("test-student", "test-password".toCharArray());
        var storedStatus = new AtomicInteger(200);
        var submissions = new AtomicInteger();
        Function<String, SchoolBrowser> factory = state -> {
            var browser = new SchoolBrowser(state);
            String portal = SchoolBrowser.PORTAL;
            String form = "https://ksc.tukorea.ac.kr/sso/login_stand.jsp";
            browser.page.route(Pattern.compile("^https://(?:portal|ksc|eclass)\\.tukorea\\.ac\\.kr/.*$"), route -> {
                String url = route.request().url();
                var response = new Route.FulfillOptions().setContentType("text/html");
                if (url.equals(form)) {
                    route.fulfill(response.setBody("""
                            <form method="post" action="%sportal/test">
                                <input id="internalId" name="id"><input id="internalPw" name="secret" type="password">
                                <button id="internalLogin">Login</button>
                            </form>
                            <input id="externalPw" type="password">
                            """.formatted(portal)));
                } else if (url.equals(portal + "portal/test")) {
                    assertEquals("id=test-student&secret=test-password", route.request().postData());
                    submissions.incrementAndGet();
                    route.fulfill(response.setBody("Portal"));
                } else if (url.equals(portal) || state != null && storedStatus.get() == 302 && url.endsWith("/sso/index.jsp")) {
                    route.fulfill(response.setBody("<script>location.replace('" + form + "')</script>"));
                } else if (state == null || storedStatus.get() == 200) {
                    route.fulfill(response.setBody("<a href='/ilos/lo/logout.acl'>Logout</a>"));
                } else {
                    route.fulfill(response.setStatus(storedStatus.get() == 503 ? 503 : 200).setBody("Unavailable"));
                }
            });
            return browser;
        };

        var cached = CampusPet.reconnectSavedSchool(login, factory);
        try (var browser = cached.browser()) {
            assertEquals(session.owner(), cached.owner());
            assertEquals(0, submissions.get());
        }

        storedStatus.set(503);
        assertThrows(SchoolBrowser.ClassHomeUnavailable.class,
                () -> CampusPet.reconnectSavedSchool(login, factory));
        assertEquals(0, submissions.get());
        assertTrue(login.hasCredentials());
        assertEquals(session, login.loadSession());

        storedStatus.set(302);
        var restored = CampusPet.reconnectSavedSchool(login, factory);
        try (var browser = restored.browser()) {
            assertNotEquals(session.owner(), restored.owner());
            assertEquals(1, submissions.get());
        }
    }
}
