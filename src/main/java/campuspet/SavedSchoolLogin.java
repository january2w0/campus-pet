package campuspet;

import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Crypt32Util;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

import static com.sun.jna.platform.win32.WinCrypt.CRYPTPROTECT_UI_FORBIDDEN;

/** Windows 사용자 범위의 DPAPI로 학교 연결과 사용자가 저장을 선택한 로그인 정보를 보호한다. */
final class SavedSchoolLogin {
    record Session(String owner, String browserState) {}

    record Credentials(String account, char[] secret) implements AutoCloseable {
        @Override public void close() { Arrays.fill(secret, '\0'); }
    }

    private final Path legacyCredentials;
    private final Path sessionFile;
    private final Path credentialsFile;

    SavedSchoolLogin(Path database) {
        Path absolute = database.toAbsolutePath();
        legacyCredentials = absolute.resolveSibling(database.getFileName() + ".login");
        sessionFile = absolute.resolveSibling(database.getFileName() + ".session");
        credentialsFile = absolute.resolveSibling(database.getFileName() + ".remember");
    }

    static boolean supported() { return Platform.isWindows(); }

    boolean hasSession() { return supported() && Files.isRegularFile(sessionFile); }

    boolean hasCredentials() { return supported() && Files.isRegularFile(credentialsFile); }

    /** 평문 비밀번호를 문자열로 만들지 않고 암호화한 뒤 버퍼를 비운다. */
    void saveCredentials(String account, char[] secret) throws IOException {
        ByteBuffer plain = ByteBuffer.allocate(Integer.BYTES + Character.BYTES * (account.length() + secret.length));
        plain.putInt(account.length()).asCharBuffer().put(account).put(secret);
        try {
            writeProtected(credentialsFile, plain.array());
        } finally {
            Arrays.fill(plain.array(), (byte) 0);
        }
    }

    Credentials loadCredentials() throws IOException {
        if (!hasCredentials() || Files.size(credentialsFile) > 65_536) {
            throw new IOException("저장된 학교 계정을 읽을 수 없습니다.");
        }
        byte[] plain = Crypt32Util.cryptUnprotectData(Files.readAllBytes(credentialsFile), CRYPTPROTECT_UI_FORBIDDEN);
        try {
            if (plain.length < Integer.BYTES || plain.length % Character.BYTES != 0) {
                throw new IOException("저장된 학교 계정 형식이 올바르지 않습니다.");
            }
            ByteBuffer data = ByteBuffer.wrap(plain);
            int length = data.getInt();
            var chars = data.asCharBuffer();
            if (length <= 0 || length >= chars.remaining()) {
                throw new IOException("저장된 학교 계정 형식이 올바르지 않습니다.");
            }
            var account = chars.slice(0, length).toString();
            chars.position(length);
            char[] secret = new char[chars.remaining()];
            chars.get(secret);
            return new Credentials(account, secret);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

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

    void clearSession() throws IOException {
        Files.deleteIfExists(sessionFile);
    }

    /** 로그아웃하면 자동 재인증에 쓰는 비밀번호까지 삭제한다. */
    void clear() throws IOException {
        try {
            Files.deleteIfExists(credentialsFile);
        } finally {
            try { clearSession(); }
            finally { Files.deleteIfExists(legacyCredentials); }
        }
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
