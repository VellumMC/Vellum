package vellum.installer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

final class Fs {
    private Fs() {
    }

    static MessageDigest digest(String alg) {
        try {
            return MessageDigest.getInstance(alg);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String hex(String alg, byte[] data) {
        return HexFormat.of().formatHex(digest(alg).digest(data));
    }

    static String hex(String alg, Path file) throws IOException {
        MessageDigest d = digest(alg);
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                d.update(buf, 0, n);
            }
        }
        return HexFormat.of().formatHex(d.digest());
    }

    static Path temp(Path dest) throws IOException {
        Path dir = dest.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, "." + dest.getFileName() + ".", ".part");
        try {
            Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-r--r--"));
        } catch (UnsupportedOperationException ignored) {
        }
        return tmp;
    }

    static void move(Path tmp, Path dest) throws IOException {
        try {
            Files.move(tmp, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static void write(Path dest, byte[] data) throws IOException {
        Path tmp = temp(dest);
        try {
            Files.write(tmp, data);
            move(tmp, dest);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static void copy(Path from, Path dest) throws IOException {
        Path tmp = temp(dest);
        try {
            Files.copy(from, tmp, StandardCopyOption.REPLACE_EXISTING);
            move(tmp, dest);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static boolean sameContent(Path file, String sha256) {
        try {
            return Files.isRegularFile(file) && hex("SHA-256", file).equals(sha256);
        } catch (IOException e) {
            return false;
        }
    }
}
