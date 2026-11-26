package campuspet;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.plaf.basic.BasicFileChooserUI;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import static campuspet.AcademicData.*;

public final class CampusPet {
    @FunctionalInterface
    private interface Task<T> { T run() throws Exception; }

    @FunctionalInterface
    private interface Write { void run() throws Exception; }

    private final ExecutorService database = Executors.newSingleThreadExecutor(task -> new Thread(task, "campus-pet-data"));
    private AcademicStore store;
    private Dashboard dashboard;
    private PetWindow pet;
    private AcademicStore.Snapshot data;
    private String schoolSession;
    private String schoolOwner;
    private boolean syncing;
    private boolean quitting;
    private final Timer syncTimer = new Timer(20 * 60 * 1000, event -> syncSchool(null, null, false));

    public static void main(String[] arguments) {
        var options = Arrays.asList(arguments);
        int index = options.indexOf("--data");
        if (index == arguments.length - 1 && index >= 0) throw new IllegalArgumentException("--data 뒤에 DB 경로가 필요합니다.");
        Path file = index >= 0 ? Path.of(arguments[index + 1]) : dataPath();
        SwingUtilities.invokeLater(() -> {
            Theme.setup();
            new CampusPet().start(file, options.contains("--open"));
        });
    }

    private static Path dataPath() {
        String appData = System.getenv("LOCALAPPDATA");
        Path directory = appData == null ? Path.of(System.getProperty("user.home"), ".campus-pet")
                : Path.of(appData, "CampusPet");
        return directory.resolve("campus.db");
    }

