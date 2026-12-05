package campuspet.school;

import com.microsoft.playwright.*;
import com.microsoft.playwright.options.WaitUntilState;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/** PC의 Edge 또는 Chrome으로 학교 포털 인증과 e-Class 탐색을 수행하는 브라우저 연결이다. */
public final class SchoolBrowser implements AutoCloseable {
    public static final String PORTAL = "https://portal.tukorea.ac.kr/";
    public static final String ECLASS = "https://eclass.tukorea.ac.kr";
    public static final String COURSE_HOME = ECLASS + "/ilos/main/main_form.acl";
    public static final String ATTENDANCE = "https://attend.tukorea.ac.kr/";
    private static final Pattern LOGIN = Pattern.compile("^https://ksc\\.tukorea\\.ac\\.kr/sso/login_stand\\.jsp(?:[?#].*)?$");
    private static final String STUDENT_PASSWORD = "#internalPw:visible";

    private final Playwright playwright;
    private final Browser browser;
    private final BrowserContext context;
    public final Page page;
    private String accountName = "";

    public static final class SessionExpired extends IllegalStateException {
        public SessionExpired(String detail) { super(detail); }
    }

    public static final class ClassHomeUnavailable extends IllegalStateException {
        private ClassHomeUnavailable(String detail) { super(detail); }
    }

    public static final class RequestLimited extends IllegalStateException {
        public RequestLimited() { super("학교에서 요청을 제한했습니다. 잠시 뒤 다시 시도해 주세요."); }
    }

    public SchoolBrowser(String session) { this(session, false); }

    /** 저장된 상태를 새 브라우저에 적용한다. 원본 보기에서는 브라우저 창을 표시한다. */
    public SchoolBrowser(String session, boolean visible) {
        playwright = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        Browser launched = null;
        try {
            launched = launch(visible);
            var options = new Browser.NewContextOptions().setLocale("ko-KR").setTimezoneId("Asia/Seoul");
            if (session != null) options.setStorageState(session);
            context = launched.newContext(options);
            browser = launched;
            page = context.newPage();
            page.setDefaultTimeout(6_000);
            page.setDefaultNavigationTimeout(13_000);
        } catch (RuntimeException failure) {
            if (launched != null) launched.close();
            playwright.close();
            throw failure;
        }
    }

