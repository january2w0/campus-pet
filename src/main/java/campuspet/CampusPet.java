package campuspet;

import com.microsoft.playwright.Page;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.BooleanSupplier;

import static campuspet.AcademicData.*;
import campuspet.school.SchoolBrowser;

/** 대시보드와 펫의 수명 주기를 관리하고, 화면 이벤트를 학교 조회와 로컬 저장 작업에 연결한다. */
public final class CampusPet {
    @FunctionalInterface
    private interface Save<I, O> { O apply(I input) throws Exception; }

    // Playwright 브라우저는 학교 작업 스레드 한 곳에서 사용한다. DB 작업에는 별도의 큐를 둔다.
    private final ExecutorService school = Executors.newSingleThreadExecutor(task -> new Thread(task, "campus-pet-school"));
    private final ExecutorService database = Executors.newSingleThreadExecutor(task -> new Thread(task, "campus-pet-data"));
    private AcademicStore preferences;
    private AcademicStore schoolStore;
    private Dashboard dashboard;
    private PetWindow pet;
    private SavedSchoolLogin savedLogin;
    private AcademicStore.Snapshot data;
    private String schoolSession;
    private boolean keepSchoolSession;
    private String schoolOwner;
    private SchoolBrowser schoolBrowser;
    private SchoolBrowser schoolLinksBrowser;
    private boolean petEnabled;
    private final java.util.Map<SchoolSync.Request, RefreshAttempt> refreshed = new java.util.HashMap<>();
    private final java.util.Map<String, DetailRead> detailReads = new java.util.concurrent.ConcurrentHashMap<>();
    private static final int REFRESH_INTERVAL = 20 * 60 * 1000;
    private static final int PARTIAL_RETRY_INTERVAL = 60 * 1000;
    private volatile long detailsValidAfter = System.nanoTime();
    private volatile long schoolGeneration;
    private volatile SchoolSync.Request visibleRequest;
    private boolean syncing;
    private int pendingSchoolPages;
    private boolean quitting;
    private final Timer syncTimer = new Timer(REFRESH_INTERVAL, event -> loadSchoolView());

    /** Swing 초기화는 이벤트 스레드에서 시작한다. --data로 테스트용 DB를 지정할 수 있다. */
    public static void main(String[] arguments) {
        var options = Arrays.asList(arguments);
        int index = options.indexOf("--data");
        if (index == arguments.length - 1 && index >= 0) throw new IllegalArgumentException("--data 뒤에 DB 경로가 필요합니다.");
        Path file = index >= 0 ? Path.of(arguments[index + 1]) : dataPath();
        SwingUtilities.invokeLater(() -> {
            Theme.setup();
            new CampusPet().start(file);
        });
    }

    private static Path dataPath() {
        String appData = System.getenv("LOCALAPPDATA");
        Path directory = appData == null ? Path.of(System.getProperty("user.home"), ".campus-pet")
                : Path.of(appData, "CampusPet");
        return directory.resolve("campus.db");
    }

    /** 작업 스레드에서 DB와 펫 설정을 읽은 뒤 저장된 학교 연결이 있는지 확인한다. */
    private void start(Path file) {
        savedLogin = new SavedSchoolLogin(file);
        dashboard = new Dashboard(this);
        run(() -> {
            preferences = new AcademicStore(file);
            AcademicStore.Pet settings = preferences.readPet();
            byte[] image = settings.image();
            BufferedImage restored = image == null ? null : ImageIO.read(new ByteArrayInputStream(image));
            return new Startup(settings, restored);
        }, loaded -> {
            AcademicStore.Pet settings = loaded.settings();
            pet = new PetWindow(this);
            pet.resizeTo(settings.size());
            pet.place(settings.x(), settings.y());
            pet.setPhoto(loaded.photo());
            petEnabled = settings.visible();
            dashboard.showLogin();
            openDashboard();
            restoreSchoolSession();
        });
    }

