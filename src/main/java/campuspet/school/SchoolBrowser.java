package campuspet.school;

import com.microsoft.playwright.*;
import com.microsoft.playwright.options.WaitUntilState;

import java.net.URI;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

public final class SchoolBrowser implements AutoCloseable {
    public static final String PORTAL = "https://portal.tukorea.ac.kr/";
    public static final String ECLASS = "https://eclass.tukorea.ac.kr";
    public static final String COURSE_HOME = ECLASS + "/ilos/main/main_form.acl";
    public static final String ATTENDANCE = "https://attend.tukorea.ac.kr/";
    private static final Pattern LOGIN = Pattern.compile("^https://ksc\\.tukorea\\.ac\\.kr/sso/login_stand\\.jsp(?:[?#].*)?$");

    private final Playwright playwright;
    private final Browser browser;
    private final BrowserContext context;
    public final Page page;
    private String accountName = "";

    public static final class SessionExpired extends IllegalStateException {
        public SessionExpired(String detail) { super(detail); }
    }

    public static final class RequestLimited extends IllegalStateException {
        public RequestLimited() { super("학교에서 요청을 제한했습니다. 잠시 뒤 다시 시도해 주세요."); }
    }

    public SchoolBrowser(String session) { this(session, false); }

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

    public Page openTab() {
        Page target = context.pages().stream().filter(tab -> !tab.isClosed() && tab.url().equals("about:blank"))
                .findFirst().orElseGet(context::newPage);
        target.setDefaultTimeout(6_000);
        target.setDefaultNavigationTimeout(13_000);
        target.bringToFront();
        return target;
    }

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
            URI uri = URI.create(page.url());
            if (!"https".equals(uri.getScheme()) || !"ksc.tukorea.ac.kr".equals(uri.getHost())
                    || !uri.getPath().startsWith("/sso/login_stand.jsp")) {
                throw new IllegalStateException("학교 포털 로그인 양식을 확인하지 못했습니다.");
            }
            stage = "공식 로그인 양식을 여는 중";
            page.locator("#internalId:visible").fill(account, new Locator.FillOptions().setTimeout(15_000));
            page.locator("input[type=password]:visible").fill(new String(password), new Locator.FillOptions().setTimeout(15_000));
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

    public static void openClassHome(Page page) {
        Locator authenticated = page.locator("a[href*='/ilos/lo/logout.acl']").first();
        if (COURSE_HOME.equals(page.url()) && authenticated.count() > 0) return;
        if (page.url().equals("about:blank") || page.url().startsWith(ECLASS + "/")) {
            try {
                navigate(page, COURSE_HOME);
                if (authenticated.count() > 0) return;
            } catch (PlaywrightException navigationChanged) {
                // An expired or redirected course page falls back to the portal SSO flow.
            }
        }
        navigate(page, ECLASS + "/ilos/sso/index.jsp");
        try {
            authenticated.waitFor(new Locator.WaitForOptions().setTimeout(15_000));
        } catch (PlaywrightException expired) {
            throw new SessionExpired("e-Class 로그인을 확인할 수 없습니다. 학교 계정으로 다시 로그인해 주세요.");
        }
    }

    public static void navigate(Page page, String url) {
        navigate(page, url, null);
    }

    public static void navigate(Page page, String url, String referer) {
        var options = new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED);
        if (referer != null) options.setReferer(referer);
        Response response = page.navigate(url, options);
        if (response != null && (response.status() == 429
                || response.status() == 503 && response.headerValue("Retry-After") != null)) throw new RequestLimited();
    }

    public String session() { return context.storageState(); }

    @Override
    public void close() {
        try { browser.close(); }
        finally { playwright.close(); }
    }
}
