package dev.minescreen.util;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

/** Crash-resistant file persistence with optional backup and private POSIX permissions. */
public final class AtomicFileIO {
    private static final Set<PosixFilePermission> PRIVATE_PERMISSIONS = Set.of(
            PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);

    private AtomicFileIO() {
    }

    public static Path backup(Path target) {
        return target.resolveSibling(target.getFileName() + ".bak");
    }

    public static void writeUtf8(Path target, String text, boolean keepBackup,
            boolean privateFile) throws IOException {
        writeBytes(target, (text == null ? "" : text).getBytes(StandardCharsets.UTF_8),
                keepBackup, privateFile);
    }

    public static void writeBytes(Path target, byte[] data, boolean keepBackup,
            boolean privateFile) throws IOException {
        Path absolute = target.toAbsolutePath().normalize();
        Path parent = absolute.getParent();
        if (parent == null) throw new IOException("File has no parent directory: " + target);
        Files.createDirectories(parent);
        if (Files.isSymbolicLink(absolute)) {
            throw new IOException("Refusing to replace symbolic link: " + target);
        }
        Path temporary = Files.createTempFile(parent, "." + absolute.getFileName(), ".tmp");
        try {
            if (privateFile) restrictToOwner(temporary);
            Files.write(temporary, data == null ? new byte[0] : data,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            if (keepBackup && Files.isRegularFile(absolute)) {
                Path backup = backup(absolute);
                if (Files.isSymbolicLink(backup)) {
                    throw new IOException("Refusing to replace symbolic-link backup: " + backup);
                }
                Files.copy(absolute, backup, StandardCopyOption.REPLACE_EXISTING);
                if (privateFile) restrictToOwner(backup);
                forceFile(backup);
            }
            move(temporary, absolute);
            if (privateFile) restrictToOwner(absolute);
            forceDirectory(parent);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public static void restrictToOwner(Path path) {
        try {
            if (Files.exists(path, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(path)) {
                Files.setPosixFilePermissions(path, PRIVATE_PERMISSIONS);
            }
        } catch (UnsupportedOperationException | IOException ignored) {
            // Windows ACLs and non-POSIX filesystems use platform defaults. The file remains local.
        }
    }

    private static void move(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void forceFile(Path path) throws IOException {
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
    }

    private static void forceDirectory(Path directory) {
        try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            channel.force(true);
        } catch (UnsupportedOperationException | IOException ignored) {
            // Windows and some filesystems cannot open directories as channels.
        }
    }
}
