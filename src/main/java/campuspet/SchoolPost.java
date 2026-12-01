package campuspet;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.WaitForSelectorState;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static campuspet.AcademicData.*;
import static campuspet.SchoolBoards.lastDateTime;
import static campuspet.SchoolBoards.parsePostedAt;

/** 원본 상세 화면에서 읽은 본문과 평가·표 정보를 앱 상세 화면에서 사용하는 형태로 정리한다. */
record SchoolPost(String screen, String body, String description, AssignmentStats statistics,
                  PostBody formattedBody, String posted, String title) {
    private static final Pattern SUBMITTED_DATE = Pattern.compile("제출\\s*(?:일시|일자|시간)\\s*[:：]?\\s*(20\\d{2}[^\\r\\n]{0,32})");

    /** 목록에 없는 제출 시각을 상세 화면의 텍스트에서 확인한다. */
    LocalDateTime submittedAt() {
        var stamp = SUBMITTED_DATE.matcher(screen);
        return stamp.find() ? lastDateTime(stamp.group(1)) : null;
    }

    /** 목록과 같은 게시물 ID를 사용해 종류에 맞는 상세 필드를 채운다. */
    static Item item(Page page, Item item) {
        String url = SchoolSync.courseReference(page.url(), item.courseId());
        return switch (item.kind()) {
            case ASSIGNMENT -> assignment(page, item, url);
            case EXAM -> exam(page, item, url);
            case NOTICE -> notice(page, item, url);
            case VIDEO -> throw new IllegalArgumentException("온라인 강의는 영상 플레이어에서 엽니다.");
        };
    }

    /** 과제 본문과 제출일, 평가를 읽는다. 분포 그래프가 늦게 나타날 경우 잠시 기다린다. */
    private static Item assignment(Page page, Item item, String url) {
        Locator chart = page.locator("#contents #chart1-div");
        if (chart.count() > 0) {
            try {
                chart.locator(".c3-chart-text .c3-texts-data1 > text").first().waitFor(
                        new Locator.WaitForOptions().setState(WaitForSelectorState.ATTACHED).setTimeout(1_200));
            } catch (TimeoutError unavailable) {
                // The school can publish summary scores without a rendered distribution.
            }
        }
        var content = read(page);
        var submitted = content.submittedAt();
        var posted = item.postedAt() != null ? item.postedAt() : parsePostedAt(content.posted(), today().getYear());
        return new Item(item.id(), item.courseId(), Kind.ASSIGNMENT, item.title(), item.due(),
                submitted != null ? State.SUBMITTED : item.state(), submitted, null, content.description(),
                url, now(), content.statistics(), content.formattedBody(), posted);
    }

    /** 시험의 시작·종료와 점수 공개를 읽고, 누락된 시각은 목록 값을 사용한다. */
    private static Item exam(Page page, Item exam, String url) {
        @SuppressWarnings("unchecked")
        var fields = (Map<String, String>) page.locator("#contents th").evaluateAll("""
                cells => Object.fromEntries(cells.filter(cell => cell.getClientRects().length &&
                  ['시작시간', '종료시간', '점수공개'].includes(cell.innerText.replace(/\\s/g, '')))
                  .map(cell => [cell.innerText.replace(/\\s/g, ''), cell.nextElementSibling?.innerText.trim() || '']))
                """);
        LocalDateTime startsAt = lastDateTime(fields.getOrDefault("시작시간", ""));
        if (startsAt == null && exam.exam() != null) startsAt = exam.exam().startsAt();
        LocalDateTime endsAt = lastDateTime(fields.getOrDefault("종료시간", ""));
        var content = read(page);
        return new Item(exam.id(), exam.courseId(), Kind.EXAM, exam.title(), endsAt == null ? exam.due() : endsAt,
                exam.state(), null, null, content.body(), url, now(), null, content.formattedBody(), exam.postedAt(),
                new ExamInfo(startsAt, fields.getOrDefault("점수공개", "")));
    }

    /** 공지 상세의 제목과 본문으로 실제 시험 일정을 다시 해석한다. */
    private static Item notice(Page page, Item notice, String url) {
        var content = read(page);
        String title = content.title().isBlank() ? notice.title() : content.title();
        LocalDateTime posted = notice.postedAt() != null ? notice.postedAt() : parsePostedAt(content.posted(), today().getYear());
        ExamNotice schedule = ExamNotice.find(title, content.body(), posted == null ? today() : posted.toLocalDate());
        return new Item(notice.id(), notice.courseId(), Kind.NOTICE, title, notice.due(), notice.state(),
                null, null, content.description(), url, now(), null, content.formattedBody(), posted, null, schedule);
    }

    @SuppressWarnings("unchecked")
    /** 브라우저에서 표시되는 본문과 표를 읽어 들여쓰기와 단락 구분을 보존한다. */
    static SchoolPost read(Page page) {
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
        return new SchoolPost(content.get(0), content.get(1), content.get(2),
                AssignmentStats.fromJson(content.get(3)), PostBody.fromJson(content.get(4)), content.get(5), content.get(6));
    }
}
