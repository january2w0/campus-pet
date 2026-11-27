package campuspet;

import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Crypt32Util;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

import static com.sun.jna.platform.win32.WinCrypt.CRYPTPROTECT_UI_FORBIDDEN;

final class SavedSchoolLogin {
    record Entry(String account, char[] secret) {}

    private final Path file;

    SavedSchoolLogin(Path database) {
        file = database.toAbsolutePath().resolveSibling(database.getFileName() + ".login");
    }

    static boolean supported() { return Platform.isWindows(); }

    boolean exists() { return supported() && Files.isRegularFile(file); }

    void save(Entry entry) throws IOException {
        ByteBuffer plain = ByteBuffer.allocate(Integer.BYTES + Character.BYTES * (entry.account().length() + entry.secret().length));
        plain.putInt(entry.account().length());
        for (int index = 0; index < entry.account().length(); index++) plain.putChar(entry.account().charAt(index));
        for (char character : entry.secret()) plain.putChar(character);
        try {
            byte[] encrypted = Crypt32Util.cryptProtectData(plain.array(), CRYPTPROTECT_UI_FORBIDDEN);
            Path temporary = Files.createTempFile(file.getParent(), "campus-login-", ".tmp");
            try {
                Files.write(temporary, encrypted);
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        } finally {
            Arrays.fill(plain.array(), (byte) 0);
        }
    }

    Entry load() throws IOException {
        if (!exists() || Files.size(file) > 65_536) throw new IOException("저장된 계정을 읽을 수 없습니다.");
        byte[] plain = Crypt32Util.cryptUnprotectData(Files.readAllBytes(file), CRYPTPROTECT_UI_FORBIDDEN);
        try {
            if (plain.length < Integer.BYTES || plain.length % Character.BYTES != 0) {
                throw new IOException("저장된 계정을 읽을 수 없습니다.");
            }
            ByteBuffer data = ByteBuffer.wrap(plain);
            int length = data.getInt();
            int characters = data.remaining() / Character.BYTES;
            if (length <= 0 || length >= characters) throw new IOException("저장된 계정을 읽을 수 없습니다.");
            StringBuilder account = new StringBuilder(length);
            for (int index = 0; index < length; index++) account.append(data.getChar());
            char[] secret = new char[characters - length];
            for (int index = 0; index < secret.length; index++) secret[index] = data.getChar();
            return new Entry(account.toString(), secret);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    void forget() throws IOException { Files.deleteIfExists(file); }
}
