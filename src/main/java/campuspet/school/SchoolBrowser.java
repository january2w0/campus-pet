package campuspet.school;

import com.microsoft.playwright.*;
import com.microsoft.playwright.options.WaitUntilState;

import java.net.URI;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public final class SchoolBrowser implements AutoCloseable {
    public static final String PORTAL = "https://portal.tukorea.ac.kr/";
    public static final String ECLASS = "https://eclass.tukorea.ac.kr";
    public static final String COURSE_HOME = ECLASS + "/ilos/main/main_form.acl";
    public static final String ATTENDANCE = "https://attend.tukorea.ac.kr/";

    private final Playwright playwright;
    private final Browser browser;
    private final BrowserContext context;
    public final Page page;

    public SchoolBrowser(String session) {
        playwright = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        Browser launched = null;
        try {
            launched = launch();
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

    private Browser launch() {
        for (String channel : new String[]{"msedge", "chrome"}) {
            try {
                return playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true)
                        .setChannel(channel).setTimeout(10_000));
            } catch (PlaywrightException unavailable) {
                // The user can use either supported browser already installed on Windows.
            }
        }
        throw new IllegalStateException("Microsoft Edge 또는 Chrome을 시작하지 못했습니다.");
    }

    public void signIn(String account, char[] password) {
        AtomicBoolean refused = new AtomicBoolean();
        page.onDialog(dialog -> {
            refused.set(true);
            dialog.dismiss();
        });
        try {
            navigate(page, PORTAL);
            URI uri = URI.create(page.url());
            if (!"https".equals(uri.getScheme()) || !"ksc.tukorea.ac.kr".equals(uri.getHost())
                    || !uri.getPath().startsWith("/sso/login_stand.jsp")) {
                throw new IllegalStateException("학교 포털 로그인 양식을 확인하지 못했습니다.");
            }
            page.locator("#internalId").fill(account);
            page.locator("input[type=password]:visible").fill(new String(password));
            page.locator("#internalLogin").click();
            try {
                page.waitForURL("https://portal.tukorea.ac.kr/portal/**", new Page.WaitForURLOptions()
                        .setTimeout(14_000).setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
            } catch (PlaywrightException failure) {
                String message = refused.get() ? "공식 포털에서 로그인 요청을 받아들이지 않았습니다."
                        : "학교 포털 로그인을 완료하지 못했습니다. 학교 브라우저에서 접속 상태를 확인해 주세요.";
                throw new IllegalStateException(message);
            }
        } catch (PlaywrightException failure) {
            throw new IllegalStateException("학교 포털에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요.");
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    public void openClassHome() {
        navigate(page, ECLASS + "/ilos/sso/index.jsp");
        try {
            page.locator("a[href*='/ilos/lo/logout.acl']").first().waitFor();
        } catch (PlaywrightException expired) {
            throw new IllegalStateException("e-Class 로그인 세션을 확인할 수 없습니다. 학교 계정을 다시 연결해 주세요.");
        }
    }

    public static void navigate(Page page, String url) {
        page.navigate(url, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
    }

    public String session() { return context.storageState(); }

    @Override
    public void close() {
        try { browser.close(); }
        finally { playwright.close(); }
    }
}
