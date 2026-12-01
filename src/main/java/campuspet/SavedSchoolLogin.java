package campuspet;

import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Crypt32Util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

import static com.sun.jna.platform.win32.WinCrypt.CRYPTPROTECT_UI_FORBIDDEN;

/** Windows 사용자 범위의 DPAPI로 브라우저 연결 상태를 암호화해 보관한다. */
final class SavedSchoolLogin {
    record Session(String owner, String browserState) {}

    private final Path legacyCredentials;
    private final Path sessionFile;

    SavedSchoolLogin(Path database) {
        Path absolute = database.toAbsolutePath();
        legacyCredentials = absolute.resolveSibling(database.getFileName() + ".login");
        sessionFile = absolute.resolveSibling(database.getFileName() + ".session");
    }

    static boolean supported() { return Platform.isWindows(); }

    boolean hasSession() { return supported() && Files.isRegularFile(sessionFile); }

    /** 계정 식별자와 브라우저 상태를 저장한다. 암호화에 사용한 평문 바이트 배열은 지운다. */
    void saveSession(Session session) throws IOException {
        byte[] plain = (session.owner() + "\n" + session.browserState()).getBytes(StandardCharsets.UTF_8);
        try {
            writeProtected(sessionFile, plain);
            Files.deleteIfExists(legacyCredentials);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    /** 현재 Windows 사용자로 복호화하고 계정 식별자와 세션 데이터의 형식을 검증한다. */
    Session loadSession() throws IOException {
        if (!hasSession() || Files.size(sessionFile) > 2 * 1024 * 1024) throw new IOException("저장된 학교 연결을 읽을 수 없습니다.");
        byte[] plain = Crypt32Util.cryptUnprotectData(Files.readAllBytes(sessionFile), CRYPTPROTECT_UI_FORBIDDEN);
        try {
            String[] fields = new String(plain, StandardCharsets.UTF_8).split("\n", 2);
            if (fields.length != 2 || !fields[0].matches("[0-9a-f]{64}") || fields[1].isBlank()) {
                throw new IOException("저장된 학교 연결을 읽을 수 없습니다.");
            }
            return new Session(fields[0], fields[1]);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    /** 저장 연결 및 이전 형식의 파일을 함께 제거한다. */
    void clear() throws IOException {
        Files.deleteIfExists(sessionFile);
        Files.deleteIfExists(legacyCredentials);
    }

    /** 암호화한 내용을 임시 파일에 기록한 뒤 교체해, 저장이 중간에 실패해도 이전 파일을 보호한다. */
    private static void writeProtected(Path target, byte[] plain) throws IOException {
        byte[] encrypted = Crypt32Util.cryptProtectData(plain, CRYPTPROTECT_UI_FORBIDDEN);
        Path temporary = Files.createTempFile(target.getParent(), "campus-auth-", ".tmp");
        try {
            Files.write(temporary, encrypted);
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
