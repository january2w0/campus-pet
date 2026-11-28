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
import java.util.function.BooleanSupplier;

import static campuspet.AcademicData.*;
import campuspet.school.SchoolBrowser;

public final class CampusPet {
    @FunctionalInterface
    private interface Save<I, O> { O apply(I input) throws Exception; }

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

    private void restoreSchoolSession() {
        if (!savedLogin.hasSession()) return;
        syncing = true;
        dashboard.setSchoolBusy(true);
        dashboard.schoolProgress("저장된 학교 연결을 확인하는 중…");
        run(school, () -> {
            var saved = savedLogin.loadSession();
            var account = preferences.forSchoolOwner(saved.owner());
            schoolBrowser = new SchoolBrowser(saved.browserState());
            try {
                schoolBrowser.openClassHome();
                var connection = new SchoolConnection(saved.owner(), schoolBrowser.session(), schoolBrowser.accountName());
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
            if (!handleExpiredSession(failure)) {
                dashboard.schoolError("저장된 학교 연결을 복원하지 못했습니다. 학교 계정으로 로그인해 주세요.", false);
            }
        });
    }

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

    // Commit in database order before the browser starts its next lookup.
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

    void loadSchoolDetail(Item item, BooleanSupplier dialogOpen, Consumer<Item> onLoaded, Consumer<String> onFailed) {
        if (!hasSchoolSession() || quitting) return;
        String session = schoolSession;
        String owner = schoolOwner;
        long generation = schoolGeneration;
        AcademicStore account = schoolStore;
        fetchAndSave(() -> {
            if (schoolGeneration != generation || !dialogOpen.getAsBoolean()) throw new CancellationException();
            Item latest = account.latestItem(item.id());
            if (recentSchoolDetail(latest) != null) return detailReads.get(item.id());
            long requestedAt = System.nanoTime();
            if (schoolBrowser == null) schoolBrowser = new SchoolBrowser(session);
            return new DetailRead(SchoolSync.readDetail(schoolBrowser, latest), generation, requestedAt);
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
        openSchoolPage("학교 원본을 여는 중…", page -> SchoolSync.openOriginal(page, latest));
    }

    private void openSchoolPage(String progress, Consumer<Page> open) {
        if (!hasSchoolSession() || quitting) return;
        String session = schoolSession;
        long generation = schoolGeneration;
        pendingSchoolPages++;
        if (!syncing) dashboard.schoolProgress(progress);
        run(school, () -> {
            if (schoolGeneration != generation) throw new CancellationException();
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
        schoolGeneration++;
        clearSchoolSession();
        dashboard.showLogin();
        dashboard.setSchoolBusy(syncing);
        if (syncing) dashboard.schoolProgress("이전 갱신을 종료하는 중…");
        try {
            savedLogin.clear();
        } catch (IOException failure) {
            dashboard.schoolError("이 PC에 저장된 학교 연결을 지우지 못했습니다.", false);
        }
    }

    private boolean handleExpiredSession(Throwable failure) {
        if (!(failure instanceof SchoolBrowser.SessionExpired)) return false;
        logoutSchool();
        if (!dashboard.isVisible()) openDashboard();
        dashboard.schoolError(failure.getMessage(), false);
        return true;
    }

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
                String owner = signingIn ? HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(signIn.account().getBytes(StandardCharsets.UTF_8))) : savedOwner;
                if (signingIn) {
                    try {
                        savedLogin.clear();
                    } catch (IOException failure) {
                        throw new IllegalStateException("이 PC에 저장된 학교 연결을 지우지 못했습니다.", failure);
                    }
                    closeSchoolBrowser();
                    schoolBrowser = new SchoolBrowser(null);
                    AcademicStore.Snapshot snapshot;
                    try {
                        schoolBrowser.signIn(signIn.account(), signIn.secret());
                        checkView.run();
                        var account = preferences.forSchoolOwner(owner);
                        snapshot = account.read();
                        checkView.run();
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
                    });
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
        }, result -> {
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
        }, failure -> {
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
        });
        return true;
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
                    String latest = schoolBrowser == null ? session : schoolBrowser.session();
                    savedLogin.saveSession(new SavedSchoolLogin.Session(owner, latest));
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