    /** 저장 세션을 확인하고, 필요하면 공식 포털에 다시 인증한 뒤 대시보드를 복원한다. */
    private void restoreSchoolSession() {
        if (!savedLogin.hasSession() && !savedLogin.hasCredentials()) return;
        syncing = true;
        dashboard.setSchoolBusy(true);
        dashboard.schoolProgress("저장된 학교 연결을 확인하는 중…");
        run(school, () -> {
            var restored = reconnectSavedSchool(savedLogin, SchoolBrowser::new);
            schoolBrowser = restored.browser();
            try {
                var account = preferences.forSchoolOwner(restored.owner());
                var connection = new SchoolConnection(restored.owner(), schoolBrowser.session(), schoolBrowser.accountName());
                var snapshot = account.read();
                schoolStore = account;
                return new SchoolWorkspace(connection, snapshot);
            } catch (Exception failure) {
                closeSchoolBrowser();
                throw failure;
            }
        }, restored -> {
            syncing = false;
            keepSchoolSession = true;
            showSchoolWorkspace(restored.connection(), restored.snapshot());
            loadSchoolView();
        }, failure -> {
            syncing = false;
            dashboard.setSchoolBusy(false);
            if (handleExpiredSession(failure)) return;
            if (failure instanceof SchoolBrowser.ClassHomeUnavailable || failure instanceof SchoolBrowser.RequestLimited) {
                dashboard.schoolError(failure.getMessage() + " 저장된 로그인은 유지됩니다. 앱을 다시 열면 연결을 재시도합니다.", false);
            } else {
                dashboard.schoolError("저장된 학교 연결을 복원하지 못했습니다. 학교 계정으로 로그인해 주세요.", false);
            }
        });
    }

    record RestoredSchool(String owner, SchoolBrowser browser) {}

    /** 공식 로그인 화면을 확인한 경우에만 저장된 계정으로 재인증을 한 번 시도한다. */
    static RestoredSchool reconnectSavedSchool(SavedSchoolLogin login, Function<String, SchoolBrowser> openBrowser) throws Exception {
        if (login.hasSession()) {
            var session = login.loadSession();
            var browser = openBrowser.apply(session.browserState());
            try {
                browser.openClassHome();
                return new RestoredSchool(session.owner(), browser);
            } catch (RuntimeException failure) {
                browser.close();
                if (!(failure instanceof SchoolBrowser.SessionExpired) || !login.hasCredentials()) throw failure;
            }
        }
        try (var credentials = login.loadCredentials()) {
            String owner = schoolOwnerKey(credentials.account());
            var browser = openBrowser.apply(null);
            try {
                browser.signIn(credentials.account(), credentials.secret());
                browser.openClassHome();
                return new RestoredSchool(owner, browser);
            } catch (RuntimeException failure) {
                browser.close();
                throw failure;
            }
        }
    }

