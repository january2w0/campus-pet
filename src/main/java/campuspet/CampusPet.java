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
    private interface Task<T> { T run() throws Exception; }

    private final ExecutorService database = Executors.newSingleThreadExecutor(task -> new Thread(task, "campus-pet-data"));
    private AcademicStore store;
    private Dashboard dashboard;
    private PetWindow pet;
    private SavedSchoolLogin savedLogin;
    private AcademicStore.Snapshot data;
    private String schoolSession;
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
            store = new AcademicStore(file);
            AcademicStore.Snapshot snapshot = store.read();
            byte[] image = snapshot.pet().image();
            BufferedImage restored = image == null ? null : ImageIO.read(new ByteArrayInputStream(image));
            return new Startup(snapshot, restored);
        }, loaded -> {
            AcademicStore.Snapshot snapshot = loaded.snapshot();
            pet = new PetWindow(this);
            pet.resizeTo(snapshot.pet().size());
            pet.place(snapshot.pet().x(), snapshot.pet().y());
            pet.setPhoto(loaded.photo());
            petEnabled = snapshot.pet().visible();
            data = snapshot;
            dashboard.showLogin();
            openDashboard();
        });
    }

    private record Startup(AcademicStore.Snapshot snapshot, BufferedImage photo) {}

    private record SignIn(Task<SavedSchoolLogin.Entry> load, boolean remember) {}

    private record DetailRead(Item item, long generation, long requestedAt) {}

    private record RefreshAttempt(long finishedAt, boolean complete) {}

    private record SyncResult(AcademicStore.Snapshot snapshot, String owner, String session,
                              boolean complete, boolean saveFailed) {}

    private <T> void run(Task<T> task, Consumer<T> callback) {
        run(task, callback, failure -> AppDialog.message(dashboard, "작업을 완료하지 못했습니다", failure.getMessage()));
    }

    private <T> void run(Task<T> task, Consumer<T> callback, Consumer<Throwable> onFailure) {
        if (quitting) return;
        database.execute(new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception { return task.run(); }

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
        });
    }

    void signIn(String account, char[] secret, boolean remember) {
        var credentials = new SavedSchoolLogin.Entry(account, secret);
        if (!syncSchool(new SignIn(() -> credentials, remember), true)) Arrays.fill(secret, '\0');
    }

    void signInSaved() { syncSchool(new SignIn(this::readSavedLogin, false), true); }

    void refreshSchool() {
        if (syncSchool(null, true)) detailsValidAfter = System.nanoTime();
    }

    boolean hasSavedLogin() { return savedLogin.exists(); }

    void forgetSavedLogin() {
        run(() -> { savedLogin.forget(); return null; }, ignored -> dashboard.updateSavedLogin());
    }

    private SavedSchoolLogin.Entry readSavedLogin() {
        try { return savedLogin.load(); }
        catch (IOException | RuntimeException | UnsatisfiedLinkError failure) {
            throw new IllegalStateException("저장된 계정을 읽을 수 없습니다. 학번과 비밀번호를 다시 입력해 주세요.");
        }
    }

    boolean hasSchoolSession() { return schoolSession != null; }

    boolean isSyncingSchool() { return syncing; }

    boolean loadedSchool(SchoolSync.Request request) {
        RefreshAttempt attempt = refreshed.get(request);
        return attempt != null && attempt.complete();
    }

    void saveAttendanceRules(String courseId, AttendanceRules rules) {
        String owner = schoolOwner;
        updateLocalRecords(() -> {
            store.saveAttendanceRules(courseId, rules, owner);
            return store.read();
        }, () -> {});
    }

    void savePersonalSchedule(Item item, Runnable onSaved) {
        String owner = schoolOwner;
        updateLocalRecords(() -> {
            store.savePersonalSchedule(item, owner);
            return store.read();
        }, onSaved);
    }

    void deletePersonalSchedule(Item item) {
        String owner = schoolOwner;
        updateLocalRecords(() -> {
            store.deletePersonalSchedule(item, owner);
            return store.read();
        }, () -> {});
    }

    private void updateLocalRecords(Task<AcademicStore.Snapshot> task, Runnable onSaved) {
        if (!hasSchoolSession()) return;
        long generation = schoolGeneration;
        run(() -> {
            if (schoolGeneration != generation) throw new CancellationException();
            return task.run();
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
        if (request == null) return;
        visibleRequest = request;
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
        run(() -> {
            if (schoolGeneration != generation || !dialogOpen.getAsBoolean()) throw new CancellationException();
            Item latest = store.latestItem(item.id());
            if (recentSchoolDetail(latest) != null) return latest;
            long requestedAt = System.nanoTime();
            if (schoolBrowser == null) schoolBrowser = new SchoolBrowser(session);
            Item updated = switch (latest.kind()) {
                case ASSIGNMENT -> SchoolSync.readAssignment(schoolBrowser, latest);
                case EXAM -> SchoolSync.readExam(schoolBrowser, latest);
                case NOTICE -> SchoolSync.readNotice(schoolBrowser, latest);
                case VIDEO -> throw new IllegalArgumentException("온라인 강의는 영상 플레이어에서 엽니다.");
            };
            if (schoolGeneration != generation) throw new CancellationException();
            Item saved = store.saveSchoolDetail(updated, owner);
            detailReads.put(item.id(), new DetailRead(saved, generation, requestedAt));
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
        run(() -> {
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

    void schoolWindowHidden() {
        if (dashboard.isVisible()) return;
        visibleRequest = null;
        if (!syncing && !quitting) database.execute(() -> {
            if (visibleRequest == null) closeSchoolBrowser();
        });
    }

    void logoutSchool() {
        schoolGeneration++;
        clearSchoolSession();
        updatePetBadge();
        dashboard.setSchoolBusy(syncing);
        dashboard.showLogin();
        dashboard.schoolProgress(syncing ? "이전 갱신을 종료하는 중…" : " ");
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
        schoolOwner = null;
        visibleRequest = null;
        pet.setVisible(false);
        refreshed.clear();
        detailReads.clear();
        syncTimer.stop();
        database.execute(this::closeSchoolConnections);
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
        if (data == null || request == null || syncing || quitting || !signingIn && schoolSession == null) {
            return false;
        }
        String savedSession = signingIn ? null : schoolSession;
        String savedOwner = schoolOwner;
        long generation = schoolGeneration;
        visibleRequest = request;
        Runnable checkView = () -> {
            SchoolSync.Request current = visibleRequest;
            if (schoolGeneration != generation || current == null || !signingIn && !request.equals(current)) {
                throw new CancellationException();
            }
        };
        syncing = true;
        dashboard.setSchoolBusy(true);
        dashboard.schoolProgress("학교 연결을 준비하는 중…");
        run(() -> {
            SavedSchoolLogin.Entry login = null;
            boolean saveFailed = false;
            try {
                if (signingIn) login = signIn.load().run();
                String owner = login == null ? savedOwner : HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(login.account().getBytes(StandardCharsets.UTF_8)));
                if (login != null) {
                    store.verifyOwner(owner);
                    boolean remember = signIn.remember();
                    closeSchoolBrowser();
                    schoolBrowser = new SchoolBrowser(null);
                    try {
                        schoolBrowser.signIn(login.account(), remember ? login.secret().clone() : login.secret());
                    } catch (RuntimeException failure) {
                        closeSchoolBrowser();
                        throw failure;
                    }
                    if (schoolGeneration != generation) throw new CancellationException();
                    if (remember && SavedSchoolLogin.supported()) {
                        try { savedLogin.save(login); }
                        catch (IOException | RuntimeException | UnsatisfiedLinkError failure) { saveFailed = true; }
                    }
                    Arrays.fill(login.secret(), '\0');
                    String session = schoolBrowser.session();
                    SwingUtilities.invokeLater(() -> {
                        if (schoolGeneration != generation || quitting) return;
                        schoolSession = session;
                        schoolOwner = owner;
                        dashboard.setSchoolBusy(true);
                        apply(data);
                        dashboard.schoolAuthenticated();
                        pet.setVisible(petEnabled);
                        syncTimer.restart();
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
                String session = schoolBrowser.session();
                store.importSchool(download, owner);
                return new SyncResult(store.read(), owner, session, download.warnings().isEmpty(), saveFailed);
            } finally {
                if (login != null) Arrays.fill(login.secret(), '\0');
            }
        }, result -> {
            if (!finishSchoolSync(generation)) return;
            schoolSession = result.session();
            schoolOwner = result.owner();
            refreshed.put(request, new RefreshAttempt(System.currentTimeMillis(), result.complete()));
            dashboard.setSchoolBusy(false);
            apply(result.snapshot());
            if (!result.complete() && request.equals(dashboard.schoolRequest())) {
                dashboard.schoolError("일부 기록을 가져오지 못했습니다. 프로필에서 다시 갱신할 수 있습니다.", false);
            }
            if (result.saveFailed()) dashboard.schoolError("이 Windows 사용자에게 학교 계정을 저장하지 못했습니다.", false);
            followSchoolView(request);
        }, failure -> {
            if (!finishSchoolSync(generation)) return;
            if (failure instanceof CancellationException) {
                dashboard.setSchoolBusy(false);
                if (dashboard.isVisible()) loadSchoolView();
                else schoolWindowHidden();
                return;
            }
            if (handleExpiredSession(failure)) return;
            dashboard.setSchoolBusy(false);
            String message = failure instanceof IllegalStateException ? failure.getMessage()
                    : failure instanceof java.sql.SQLException ? "학사 기록을 로컬 데이터베이스에 저장하지 못했습니다."
                    : "학교 기록을 가져오는 중 오류가 발생했습니다. 앱을 재실행한 뒤 다시 시도해 주세요.";
            dashboard.schoolError(message, manual);
            if (failure instanceof SchoolBrowser.RequestLimited) {
                if (!dashboard.isVisible()) schoolWindowHidden();
            } else followSchoolView(request);
        });
        return true;
    }

    private boolean finishSchoolSync(long generation) {
        syncing = false;
        if (schoolGeneration == generation) return true;
        dashboard.setSchoolBusy(false);
        dashboard.schoolProgress(" ");
        return false;
    }

    private void followSchoolView(SchoolSync.Request completed) {
        if (!dashboard.isVisible()) schoolWindowHidden();
        else if (!completed.equals(dashboard.schoolRequest())) loadSchoolView();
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
            store.setPetLocation(location.x, location.y);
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
        if (!hasSchoolSession() || petEnabled == visible) return;
        petEnabled = visible;
        pet.setVisible(visible);
        if (!visible && !dashboard.isVisible()) openDashboard();
        run(() -> { store.setPetVisible(visible); return null; }, ignored -> {});
    }

    int petSize() { return pet == null ? PetWindow.DEFAULT_SIZE : pet.getWidth(); }

    BufferedImage petPhoto() { return pet == null ? null : pet.photo(); }

    void resizePet(int size) {
        if (pet == null || size == pet.getWidth()) return;
        pet.resizeTo(size);
        Point location = pet.getLocation();
        run(() -> {
            store.setPetSize(size, location.x, location.y);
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
            store.setPetImage(bytes.toByteArray());
            return thumb;
        }, image -> {
            pet.setPhoto(image);
            refreshPreview.run();
        });
    }

    void resetPhoto(Runnable refreshPreview) {
        if (pet == null) return;
        run(() -> {
            store.setPetImage(null);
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

    void toggleDashboard() {
        if (dashboard.isVisible() && dashboard.isActive()) dashboard.setVisible(false);
        else {
            if (hasSchoolSession()) dashboard.selectCalendar();
            openDashboard();
        }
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
        database.execute(this::closeSchoolConnections);
        database.shutdown();
    }
}
