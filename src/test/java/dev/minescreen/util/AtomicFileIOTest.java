package dev.minescreen.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class AtomicFileIOTest {
    @Test
    void replacesAtomicallyAndKeepsPreviousBackup(@TempDir Path directory) throws Exception {
        Path target = directory.resolve("profiles.json");
        AtomicFileIO.writeUtf8(target, "first", true, false);
        AtomicFileIO.writeUtf8(target, "second", true, false);

        assertEquals("second", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals("first", Files.readString(AtomicFileIO.backup(target),
                StandardCharsets.UTF_8));
        try (var files = Files.list(directory)) {
            assertTrue(files.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")));
        }
    }

    @Test
    void protectsPrivatePrimaryAndBackupOnPosix(@TempDir Path directory) throws Exception {
        Path target = directory.resolve("credentials.json");
        AtomicFileIO.writeUtf8(target, "first", true, true);
        AtomicFileIO.writeUtf8(target, "second", true, true);
        if (!Files.getFileStore(directory).supportsFileAttributeView("posix")) return;

        Set<PosixFilePermission> expected = Set.of(PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE);
        assertEquals(expected, Files.getPosixFilePermissions(target));
        assertEquals(expected, Files.getPosixFilePermissions(AtomicFileIO.backup(target)));
    }

    @Test
    void refusesToReplaceSymbolicLinkTarget(@TempDir Path directory) throws Exception {
        Path victim = directory.resolve("victim.json");
        Path target = directory.resolve("profiles.json");
        Files.writeString(victim, "unchanged", StandardCharsets.UTF_8);
        try {
            Files.createSymbolicLink(target, victim.getFileName());
        } catch (UnsupportedOperationException | java.nio.file.FileSystemException exception) {
            return;
        }

        assertThrows(java.io.IOException.class,
                () -> AtomicFileIO.writeUtf8(target, "replacement", true, false));
        assertEquals("unchanged", Files.readString(victim, StandardCharsets.UTF_8));
    }
}