    private Browser launch(boolean visible) {
        for (String channel : new String[]{"msedge", "chrome"}) {
            try {
                return playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(!visible)
                        .setChannel(channel).setTimeout(10_000));
            } catch (PlaywrightException unavailable) {
                // The user can use either supported browser already installed on Windows.
            }
        }
        throw new IllegalStateException("Microsoft Edge 또는 Chrome을 시작하지 못했습니다.");
    }

    public boolean isOpen() {
        if (!browser.isConnected()) return false;
        for (Page candidate : context.pages()) {
            if (candidate.isClosed()) continue;
            try {
                candidate.title();
                return true;
            } catch (PlaywrightException closed) {
                // This tab may have closed while other school tabs are still open.
            }
        }
        return false;
    }

    /** 학교 원본을 열기 위한 탭을 준비한다. 재사용할 수 있는 빈 탭을 우선한다. */
    public Page openTab() {
        Page target = context.pages().stream().filter(tab -> !tab.isClosed() && tab.url().equals("about:blank"))
                .findFirst().orElseGet(context::newPage);
        target.setDefaultTimeout(6_000);
        target.setDefaultNavigationTimeout(13_000);
        target.bringToFront();
        return target;
    }

    /** 공식 포털 입력란에 계정 정보를 넣고 포털 인증 완료를 확인한다. */
    public void signIn(String account, char[] password) {
        AtomicBoolean refused = new AtomicBoolean();
        java.util.function.Consumer<Dialog> loginDialog = dialog -> {
            refused.set(true);
            dialog.dismiss();
        };
        page.onDialog(loginDialog);
        String stage = "학교 포털을 여는 중";
        try {
            openLoginForm();
            // 학번이나 비밀번호를 채우기 전에 실제 공식 로그인 주소인지 확인한다.
            if (!LOGIN.matcher(page.url()).matches()) {
                throw new IllegalStateException("학교 포털 로그인 양식을 확인하지 못했습니다.");
            }
            stage = "공식 로그인 양식을 여는 중";
            page.locator("#internalId:visible").fill(account, new Locator.FillOptions().setTimeout(15_000));
            page.locator(STUDENT_PASSWORD).fill(new String(password), new Locator.FillOptions().setTimeout(15_000));
            stage = "로그인 버튼을 누르는 중";
            page.locator("#internalLogin:visible").click(new Locator.ClickOptions().setTimeout(15_000).setNoWaitAfter(true));
            try {
                page.waitForCondition(() -> refused.get() || page.url().startsWith(PORTAL + "portal/"),
                        new Page.WaitForConditionOptions().setTimeout(22_000));
                if (refused.get()) throw new IllegalStateException("공식 포털에서 로그인 요청을 받아들이지 않았습니다.");
                page.waitForURL("https://portal.tukorea.ac.kr/portal/**", new Page.WaitForURLOptions()
                        .setTimeout(22_000).setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
            } catch (PlaywrightException failure) {
                String message = refused.get() ? "공식 포털에서 로그인 요청을 받아들이지 않았습니다."
                        : "학교 포털 로그인을 완료하지 못했습니다. 학교 브라우저에서 접속 상태를 확인해 주세요.";
                throw new IllegalStateException(message);
            }
        } catch (PlaywrightException failure) {
            throw new IllegalStateException(stage + " 응답 시간이 초과됐습니다. 잠시 후 다시 시도해 주세요.");
        } finally {
            Arrays.fill(password, '\0');
            page.offDialog(loginDialog);
        }
    }

    private void openLoginForm() {
        for (int attempt = 0; ; attempt++) {
            try {
                page.navigate(PORTAL, new Page.NavigateOptions().setWaitUntil(WaitUntilState.COMMIT).setTimeout(15_000));
                page.waitForURL(LOGIN, new Page.WaitForURLOptions().setWaitUntil(WaitUntilState.COMMIT).setTimeout(20_000));
                page.locator("#internalId:visible").waitFor(new Locator.WaitForOptions().setTimeout(10_000));
                return;
            } catch (PlaywrightException unavailable) {
                // Retry loading the public form only, before submitting any credentials.
                if (attempt == 1) throw unavailable;
            }
        }
    }

    public void openClassHome() {
        openClassHome(page);
        if (accountName.isBlank()) {
            try {
                accountName = (String) page.locator(".welcome-message > strong#user:visible")
                        .evaluateAll("entries => entries.length === 1 ? entries[0].textContent.trim() : ''");
            } catch (PlaywrightException unavailable) {
                // The account label is optional when the school header cannot be read.
            }
        }
    }

    public String accountName() { return accountName; }

    /** e-Class 연결을 확인하고, 공식 로그인 입력 폼이 보일 때만 세션 만료로 분류한다. */
    public static void openClassHome(Page page) {
        Locator logout = page.locator("a[href*='/ilos/lo/logout.acl']").first();
        try {
            if (COURSE_HOME.equals(page.url()) && authenticated(page, logout)) return;
            if (page.url().equals("about:blank") || page.url().startsWith(ECLASS + "/")) {
                try {
                    Response home = navigate(page, COURSE_HOME);
                    if ((home == null || home.ok()) && authenticated(page, logout)) return;
                } catch (PlaywrightException navigationChanged) {
                    // An expired or redirected course page falls back to the portal SSO flow.
                }
            }
            Response response = navigate(page, ECLASS + "/ilos/sso/index.jsp");
            if (response != null && response.status() >= 400) {
                throw new ClassHomeUnavailable("e-Class에서 오류 응답을 보냈습니다 (HTTP " + response.status() + "). 잠시 후 다시 시도해 주세요.");
            }
            page.waitForCondition(() -> authenticated(page, logout) || loginRequired(page),
                    new Page.WaitForConditionOptions().setTimeout(15_000));
            if (authenticated(page, logout)) return;
            if (loginRequired(page)) {
                throw new SessionExpired("학교에서 로그인을 다시 요청했습니다. 학교 계정으로 로그인해 주세요.");
            }
        } catch (PlaywrightException unavailable) {
            throw new ClassHomeUnavailable("e-Class의 응답을 확인하지 못했습니다. 잠시 후 다시 시도해 주세요.");
        }
        throw new ClassHomeUnavailable("e-Class의 연결 상태를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요.");
    }

    private static boolean authenticated(Page page, Locator logout) {
        return page.url().startsWith(ECLASS + "/") && logout.count() > 0;
    }

    private static boolean loginRequired(Page page) {
        return LOGIN.matcher(page.url()).matches() && page.locator("#internalId:visible").first().isVisible()
                && page.locator(STUDENT_PASSWORD).isVisible();
    }

    public static Response navigate(Page page, String url) {
        return navigate(page, url, null);
    }

    /** 페이지를 탐색하고 학교의 요청 제한을 일반 탐색 오류와 구별한다. */
    public static Response navigate(Page page, String url, String referer) {
        var options = new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED);
        if (referer != null) options.setReferer(referer);
        Response response = page.navigate(url, options);
        if (response != null && (response.status() == 429
                || response.status() == 503 && response.headerValue("Retry-After") != null)) throw new RequestLimited();
        return response;
    }

    /** 복원이나 원본 보기에 사용할 수 있는 브라우저 저장 상태를 읽는다. */
    public String session() { return context.storageState(); }

    @Override
    public void close() {
        try { browser.close(); }
        finally { playwright.close(); }
    }
}
