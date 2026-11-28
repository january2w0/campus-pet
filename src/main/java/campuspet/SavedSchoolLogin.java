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

    void saveSession(Session session) throws IOException {
        byte[] plain = (session.owner() + "\n" + session.browserState()).getBytes(StandardCharsets.UTF_8);
        try {
            writeProtected(sessionFile, plain);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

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

    void clear() throws IOException {
        Files.deleteIfExists(sessionFile);
        Files.deleteIfExists(legacyCredentials);
    }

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