    private void start(Path file, boolean openCalendar) {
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
            apply(snapshot);
            pet.setVisible(true);
            if (openCalendar || snapshot.courses().isEmpty()) openDashboard();
        });
    }

    private record Startup(AcademicStore.Snapshot snapshot, BufferedImage photo) {}

    private record SyncResult(AcademicStore.Snapshot snapshot, String owner, String session) {}

    private <T> void run(Task<T> task, Consumer<T> callback) {
        run(task, callback, failure -> {
            dashboard.setStatus("작업을 완료하지 못했습니다.");
            AppDialog.message(dashboard, "작업을 완료하지 못했습니다", failure.getMessage());
        });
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

    void syncSchool(String account, char[] secret) { syncSchool(account, secret, true); }

    boolean hasSchoolSession() { return schoolSession != null; }

    private void syncSchool(String account, char[] secret, boolean manual) {
        if (data == null || syncing || quitting || secret == null && schoolSession == null) {
            if (secret != null) Arrays.fill(secret, '\0');
            return;
        }
        if (secret != null && (account.isBlank() || secret.length == 0)) {
            Arrays.fill(secret, '\0');
            AppDialog.message(dashboard, "학교 연결", "학번과 비밀번호를 입력해 주세요.");
            return;
        }
        String savedSession = secret == null ? schoolSession : null;
        String savedOwner = schoolOwner;
        syncing = true;
        dashboard.setSchoolBusy(true);
        dashboard.setStatus("학교 연결을 준비하는 중…");
        run(() -> {
            try {
                String owner = secret == null ? savedOwner : HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(account.getBytes(StandardCharsets.UTF_8)));
                store.verifyOwner(owner);
                SchoolSync.Download download = SchoolSync.read(account, secret, savedSession,
                        text -> SwingUtilities.invokeLater(() -> { if (syncing) dashboard.setStatus(text); }));
                int warnings = download.warnings().size();
                String summary = "e-Class " + download.courses().size() + "과목 · " + download.items().size() + "개 갱신"
                        + (warnings > 0 ? " · 일부 화면 확인 필요(" + warnings + ")" : "")
                        + (download.electronicAttendance().isEmpty() ? " · 전자출결 연결 대기"
                        : " · 전자출결 " + download.electronicAttendance().size() + "과목");
                store.importSchool(download, owner, summary);
                return new SyncResult(store.read(), owner, download.session());
            } finally {
                if (secret != null) Arrays.fill(secret, '\0');
            }
        }, result -> {
            syncing = false;
            schoolSession = result.session();
            schoolOwner = result.owner();
            dashboard.setSchoolBusy(false);
            apply(result.snapshot());
            syncTimer.restart();
        }, failure -> {
            syncing = false;
            dashboard.setSchoolBusy(false);
            String message = failure instanceof IllegalStateException ? failure.getMessage() : "학교 기록을 저장하지 못했습니다.";
            if (secret == null && message.contains("로그인 세션")) {
                schoolSession = null;
                syncTimer.stop();
            }
            dashboard.setStatus(message);
            if (manual) AppDialog.message(dashboard, "학교 연결", message);
        });
    }

    private void apply(AcademicStore.Snapshot snapshot) {
        data = snapshot;
        dashboard.setData(snapshot);
        updatePetBadge();
    }

    void updatePetBadge() {
        if (pet == null || data == null) return;
        int count = (int) data.items().stream().filter(Item::needsAction)
                .filter(item -> item.due() != null && item.due().toLocalDate().equals(today())).count();
        pet.setDueCount(count);
    }

    private void change(Write action, String status) {
        if (data == null) return;
        run(() -> {
            action.run();
            return store.read();
        }, snapshot -> {
            apply(snapshot);
            dashboard.setStatus(status);
        });
    }

    void save(Course course) { change(() -> store.save(course), "과목을 저장했습니다."); }
    void save(Attendance mark) { change(() -> store.save(mark), "출결 기록을 저장했습니다."); }
    void save(Item item) { change(() -> store.save(item), "항목을 저장했습니다."); }

    void delete(Item item) {
        if (AppDialog.confirmDelete(dashboard, item.title())) change(() -> store.delete(item), "항목을 삭제했습니다.");
    }

    void movePet(Point location) {
        run(() -> {
            store.setPetLocation(location.x, location.y);
            return null;
        }, unused -> {});
    }

    void openPetSettings() {
        if (pet == null) return;
        openDashboard();
        dashboard.petSettings();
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
        JFileChooser picker = new JFileChooser();
        picker.setFileFilter(new FileNameExtensionFilter("이미지 (PNG, JPG, GIF, BMP)", "png", "jpg", "jpeg", "gif", "bmp"));
        picker.setControlButtonsAreShown(false);
        picker.setBackground(Theme.SURFACE);
        var popup = new AppDialog(owner, "펫 사진 선택", 700, picker);
        Path[] chosen = {null};
        picker.addActionListener(event -> {
            if (JFileChooser.APPROVE_SELECTION.equals(event.getActionCommand()) && picker.getSelectedFile() != null) {
                chosen[0] = picker.getSelectedFile().toPath();
                popup.dispose();
            } else if (JFileChooser.CANCEL_SELECTION.equals(event.getActionCommand())) {
                popup.dispose();
            }
        });
        JButton use = Theme.primary("사진 적용", () -> {
            if (picker.getUI() instanceof BasicFileChooserUI ui) {
                ui.getApproveSelectionAction().actionPerformed(new ActionEvent(picker, ActionEvent.ACTION_PERFORMED,
                        JFileChooser.APPROVE_SELECTION));
            } else {
                picker.approveSelection();
            }
        });
        popup.actions(Theme.row(0), use, popup.closeButton("취소"), use);
        popup.open(picker);
        Path selected = chosen[0];
        if (selected == null) return;
        run(() -> {
            BufferedImage thumb = readPhoto(selected);
            var bytes = new ByteArrayOutputStream();
            ImageIO.write(thumb, "png", bytes);
            store.setPetImage(bytes.toByteArray());
            return thumb;
        }, image -> {
            pet.setPhoto(image);
            refreshPreview.run();
            dashboard.setStatus("펫 사진을 바꿨습니다.");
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
            dashboard.setStatus("기본 캐릭터로 바꿨습니다.");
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

    void browse(String destination) {
        try {
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                throw new IOException("기본 브라우저를 열 수 없습니다.");
            }
            Desktop.getDesktop().browse(schoolLink(destination));
        } catch (IOException | IllegalArgumentException failure) {
            AppDialog.message(dashboard, "학교 페이지 열기", failure.getMessage());
        }
    }

    static URI schoolLink(String value) {
        URI url = URI.create(value);
        String host = url.getHost() == null ? "" : url.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equalsIgnoreCase(url.getScheme()) || url.getUserInfo() != null
                || !(host.equals("tukorea.ac.kr") || host.endsWith(".tukorea.ac.kr"))) {
            throw new IllegalArgumentException("한국공학대 HTTPS 주소를 입력해 주세요.");
        }
        return url;
    }

    void toggleDashboard() {
        if (dashboard.isVisible() && dashboard.isActive()) dashboard.setVisible(false);
        else openCalendar();
    }

    void openCalendar() {
        dashboard.selectCalendar();
        openDashboard();
    }

    void openDashboard() {
        dashboard.setState(Frame.NORMAL);
        dashboard.setVisible(true);
        dashboard.toFront();
        dashboard.requestFocus();
    }

    void exit() {
        if (quitting) return;
        quitting = true;
        syncTimer.stop();
        if (pet != null) pet.dispose();
        dashboard.dispose();
        database.shutdown();
    }
}
