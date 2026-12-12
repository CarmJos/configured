package cc.carm.lib.configuration.source.file;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static org.junit.Assert.*;

public class AtomicFileTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();
    private Path target;
    private final byte[] previous = "old".getBytes(StandardCharsets.UTF_8);
    private final byte[] next = "replacement".getBytes(StandardCharsets.UTF_8);

    @Before
    public void createConfig() throws IOException {
        target = temp.newFile("settings.conf").toPath();
        Files.write(target, previous);
    }

    @Test
    public void partialWriteAndMoveFailureLeavePreviousBytesAndAllowRetry() throws Exception {
        IOException failure = new IOException("disk full");
        assertSame(failure, assertThrows(IOException.class, () -> {
            try (AtomicFile file = new AtomicFile(target)) {
                file.write(output -> {
                    output.write(next, 0, 3);
                    assertArrayEquals(previous, Files.readAllBytes(target));
                    throw failure;
                });
                file.commit();
            }
        }));
        assertOnlyConfig(previous);

        assertSame(failure, assertThrows(IOException.class, () -> {
            try (AtomicFile file = new AtomicFile(target)) {
                file.write(output -> output.write(next));
                file.commit((from, to, options) -> {
                    assertEquals(target.getParent(), from.getParent());
                    assertTrue(Arrays.asList(options).contains(ATOMIC_MOVE));
                    assertArrayEquals(next, Files.readAllBytes(from));
                    throw failure;
                });
            }
        }));
        assertOnlyConfig(previous);
        try (AtomicFile file = new AtomicFile(target)) {
            file.write(output -> output.write(next));
            file.commit();
        }
        assertOnlyConfig(next);
    }

    @Test
    public void unsupportedAtomicMoveFallsBackAndCleansBackup() throws Exception {
        try (AtomicFile file = new AtomicFile(target)) {
            file.write(output -> output.write(next));
            file.commit((from, to, options) -> {
                rejectAtomicMove(from, to, options);
                Files.move(from, to, options);
            });
        }
        assertOnlyConfig(next);
    }

    @Test
    public void failedFirstPublicationRemovesPartialOutput() throws Exception {
        Files.delete(target);
        IOException failure = new IOException("partial move");
        assertSame(failure, assertThrows(IOException.class, () -> {
            try (AtomicFile file = new AtomicFile(target)) {
                file.write(output -> output.write(next));
                file.commit((from, to, options) -> {
                    rejectAtomicMove(from, to, options);
                    Files.write(to, new byte[]{42});
                    throw failure;
                });
            }
        }));
        assertFalse(Files.exists(target));
        assertArrayEquals(new String[0], temp.getRoot().list());
    }

    @Test
    public void failedFallbackRestoresThePreviousFile() throws Exception {
        IOException failure = new IOException("failed after removing target");
        assertSame(failure, assertThrows(IOException.class, () -> {
            try (AtomicFile file = new AtomicFile(target)) {
                file.write(output -> output.write(next));
                file.commit((from, to, options) -> {
                    rejectAtomicMove(from, to, options);
                    if (from.toString().endsWith(".bak")) Files.move(from, to, options);
                    else {
                        Files.delete(to);
                        throw failure;
                    }
                });
            }
        }));
        assertOnlyConfig(previous);
    }

    @Test
    public void failedRollbackKeepsARecoverableBackupAndReportsBothErrors() throws Exception {
        IOException failure = new IOException("replace failed");
        IOException restore = new IOException("restore failed");
        assertSame(failure, assertThrows(IOException.class, () -> {
            try (AtomicFile file = new AtomicFile(target)) {
                file.write(output -> output.write(next));
                file.commit((from, to, options) -> {
                    rejectAtomicMove(from, to, options);
                    if (from.toString().endsWith(".bak")) throw restore;
                    Files.delete(to);
                    throw failure;
                });
            }
        }));
        assertEquals(1, failure.getSuppressed().length);
        Throwable recovery = failure.getSuppressed()[0];
        assertSame(restore, recovery.getCause());
        String[] files = temp.getRoot().list();
        assertNotNull(files);
        assertEquals(1, files.length);
        assertTrue(files[0].endsWith(".bak"));
        assertTrue(recovery.getMessage().contains(files[0]));
        assertArrayEquals(previous, Files.readAllBytes(target.resolveSibling(files[0])));
    }

    @Test
    public void replacementPreservesPosixModeWhenAvailable() throws Exception {
        PosixFileAttributeView posix = Files.getFileAttributeView(target, PosixFileAttributeView.class);
        Set<PosixFilePermission> permissions = EnumSet.of(PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE, PosixFilePermission.GROUP_READ);
        if (posix != null) posix.setPermissions(permissions);
        try (AtomicFile file = new AtomicFile(target)) {
            file.write(output -> output.write(next));
            file.commit();
        }
        if (posix != null) assertEquals(permissions, posix.readAttributes().permissions());
        assertOnlyConfig(next);
    }

    private void assertOnlyConfig(byte[] expected) throws IOException {
        assertArrayEquals(expected, Files.readAllBytes(target));
        assertArrayEquals(new String[]{"settings.conf"}, temp.getRoot().list());
    }

    private static void rejectAtomicMove(Path from, Path to, CopyOption... options) throws IOException {
        if (Arrays.asList(options).contains(ATOMIC_MOVE)) {
            throw new AtomicMoveNotSupportedException(from.toString(), to.toString(), "injected for test");
        }
    }
}
