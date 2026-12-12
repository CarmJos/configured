package cc.carm.lib.configuration.source.file;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;
import java.util.WeakHashMap;

/** A shared monitor for overlapping operations on one real path. */
final class FileTarget {

    // Active operations keep both the monitor and its key alive. Idle paths can be collected.
    private static final Map<Path, WeakReference<FileTarget>> TARGETS = new WeakHashMap<>();

    static FileTarget of(File file) throws IOException {
        Path path = resolve(file.toPath().toAbsolutePath());
        synchronized (TARGETS) {
            WeakReference<FileTarget> reference = TARGETS.get(path);
            FileTarget target = reference == null ? null : reference.get();
            if (target == null) {
                // WeakHashMap.put retains the old key when the two paths compare equal.
                if (reference != null) TARGETS.remove(path);
                target = new FileTarget(path);
                TARGETS.put(path, new WeakReference<>(target));
            }
            return target;
        }
    }

    private static Path resolve(Path path) throws IOException {
        try {
            return path.toRealPath();
        } catch (NoSuchFileException missing) {
            // Never replace a dangling symlink with a regular file.
            if (Files.isSymbolicLink(path)) throw missing;
            return path.getParent().toRealPath().resolve(path.getFileName());
        }
    }

    final Path path;

    private FileTarget(Path path) {
        this.path = path;
    }

    synchronized byte[] snapshot() throws IOException {
        // Windows can reject replacement while a reader holds the old file open.
        // Release the handle and monitor before running any user deserializer.
        return Files.readAllBytes(path);
    }

    synchronized void save(byte[] bytes) throws IOException {
        // Another holder may have saved a different document of the same size and timestamp.
        if (matches(bytes)) return;
        try (AtomicFile staged = new AtomicFile(path)) {
            staged.write(output -> output.write(bytes));
            staged.commit();
        }
    }

    private boolean matches(byte[] bytes) throws IOException {
        try (FileChannel input = FileChannel.open(path)) {
            if (input.size() != bytes.length) return false;
            if (bytes.length == 0) return true;
            ByteBuffer block = ByteBuffer.allocate(Math.min(bytes.length, 8192));
            int offset = 0;
            while (offset < bytes.length) {
                int count = input.read(block);
                if (count <= 0 || count > bytes.length - offset) return false;
                for (int i = 0; i < count; i++) {
                    if (block.array()[i] != bytes[offset++]) return false;
                }
                block.clear();
            }
            return true;
        } catch (NoSuchFileException | AccessDeniedException unavailable) {
            // A new file, or a writable file without read access, still needs publication.
            return false;
        }
    }
}
