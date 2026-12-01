package campuspet;

import campuspet.SchoolSync.Board;
import campuspet.SchoolSync.CourseEntry;
import campuspet.SchoolSync.CoursePage;
import campuspet.school.SchoolBrowser;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.WaitForSelectorState;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static campuspet.AcademicData.*;
import static campuspet.SchoolSync.courseReference;
import static campuspet.SchoolSync.openCourseMenuPage;
import static campuspet.SchoolSync.schoolItemId;
import static campuspet.SchoolSync.selectClassroom;
import static campuspet.SchoolSync.selectCourseFromHome;
import static campuspet.SchoolSync.waitForCoursePage;
import static campuspet.school.SchoolBrowser.ECLASS;
import static campuspet.school.SchoolBrowser.navigate;

/** e-Class 과제·시험·공지의 목록, 페이지 이동 및 원본 게시물 조회를 처리한다. */
final class SchoolBoards {
    private static final Pattern DETAIL_LINK = Pattern.compile(
            "pageMove\\(\\s*(['\"])(/ilos/st/course/(report|notice)_view_form\\.acl\\?[^'\"\\r\\n]+)\\1\\s*\\)");
    private static final Pattern EXAM_LINK = Pattern.compile(
            "\\blocation\\.href\\s*=\\s*(['\"])(/ilos/st/course/test_view_form\\.acl\\?exam_setup_seq=[0-9]+(?:&[^'\"\\r\\n]*)?)\\1");
    private static final Pattern DATE = Pattern.compile("(20\\d{2})[.\\-/](\\d{1,2})[.\\-/](\\d{1,2})\\s*(?:(오전|오후|AM|PM)\\s*)?(\\d{1,2}):(\\d{2})", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHORT_POSTED_DATE = Pattern.compile("^\\d{1,2}[.\\-/]\\d{1,2}\\s");
    private static final Pattern SECONDS = Pattern.compile(":\\d{2}:(\\d{2})$");
    record ListEntry(String title, String deadline, String submission, String action, String posted) {}

    private record BoardRows(String url, List<ListEntry> entries) {}

    private static String boardSection(Kind kind) {
        return switch (kind) {
            case ASSIGNMENT -> "report";
            case EXAM -> "test";
            case NOTICE -> "notice";
            case VIDEO -> throw new IllegalArgumentException("온라인 강의는 영상 플레이어에서 엽니다.");
        };
    }

    /** 저장한 주소가 유효하지 않으면 해당 과목 게시판에서 제목으로 글을 찾아 연다. */
    static void openOriginal(Page page, Item item) {
        String section = boardSection(item.kind());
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
        if (!openCourseMenuPage(page, section, listPath)) {
            throw new IllegalStateException("학교에서 이 과목의 게시물 목록을 열 수 없습니다.");
        }
        var entries = readBoardRows(page, null);
        if (entries == null) throw new IllegalStateException("학교 게시물 목록을 읽을 수 없습니다.");
        entries = readRemainingPages(page, entries, null);
        var matches = entries.stream().filter(entry -> entry.title().strip().equals(item.title())).distinct().toList();
        if (matches.isEmpty()) throw new IllegalStateException("학교 목록에서 이 게시물을 찾을 수 없습니다.");
        if (matches.size() > 1) throw new IllegalStateException("같은 제목의 게시물이 여러 개 있어 원본을 열 수 없습니다.");
        String fresh = detailUrl(matches.get(0).action(), item.kind());
        if (fresh != null) {
            navigate(page, fresh, listUrl);
        } else {
            var title = postRows(page).getByText(item.title(), new Locator.GetByTextOptions().setExact(true));
            if (title.count() == 0) {
                navigate(page, listUrl);
                readRemainingPages(page, readBoardRows(page, null), item.title());
            }
            title.click();
        }
        waitForCoursePage(page, detailPath);
        contents.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.ATTACHED));
    }

    /** 목록에서 마감과 상태를 읽고, 캘린더에 필요한 제출 시각과 시험 공지 일정만 추가로 확인한다. */
    static void readBoard(Page page, CourseEntry course, Kind kind, List<Item> activities,
                                 List<String> warnings, Set<Board> completeBoards, BiConsumer<String, Long> timing,
                          boolean checkNoticeExams, List<ListEntry> prefetched) {
        long start = System.nanoTime();
        BoardRows board = openBoardRows(page, kind, checkNoticeExams, prefetched);
        if (board == null) return;
        int warningsBefore = warnings.size();
        int year = today().getYear();
        timing.accept("  " + kind.label + " 목록 읽기", System.nanoTime() - start);
        Map<String, List<String>> datesByUrl = Map.of();
        if (kind == Kind.ASSIGNMENT) {
            long detailStart = System.nanoTime();
            datesByUrl = assignmentDates(page, board.entries());
            timing.accept("  과제 제출·게시 시각", System.nanoTime() - detailStart);
        }
        Set<String> noticeKeys = new HashSet<>();
        for (ListEntry entry : board.entries()) {
            String title = entry.title().strip();
            if (title.isEmpty()) throw new IllegalArgumentException("게시물 제목을 확인할 수 없습니다.");
            String link = detailUrl(entry.action(), kind);
            String key = link == null || kind == Kind.EXAM ? title : URI.create(link).getQuery();
            if (kind == Kind.NOTICE) {
                // Keep IDs compatible with existing first-page records when an article moves to another page.
                if (link != null) key = key.replaceAll("(^|&)start=\\d+(?=&|$)", "$1start=1");
                if (!noticeKeys.add(key)) continue;
            }
            String url = courseReference(link == null ? board.url() : link, course.id());
            var times = kind == Kind.NOTICE ? List.<LocalDateTime>of() : dates(entry.deadline());
            LocalDateTime due = times.isEmpty() ? null : times.get(times.size() - 1);
            LocalDateTime posted = parsePostedAt(entry.posted(), year);
            State state = kind == Kind.ASSIGNMENT ? parseSubmissionState(entry.submission()) : State.UNKNOWN;
            LocalDateTime submitted = null;
            ExamInfo exam = null;
            ExamNotice noticeExam = null;
            if (checkNoticeExams && ExamNotice.candidate(title)) {
                String body = readNoticeBody(page, link, course.id(), key, title, url);
                var referenceDate = posted == null ? today() : posted.toLocalDate();
                if (body == null) {
                    warnings.add(course.name() + " 시험 공지 일정");
                    noticeExam = ExamNotice.find(title, "", referenceDate);
                    if (noticeExam == null) continue;
                } else {
                    noticeExam = ExamNotice.find(title, body, referenceDate);
                }
            }
            // 시험 시작 시각도 보존해 상세를 열기 전부터 일정에 사용할 수 있게 한다.
            if (kind == Kind.EXAM) {
                if (times.size() >= 2) exam = new ExamInfo(times.get(0), null);
            } else if (kind == Kind.ASSIGNMENT) {
                long detailStart = System.nanoTime();
                try {
                    List<String> fields = link == null ? List.of() : datesByUrl.getOrDefault(link, List.of());
                    if (!fields.isEmpty()) {
                        if (posted == null) posted = parsePostedAt(fields.get(0), year);
                        submitted = lastDateTime(fields.get(1));
                    }
                    // 목록 정보가 부족할 때만 원본 과제에서 게시일과 제출 시각을 확인한다.
                    if (fields.isEmpty() || state == State.SUBMITTED && submitted == null) {
                        Item summary = new Item(schoolItemId(course.id(), kind, key), course.id(), kind, title, due, state,
                                null, null, "", url, now());
                        openOriginal(page, summary);
                        url = courseReference(page.url(), course.id());
                        String query = URI.create(page.url()).getQuery();
                        if (link == null && query != null && !query.isBlank()) key = query;
                        var content = SchoolPost.read(page);
                        if (posted == null) posted = parsePostedAt(content.posted(), year);
                        submitted = content.submittedAt();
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
            activities.add(new Item(schoolItemId(course.id(), kind, key), course.id(), kind, title, due, state,
                    submitted, null, "", url, now(), null, null, posted, exam, noticeExam));
        }
        // The store removes missing records only for boards that finished without warnings.
        if (warnings.size() == warningsBefore) completeBoards.add(new Board(course.id(), kind));
    }

    /** 미리 받은 첫 페이지를 사용할 수 있으면 재사용한다. 일반 게시판은 다음 페이지까지 확인한다. */
    private static BoardRows openBoardRows(Page page, Kind kind, boolean checkNoticeExams, List<ListEntry> entries) {
        String listUrl = page.url();
        if (entries != null) {
            listUrl = ECLASS + "/ilos/st/course/" + boardSection(kind) + "_list_form.acl";
        } else if (checkNoticeExams) {
            if (!openCourseMenuPage(page, CoursePage.NOTICES.menu, CoursePage.NOTICES.path)) {
                throw new IllegalArgumentException("통합 일정에서 공지 목록을 확인하지 못했습니다.");
            }
            listUrl = page.url();
        } else if (kind == Kind.EXAM) {
            String section = boardSection(kind);
            String path = section + "_list_form.acl";
            String href = "/ilos/st/course/" + path;
            Locator link = page.locator("#menu_" + section);
            if (link.count() == 0) return null;
            listUrl = ECLASS + href;
            if (href.equals(link.getAttribute("href")) && link.isVisible()) entries = readBoardRows(page, listUrl);
            if (entries == null) {
                if (!openCourseMenuPage(page, section, path)) return null;
                listUrl = page.url();
            }
        }
        boolean onScreen = entries == null;
        if (entries == null) entries = readBoardRows(page, null);
        if (entries == null) throw new IllegalArgumentException("학교 게시물 목록을 읽을 수 없습니다.");
        if (onScreen) entries = readRemainingPages(page, entries, null);
        return new BoardRows(listUrl, entries);
    }

    private static String readNoticeBody(Page page, String link, String courseId, String key, String title, String url) {
        String body = link == null ? null : (String) readBoardHtml(page, link, NOTICE_TEXT);
        if (body != null) return body;
        // Some board entries only expose the detail link after the school runs its page scripts.
        Item notice = new Item(schoolItemId(courseId, Kind.NOTICE, key), courseId, Kind.NOTICE, title,
                null, State.UNKNOWN, null, null, "", url, now());
        try {
            openOriginal(page, notice);
            return (String) readBoardHtml(page, null, NOTICE_TEXT);
        } catch (SchoolBrowser.RequestLimited | SchoolBrowser.SessionExpired stop) {
            throw stop;
        } catch (PlaywrightException | IllegalStateException unavailable) {
            return null;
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

    private static final String ASSIGNMENT_DATES = """
                doc => {
                  const field = (cells, label) => [...cells].find(cell => label.test(cell.textContent.replace(/\\s/g, '')))
                    ?.nextElementSibling?.textContent.trim();
                  const posted = field(doc.querySelectorAll('#contents th'), /^(게시|등록|공개|작성)(일|일시|일자|시간)$/);
                  const report = doc.querySelector('#contents #submit_div');
                  if (posted == null || !report) return null;
                  return [posted, field(report.querySelectorAll('th'), /^제출(일시|일자|시간)$/) || ''];
                }
                """;

    // 학교 요청 제한은 호출부에 알린다. 그 외 실패는 일반 화면 조회로 넘길 수 있게 null로 처리한다.
    private static final String FETCH_BOARD = """
                async (url, extract, options = {}) => {
                  try {
                    const res = await fetch(url, {...options, signal: AbortSignal.timeout(13000)});
                    if (res.status === 429 || (res.status === 503 && res.headers.has('Retry-After'))) return 'limited';
                    if (!res.ok || res.redirected) return null;
                    const doc = new DOMParser().parseFromString(await res.text(), 'text/html');
                    return extract(doc);
                  } catch { return null; }
                }
                """;

    @SuppressWarnings("unchecked")
    /** 과제 상세에서 게시·제출 날짜만 묶어서 읽어 목록에 채운다. */
    private static Map<String, List<String>> assignmentDates(Page page, List<ListEntry> entries) {
        var urls = entries.stream().map(entry -> detailUrl(entry.action(), Kind.ASSIGNMENT))
                .filter(java.util.Objects::nonNull).distinct().toList();
        var result = new java.util.HashMap<String, List<String>>();
        // Only read within the selected course; switching courses changes the server session.
        final int maxConcurrent = 4;
        for (int i = 0; i < urls.size(); i += maxConcurrent) {
            var batch = urls.subList(i, Math.min(i + maxConcurrent, urls.size()));
            List<?> fields;
            try {
                fields = (List<?>) page.evaluate("urls => Promise.all(urls.map(url => (" + FETCH_BOARD
                        + ")(url, " + ASSIGNMENT_DATES + ")))", batch);
            } catch (PlaywrightException unavailable) {
                // The caller can still recover missing dates from the original assignment pages.
                break;
            }
            if (fields.contains("limited")) throw new SchoolBrowser.RequestLimited();
            for (int j = 0; j < batch.size(); j++) {
                if (fields.get(j) instanceof List<?> dates) result.put(batch.get(j), (List<String>) dates);
            }
        }
        return result;
    }

    /** 열린 문서와 같은 사이트에서 받아온 문서에 같은 추출 함수를 적용한다. */
    private static Object readBoardHtml(Page page, String url, String extract) {
        if (url == null) return page.evaluate("() => (" + extract + ")(document)");
        Object result = page.evaluate("url => (" + FETCH_BOARD + ")(url, " + extract + ")", url);
        if ("limited".equals(result)) throw new SchoolBrowser.RequestLimited();
        return result;
    }

    /** 선택한 게시물 한 건의 원본을 열어 상세 정보를 읽는다. */
    static Item readDetail(SchoolBrowser browser, Item item) {
        openOriginal(browser.page, item);
        return SchoolPost.item(browser.page, item);
    }

    private static final String BOARD_TITLE = ".subjt_top, .site-link > div:first-child:not(.subjt_bottom)";

    private static Locator postRows(Page page) {
        return page.locator("#contents table.bbslist tbody tr").filter(new Locator.FilterOptions()
                .setHas(page.locator(BOARD_TITLE)));
    }

    /** 페이지 번호를 따라 목록을 모은다. 목표 제목을 찾았으면 그 페이지에서 멈춘다. */
    private static List<ListEntry> readRemainingPages(Page page, List<ListEntry> first, String stopAtTitle) {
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
                if (number <= 0) throw new IllegalArgumentException("게시물 페이지 번호를 확인할 수 없습니다.");
                if (number > current && number < next) { next = number; index = i; }
            }
            if (index < 0) return result;
            Locator table = page.locator("#contents table.bbslist").first();
            String previous = table.innerText();
            controls.nth(index).click();
            page.waitForCondition(() -> table.count() > 0 && !table.innerText().equals(previous) && postRows(page).count() > 0);
            List<ListEntry> rows = readBoardRows(page, null);
            if (rows == null) throw new IllegalArgumentException("다음 게시물 페이지를 읽을 수 없습니다.");
            result.addAll(rows);
            current = next;
        }
    }

    private static final String LIST_ROWS = """
                (doc, fragment = false) => {
                  const table = doc.querySelector(fragment ? 'table.bbslist' : '#contents table.bbslist');
                  if (!table) return null;
                  const headers = table.tHead?.rows[0]?.cells || table.rows[0]?.cells || [];
                  const postedColumn = [...headers].findIndex(cell =>
                    /^(공개|게시|등록|작성)(일|일시|일자|시간)$/.test(cell.innerText.replace(/\\s/g, '')));
                  if (doc !== document && doc.querySelector('[onclick*="listPage("], [href*="listPage("]')) return null;
                  const rows = [...table.querySelectorAll('tbody tr')].filter(row => row.querySelector('td'));
                  const title = row => row.querySelector('%s');
                  if (!rows.length) return null;
                  if (rows.length === 1 && rows[0].cells.length === 1 && !title(rows[0])
                      && /(?:없습니다|없음)[.]?$/.test(rows[0].textContent.trim())) return [];
                  if (rows.some(row => !title(row))) return null;
                  return rows.map(row => {
                    const cells = row.querySelectorAll('td');
                    const link = row.querySelector('.site-link');
                    return [title(row).innerText, cells[cells.length - 1]?.innerText ?? '',
                      cells[4]?.querySelector('img[alt]')?.getAttribute('alt') ?? '',
                      link?.closest('[onclick]')?.getAttribute('onclick') ?? '', cells[postedColumn]?.innerText ?? ''];
                  });
                }
                """.formatted(BOARD_TITLE);

    @SuppressWarnings("unchecked")
    static Map<Kind, List<ListEntry>> prefetchCalendarBoards(Page page, String course, String form) {
        if (form == null) return Map.of();
        // These boards share the active classroom and the school's first-page search form.
        // Paginated notices and unfamiliar layouts still use the regular menu and pagination.
        List<?> boards;
        try {
            boards = (List<?>) page.evaluate("""
                    async ([course, form]) => {
                      const params = new URLSearchParams(form);
                      if (params.get('ky') !== course || !params.get('ud') || params.get('SCH_VALUE') !== ''
                          || !['', '1'].includes(params.get('start')) || params.get('display') !== '1') return [];
                      const fetchBoard = %s;
                      const rows = %s;
                      return Promise.all(['test', 'notice'].map(section => {
                        const link = document.querySelector('#menu_' + section);
                        const path = '/ilos/st/course/' + section + '_list_form.acl';
                        if (link?.getAttribute('href') !== path || !link.getClientRects().length) return null;
                        if (section === 'test') return fetchBoard(path, rows);
                        return fetchBoard('/ilos/st/course/notice_list.acl', doc => rows(doc, true), {method:'POST', headers:{'X-Requested-With':'XMLHttpRequest'}, body:params});
                      }));
                    }
                    """.formatted(FETCH_BOARD, LIST_ROWS), List.of(course, form));
        } catch (PlaywrightException unavailable) {
            return Map.of();
        }
        if (boards.contains("limited")) throw new SchoolBrowser.RequestLimited();
        var result = new java.util.EnumMap<Kind, List<ListEntry>>(Kind.class);
        for (int i = 0; i < boards.size(); i++) {
            if (boards.get(i) instanceof List<?> rows) {
                result.put(i == 0 ? Kind.EXAM : Kind.NOTICE, toListEntries((List<List<String>>) rows));
            }
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static List<ListEntry> readBoardRows(Page page, String url) {
        if (url == null) page.locator("#contents table.bbslist").first().waitFor(
                new Locator.WaitForOptions().setState(WaitForSelectorState.ATTACHED));
        var entries = (List<List<String>>) readBoardHtml(page, url, LIST_ROWS);
        if (entries == null) return null;
        return toListEntries(entries);
    }

    private static List<ListEntry> toListEntries(List<List<String>> entries) {
        return entries.stream().map(row -> new ListEntry(row.get(0), row.get(1), row.get(2), row.get(3), row.get(4))).toList();
    }

    /** 학교가 목록에 넣은 동작에서 게시물 종류와 일치하는 상세 조회 주소만 추출한다. */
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

    static State parseSubmissionState(String value) {
        if (value == null) return State.UNKNOWN;
        return switch (value.strip()) {
            case "제출", "제출완료", "제출 완료", "지각제출", "지각 제출" -> State.SUBMITTED;
            case "미제출" -> State.NOT_SUBMITTED;
            default -> State.UNKNOWN;
        };
    }

    /** 기간에 여러 시각이 있으면 마지막으로 해석할 수 있는 시각을 반환한다. */
    static LocalDateTime lastDateTime(String value) {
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

    /** 연도를 생략한 게시 시각이나 초가 붙은 형식도 해석한다. */
    static LocalDateTime parsePostedAt(String text, int currentYear) {
        String value = text.replace('\u00a0', ' ').strip();
        if (SHORT_POSTED_DATE.matcher(value).find()) value = currentYear + "." + value;
        Matcher time = DATE.matcher(value);
        if (!time.lookingAt()) return null;
        LocalDateTime posted = lastDateTime(time.group());
        if (posted == null || time.end() == value.length()) return posted;
        Matcher seconds = SECONDS.matcher(value);
        if (!seconds.find() || seconds.start() + 3 != time.end()) return null;
        int second = Integer.parseInt(seconds.group(1));
        return second < 60 ? posted.withSecond(second) : null;
    }

    private SchoolBoards() {}
}