    private static String schoolOwnerKey(String account) throws java.security.NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(account.getBytes(StandardCharsets.UTF_8)));
    }

    /** 인증된 계정과 화면 데이터를 함께 전환한 다음 펫과 갱신 타이머를 시작한다. */
    private void showSchoolWorkspace(SchoolConnection connection, AcademicStore.Snapshot snapshot) {
        schoolSession = connection.session();
        schoolOwner = connection.owner();
        dashboard.setSchoolAccountName(connection.accountName());
        dashboard.setSchoolBusy(syncing);
        apply(snapshot);
        dashboard.schoolAuthenticated();
        pet.setVisible(petEnabled);
        syncTimer.restart();
    }

    private record Startup(AcademicStore.Pet settings, BufferedImage photo) {}

    private record SignIn(String account, char[] secret, boolean remember) {}

    private record DetailRead(Item item, long generation, long requestedAt) {}

    private record RefreshAttempt(long finishedAt, boolean complete) {}

    private record SchoolConnection(String owner, String session, String accountName) {}

    private record SchoolWorkspace(SchoolConnection connection, AcademicStore.Snapshot snapshot) {}

    private record SchoolDownload(SchoolSync.Download records, SchoolConnection connection) {}

    private record SyncResult(AcademicStore.Snapshot snapshot, SchoolConnection connection, boolean complete) {}

    private <T> void run(Callable<T> task, Consumer<T> callback) {
        run(database, task, callback, failure -> AppDialog.message(dashboard, "작업을 완료하지 못했습니다", failure.getMessage()));
    }

    private <T> void run(ExecutorService queue, Callable<T> task, Consumer<T> callback, Consumer<Throwable> onFailure) {
        if (!quitting) queue.execute(worker(task, callback, onFailure));
    }

    /** 학교 조회 결과를 DB 큐에 넘겨, 다음 학교 조회가 시작되기 전에 현재 결과의 저장을 마친다. */
    private <I, T> void fetchAndSave(Callable<I> fetch, Save<I, T> save, Consumer<T> callback, Consumer<Throwable> onFailure) {
        if (quitting) return;
        school.execute(() -> {
            try {
                I fetched = fetch.call();
                database.submit(worker(() -> save.apply(fetched), callback, onFailure)).get();
            } catch (Exception failure) {
                if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
                SwingUtilities.invokeLater(() -> { if (!quitting) onFailure.accept(failure); });
            }
        });
    }

    /** 작업은 지정된 작업 큐에서 실행하고, 결과 콜백은 Swing 이벤트 디스패치 스레드에서 호출한다. */
    private <T> SwingWorker<T, Void> worker(Callable<T> task, Consumer<T> callback, Consumer<Throwable> onFailure) {
        return new SwingWorker<>() {
            @Override
            protected T doInBackground() throws Exception { return task.call(); }

            @Override
            protected void done() {
                if (quitting) return;
                try {
                    callback.accept(get());
                } catch (Exception failure) {
                    Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                    onFailure.accept(cause);
                }
            }
        };
    }

    void signIn(String account, char[] secret, boolean remember) {
        if (!syncSchool(new SignIn(account, secret, remember && SavedSchoolLogin.supported()), true)) {
            Arrays.fill(secret, '\0');
        }
    }

    /** 사용자가 새로고침하면 그 이전에 받아 둔 상세도 다음에 열 때 다시 확인한다. */
    void refreshSchool() {
        if (syncSchool(null, true)) detailsValidAfter = System.nanoTime();
    }

    boolean hasSchoolSession() { return schoolSession != null; }

    boolean isSyncingSchool() { return syncing; }

    boolean loadedSchool(SchoolSync.Request request) {
        RefreshAttempt attempt = refreshed.get(request);
        return attempt != null && attempt.complete();
    }

    void saveAttendanceRules(String courseId, AttendanceRules rules) {
        updateLocalRecords((store, owner) -> store.saveAttendanceRules(courseId, rules, owner), () -> {});
    }

    void savePersonalSchedule(Item item, Runnable onSaved) {
        updateLocalRecords((store, owner) -> store.savePersonalSchedule(item, owner), onSaved);
    }

    void deletePersonalSchedule(Item item) {
        updateLocalRecords((store, owner) -> store.deletePersonalSchedule(item, owner), () -> {});
    }

    @FunctionalInterface
    private interface LocalEdit { void save(AcademicStore store, String owner) throws java.sql.SQLException; }

    /** 개인 일정과 출결 기준을 학교 요청과 별개로 DB 큐에 넣는다. */
    private void updateLocalRecords(LocalEdit edit, Runnable onSaved) {
        if (!hasSchoolSession()) return;
        long generation = schoolGeneration;
        AcademicStore account = schoolStore;
        String owner = schoolOwner;
        run(database, () -> {
            // A confirmed edit belongs to the account captured when the user saved it.
            edit.save(account, owner);
            return account.read();
        }, snapshot -> {
            if (schoolGeneration != generation) return;
            apply(snapshot);
            onSaved.run();
        }, failure -> {
            if (schoolGeneration == generation) AppDialog.message(dashboard, "저장 실패",
                    "변경 내용을 저장하지 못했습니다. 잠시 후 다시 시도해 주세요.");
        });
    }

    /** 현재 탭의 조회를 예약한다. 일부만 완료된 조회는 다시 시도할 수 있는 간격을 짧게 둔다. */
    void loadSchoolView() {
        if (!hasSchoolSession() || !dashboard.isVisible()) return;
        SchoolSync.Request request = dashboard.schoolRequest();
        visibleRequest = request;
        if (request == null) return;
        RefreshAttempt last = refreshed.get(request);
        int interval = last == null || last.complete() ? REFRESH_INTERVAL : PARTIAL_RETRY_INTERVAL;
        if (last == null || System.currentTimeMillis() - last.finishedAt() >= interval) {
            syncSchool(null, false);
        }
    }

    /** 같은 로그인 상태에서 목록의 핵심 정보가 그대로일 때만 최근에 조회한 상세를 재사용한다. */
    Item recentSchoolDetail(Item item) {
        DetailRead read = detailReads.get(item.id());
        if (read == null || read.generation() != schoolGeneration || read.requestedAt() - detailsValidAfter < 0
                || System.nanoTime() - read.requestedAt() >= java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(REFRESH_INTERVAL)) return null;
        Item cached = read.item();
        return cached.title().equals(item.title()) && cached.displayState() == item.displayState()
                && java.util.Objects.equals(cached.due(), item.due())
                && java.util.Objects.equals(cached.postedAt(), item.postedAt())
                && java.util.Objects.equals(cached.noticeExam(), item.noticeExam())
                && java.util.Objects.equals(cached.submittedAt(), item.submittedAt()) ? cached : null;
    }

    /** 상세를 열 때 DB에서 최신 목록 항목을 확인한 뒤 필요한 본문만 조회해 저장한다. */
    void loadSchoolDetail(Item item, BooleanSupplier dialogOpen, Consumer<Item> onLoaded, Consumer<String> onFailed) {
        if (!hasSchoolSession() || quitting) return;
        String session = schoolSession;
        String owner = schoolOwner;
        long generation = schoolGeneration;
        AcademicStore account = schoolStore;
        fetchAndSave(() -> {
            // 팝업을 닫거나 계정이 바뀌면 대기열에 남아 있던 상세 조회를 취소한다.
            if (schoolGeneration != generation || !dialogOpen.getAsBoolean()) throw new CancellationException();
            Item latest = account.latestItem(item.id());
            if (recentSchoolDetail(latest) != null) return detailReads.get(item.id());
            long requestedAt = System.nanoTime();
            if (schoolBrowser == null) schoolBrowser = new SchoolBrowser(session);
            return new DetailRead(SchoolBoards.readDetail(schoolBrowser, latest), generation, requestedAt);
        }, read -> {
            if (schoolGeneration != generation) throw new CancellationException();
            if (detailReads.get(item.id()) == read) return read.item();
            Item saved = account.saveSchoolDetail(read.item(), owner);
            detailReads.put(item.id(), new DetailRead(saved, generation, read.requestedAt()));
            return saved;
        }, updated -> {
            if (schoolGeneration != generation) return;
            data = data.withUpdatedItem(updated);
            dashboard.setItemDetail(data, updated);
            updatePetBadge();
            if (dialogOpen.getAsBoolean()) onLoaded.accept(updated);
        }, failure -> {
            if (schoolGeneration != generation || !dialogOpen.getAsBoolean() || failure instanceof CancellationException) return;
            if (handleExpiredSession(failure)) return;
            onFailed.accept(failure instanceof IllegalStateException ? failure.getMessage()
                    : "학교 상세 정보를 가져오지 못했습니다. 잠시 후 다시 시도해 주세요.");
        });
    }

    void openVideo(Item item) {
        long generation = schoolGeneration;
        openSchoolPage("e-Class 온라인 강의를 여는 중…",
                page -> SchoolSync.openVideo(page, item, message -> confirmVideo(message, generation)));
    }

    void openCoursePage(String course, SchoolSync.CoursePage target) {
        openSchoolPage("학교 원본을 여는 중…", page -> SchoolSync.openCoursePage(page, course, target));
    }

    void openOriginal(Item item) {
        var latest = data.currentItem(item);
        openSchoolPage("학교 원본을 여는 중…", page -> SchoolBoards.openOriginal(page, latest));
    }

    private void openSchoolPage(String progress, Consumer<Page> open) {
        if (!hasSchoolSession() || quitting) return;
        String session = schoolSession;
        long generation = schoolGeneration;
        pendingSchoolPages++;
        if (!syncing) dashboard.schoolProgress(progress);
        run(school, () -> {
            if (schoolGeneration != generation) throw new CancellationException();
            // 사용자가 원본 페이지를 이동해도 백그라운드 조회에서 선택한 강의실에 영향이 없도록 분리한다.
            if (schoolLinksBrowser == null || !schoolLinksBrowser.isOpen()) {
                closeSchoolLinksBrowser();
                schoolLinksBrowser = new SchoolBrowser(session, true);
            }
            Page tab = schoolLinksBrowser.openTab();
            try { open.accept(tab); }
            catch (RuntimeException failure) {
                if (!tab.isClosed()) tab.close();
                throw failure;
            }
            return null;
        }, ignored -> finishOpeningSchoolPage(), failure -> {
            finishOpeningSchoolPage();
            if (schoolGeneration == generation && !handleExpiredSession(failure)) dashboard.schoolError(failure instanceof IllegalStateException
                    ? failure.getMessage() : "학교 페이지를 열지 못했습니다. 잠시 후 다시 시도해 주세요.", false);
        });
    }

    private void finishOpeningSchoolPage() {
        if (--pendingSchoolPages == 0 && !syncing) dashboard.schoolProgress(" ");
    }

    /** 플레이어가 확인을 요청하면 Swing 창에서 사용자 선택을 받고 브라우저에 전달한다. */
    private boolean confirmVideo(String message, long generation) {
        var accepted = new AtomicBoolean();
        try {
            SwingUtilities.invokeAndWait(() -> {
                if (schoolGeneration != generation || quitting) return;
                var popup = new AppDialog(dashboard, "e-Class 온라인 강의", 465, Theme.prose(message, 4, 35));
                popup.setAlwaysOnTop(true);
                JButton proceed = Theme.primary("계속", () -> {
                    accepted.set(true);
                    popup.dispose();
                });
                popup.actions(null, popup.closeButton("취소"), proceed);
                popup.open();
            });
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (InvocationTargetException failure) {
            return false;
        }
        return accepted.get() && schoolGeneration == generation;
    }

    void logoutSchool() {
        showSchoolLogin();
        try {
            savedLogin.clear();
        } catch (IOException failure) {
            dashboard.schoolError("이 PC에 저장된 학교 연결을 지우지 못했습니다.", false);
        }
    }

    /** 세션이 만료되면 만료된 연결만 정리한다. 계정 정보 삭제는 명시적인 로그아웃에 따른다. */
    private boolean handleExpiredSession(Throwable failure) {
        if (!(failure instanceof SchoolBrowser.SessionExpired)) return false;
        showSchoolLogin();
        if (!dashboard.isVisible()) openDashboard();
        try {
            savedLogin.clearSession();
            dashboard.schoolError(failure.getMessage(), false);
        } catch (IOException unavailable) {
            dashboard.schoolError("만료된 학교 연결을 지우지 못했습니다.", false);
        }
        return true;
    }

    /** 이전 계정의 조회 결과를 무효화하고 로그인 화면으로 돌아간다. */
    private void showSchoolLogin() {
        schoolGeneration++;
        clearSchoolSession();
        dashboard.showLogin();
        dashboard.setSchoolBusy(syncing);
        if (syncing) dashboard.schoolProgress("이전 갱신을 종료하는 중…");
    }

    /** 화면 상태와 캐시를 초기화한다. 브라우저는 소유한 학교 작업 스레드에서 닫는다. */
    private void clearSchoolSession() {
        schoolSession = null;
        keepSchoolSession = false;
        schoolOwner = null;
        data = null;
        visibleRequest = null;
        pet.setVisible(false);
        refreshed.clear();
        detailReads.clear();
        syncTimer.stop();
        school.execute(() -> {
            schoolStore = null;
            closeSchoolConnections();
        });
    }

    private void closeSchoolBrowser() {
        SchoolBrowser browser = schoolBrowser;
        schoolBrowser = null;
        if (browser != null) browser.close();
    }

    private void closeSchoolLinksBrowser() {
        SchoolBrowser browser = schoolLinksBrowser;
        schoolLinksBrowser = null;
        if (browser != null) browser.close();
    }

    private void closeSchoolConnections() {
        try { closeSchoolBrowser(); }
        finally { closeSchoolLinksBrowser(); }
    }

    private boolean syncSchool(SignIn signIn, boolean manual) {
        boolean signingIn = signIn != null;
        SchoolSync.Request request = signingIn ? SchoolSync.Request.page(SchoolSync.Scope.CALENDAR) : dashboard.schoolRequest();
        if (preferences == null || request == null || syncing || quitting || signingIn == hasSchoolSession()) {
            return false;
        }
        String savedSession = signingIn ? null : schoolSession;
        String savedOwner = schoolOwner;
        long generation = schoolGeneration;
        visibleRequest = request;
        // 계정이 바뀌거나 현재 탭에 필요 없는 조회가 되면 작업을 중단한다.
        Runnable checkView = () -> {
            SchoolSync.Request current = visibleRequest;
            if (schoolGeneration != generation || current == null || !request.covers(current)) {
                throw new CancellationException();
            }
        };
        syncing = true;
        dashboard.setSchoolBusy(true);
        dashboard.schoolProgress("학교 연결을 준비하는 중…");
        fetchAndSave(() -> {
            try {
                String owner = signingIn ? schoolOwnerKey(signIn.account()) : savedOwner;
                if (signingIn) {
                    signInToSchool(signIn, owner, generation, checkView);
                } else if (schoolBrowser == null) {
                    schoolBrowser = new SchoolBrowser(savedSession);
                }
                checkView.run();
                SchoolSync.Download download = SchoolSync.read(schoolBrowser, request, text -> {
                    checkView.run();
                    SwingUtilities.invokeLater(() -> {
                        if (syncing && schoolGeneration == generation) dashboard.schoolProgress(text);
                    });
                }, (stage, elapsed) -> {});
                checkView.run();
                var connection = new SchoolConnection(owner, schoolBrowser.session(), schoolBrowser.accountName());
                return new SchoolDownload(download, connection);
            } finally {
                if (signingIn) Arrays.fill(signIn.secret(), '\0');
            }
        }, fetched -> {
            checkView.run();
            schoolStore.importSchool(fetched.records(), fetched.connection().owner());
            return new SyncResult(schoolStore.read(), fetched.connection(), fetched.records().warnings().isEmpty());
        }, result -> applySchoolRefresh(request, generation, result),
                failure -> reportSchoolRefreshFailure(request, generation, manual, failure));
        return true;
    }

    /** 포털 인증이 끝나면 저장된 기록으로 먼저 화면을 열고, 최신 학교 기록은 이어서 조회한다. */
    private void signInToSchool(SignIn signIn, String owner, long generation, Runnable checkView) throws Exception {
        closeSchoolBrowser();
        schoolBrowser = new SchoolBrowser(null);
        AcademicStore.Snapshot snapshot;
        boolean rememberFailed;
        try {
            // 포털에 전달한 배열은 인증이 끝날 때 지워진다. 저장에 사용할 원본은 밖의 finally에서 지운다.
            schoolBrowser.signIn(signIn.account(), signIn.secret().clone());
            checkView.run();
            var account = preferences.forSchoolOwner(owner);
            snapshot = account.read();
            checkView.run();
            rememberFailed = !saveSchoolLoginPreference(signIn) && signIn.remember();
            schoolStore = account;
        } catch (Exception failure) {
            closeSchoolBrowser();
            throw failure;
        }
        var connection = new SchoolConnection(owner, schoolBrowser.session(), "");
        SwingUtilities.invokeLater(() -> {
            if (schoolGeneration != generation || quitting) return;
            keepSchoolSession = signIn.remember();
            showSchoolWorkspace(connection, snapshot);
            if (rememberFailed) dashboard.schoolError("자동 재로그인 정보를 저장하지 못했습니다. 연결이 만료되면 다시 로그인해 주세요.", false);
        });
    }

    private boolean saveSchoolLoginPreference(SignIn signIn) {
        try {
            // 다른 계정으로 로그인할 때 이전 계정의 세션과 자격 증명을 함께 정리한다.
            savedLogin.clear();
        } catch (IOException failure) {
            throw new IllegalStateException("이 PC에 저장된 학교 연결을 지우지 못했습니다.", failure);
        }
        if (!signIn.remember()) return true;
        try {
            savedLogin.saveCredentials(signIn.account(), signIn.secret());
            return true;
        } catch (IOException | RuntimeException | UnsatisfiedLinkError unavailable) {
            return false;
        }
    }

    /** 현재 계정의 결과에 한해 조회 완료 시각과 화면 데이터를 갱신한다. */
    private void applySchoolRefresh(SchoolSync.Request request, long generation, SyncResult result) {
        if (!finishSchoolSync(generation)) return;
        schoolSession = result.connection().session();
        schoolOwner = result.connection().owner();
        String name = result.connection().accountName();
        if (!name.isBlank()) dashboard.setSchoolAccountName(name);
        var attempt = new RefreshAttempt(System.currentTimeMillis(), result.complete());
        refreshed.put(request, attempt);
        if (request.scope() == SchoolSync.Scope.CALENDAR && attempt.complete()) {
            refreshed.put(SchoolSync.Request.page(SchoolSync.Scope.NOTICES), attempt);
        }
        dashboard.setSchoolBusy(false);
        apply(result.snapshot());
        if (!result.complete() && request.equals(dashboard.schoolRequest())) {
            dashboard.schoolError("일부 기록을 가져오지 못했습니다. 프로필에서 다시 갱신할 수 있습니다.", false);
        }
        followSchoolView(request);
    }

    /** 탭 변경으로 취소된 조회, 로그인 만료, 일시적인 조회 오류를 각각 처리한다. */
    private void reportSchoolRefreshFailure(SchoolSync.Request request, long generation, boolean manual, Throwable failure) {
        if (!finishSchoolSync(generation)) return;
        if (failure instanceof CancellationException) {
            dashboard.setSchoolBusy(false);
            loadSchoolView();
            return;
        }
        if (handleExpiredSession(failure)) return;
        dashboard.setSchoolBusy(false);
        String message = failure instanceof IllegalStateException ? failure.getMessage()
                : failure instanceof java.sql.SQLException ? "학사 기록을 로컬 데이터베이스에 저장하지 못했습니다."
                : "학교 기록을 가져오는 중 오류가 발생했습니다. 앱을 재실행한 뒤 다시 시도해 주세요.";
        dashboard.schoolError(message, manual);
        if (!(failure instanceof SchoolBrowser.RequestLimited)) followSchoolView(request);
    }

    private boolean finishSchoolSync(long generation) {
        syncing = false;
        if (schoolGeneration == generation) return true;
        dashboard.setSchoolBusy(false);
        return false;
    }

    private void followSchoolView(SchoolSync.Request completed) {
        if (!completed.equals(dashboard.schoolRequest())) loadSchoolView();
    }

    private void apply(AcademicStore.Snapshot snapshot) {
        data = snapshot;
        dashboard.setData(snapshot);
        updatePetBadge();
    }

    /** 오늘이 마감이고 아직 처리할 일이 남은 항목만 배지에 센다. */
    private void updatePetBadge() {
        if (pet == null || data == null) return;
        int count = !hasSchoolSession() ? 0 : (int) data.items().stream().filter(Item::needsAction)
                .filter(item -> item.due() != null && item.due().toLocalDate().equals(today())).count();
        pet.setDueCount(count);
    }

    void movePet(Point location) {
        run(() -> {
            preferences.setPetLocation(location.x, location.y);
            return null;
        }, unused -> {});
    }

    void openPetSettings() {
        if (pet == null || !hasSchoolSession()) return;
        openDashboard();
        dashboard.petSettings();
    }

    boolean isPetVisible() { return pet != null && pet.isVisible(); }

    void setPetVisible(boolean visible) {
        if (!hasSchoolSession()) return;
        pet.setVisible(visible);
        if (!visible && !dashboard.isVisible()) openDashboard();
        if (petEnabled == visible) return;
        petEnabled = visible;
        run(() -> { preferences.setPetVisible(visible); return null; }, ignored -> {});
    }

    int petSize() { return pet == null ? PetWindow.DEFAULT_SIZE : pet.getWidth(); }

    BufferedImage petPhoto() { return pet == null ? null : pet.photo(); }

    void resizePet(int size) {
        if (pet == null || size == pet.getWidth()) return;
        pet.resizeTo(size);
        Point location = pet.getLocation();
        run(() -> {
            preferences.setPetSize(size, location.x, location.y);
            return null;
        }, unused -> {});
    }

    /** Windows 파일 선택 창을 열고, 이미지 읽기와 DB 저장은 작업 스레드에 넘긴다. */
    void choosePhoto(Component owner, Runnable refreshPreview) {
        if (pet == null) return;
        Window window = SwingUtilities.getWindowAncestor(owner);
        FileDialog picker = window instanceof Dialog dialog
                ? new FileDialog(dialog, "펫 사진 선택", FileDialog.LOAD)
                : new FileDialog(dashboard, "펫 사진 선택", FileDialog.LOAD);
        java.io.File[] files;
        try {
            picker.setVisible(true);
            files = picker.getFiles();
        } finally {
            picker.dispose();
        }
        if (files.length == 0) return;
        Path selected = files[0].toPath();
        run(() -> {
            BufferedImage thumb = readPhoto(selected);
            var bytes = new ByteArrayOutputStream();
            ImageIO.write(thumb, "png", bytes);
            preferences.setPetImage(bytes.toByteArray());
            return thumb;
        }, image -> {
            pet.setPhoto(image);
            refreshPreview.run();
        });
    }

    void resetPhoto(Runnable refreshPreview) {
        if (pet == null) return;
        run(() -> {
            preferences.setPetImage(null);
            return null;
        }, unused -> {
            pet.setPhoto(null);
            refreshPreview.run();
        });
    }

    /** 큰 이미지는 디코딩 단계에서 샘플링해 메모리 사용량을 줄이고, 펫에 필요한 크기로 축소한다. */
    static BufferedImage readPhoto(Path selected) throws IOException {
        if (Files.size(selected) > 25L * 1024 * 1024) throw new IOException("25MB 이하의 이미지를 선택해 주세요.");
        try (var input = ImageIO.createImageInputStream(selected.toFile())) {
            if (input == null) throw new IOException("이미지를 열 수 없습니다.");
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("지원하는 이미지 형식이 아닙니다.");
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width > 30_000 || height > 30_000) throw new IOException("이미지 크기가 너무 큽니다.");
                int sampling = Math.max(1, Math.max(width, height) / 256);
                ImageReadParam params = reader.getDefaultReadParam();
                params.setSourceSubsampling(sampling, sampling, 0, 0);
                BufferedImage decoded = reader.read(0, params);
                double scale = Math.min(1, 256.0 / Math.max(decoded.getWidth(), decoded.getHeight()));
                BufferedImage thumbnail = new BufferedImage(Math.max(1, (int) (decoded.getWidth() * scale)),
                        Math.max(1, (int) (decoded.getHeight() * scale)), BufferedImage.TYPE_INT_ARGB);
                Graphics2D pen = thumbnail.createGraphics();
                pen.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                pen.drawImage(decoded, 0, 0, thumbnail.getWidth(), thumbnail.getHeight(), null);
                pen.dispose();
                return thumbnail;
            } finally {
                reader.dispose();
            }
        }
    }

    /** 대시보드가 이미 앞에 있으면 현재 화면을 유지하고, 필요한 경우에만 달력을 연다. */
    void openCalendarFromPet() {
        if (quitting || !hasSchoolSession() || (dashboard.isVisible() && dashboard.isActive())) return;
        dashboard.selectCalendar();
        openDashboard();
    }

    private void openDashboard() {
        dashboard.setState(Frame.NORMAL);
        dashboard.setVisible(true);
        dashboard.toFront();
        dashboard.requestFocus();
        loadSchoolView();
    }

    /** 창을 먼저 닫고 연결 저장과 브라우저 종료를 학교 작업 큐의 마지막에 처리한다. */
    void exit() {
        if (quitting) return;
        quitting = true;
        syncTimer.stop();
        if (pet != null) pet.dispose();
        dashboard.dispose();
        schoolGeneration++;
        String owner = schoolOwner;
        String session = keepSchoolSession ? schoolSession : null;
        school.execute(() -> {
            try {
                if (session != null && SavedSchoolLogin.supported()) {
                    // A failed school request can change the browser's cookies before it returns.
                    savedLogin.saveSession(new SavedSchoolLogin.Session(owner, session));
                }
            } catch (IOException | RuntimeException | UnsatisfiedLinkError failure) {
                System.err.println("학교 연결을 저장하지 못했습니다.");
            } finally {
                database.shutdown();
                closeSchoolConnections();
            }
        });
        school.shutdown();
    }
}
