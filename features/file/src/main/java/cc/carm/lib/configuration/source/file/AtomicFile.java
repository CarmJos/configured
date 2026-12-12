package cc.carm.lib.configuration.source.file;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import static java.nio.file.StandardCopyOption.*;

/** One staged replacement. Close removes uncommitted output, including on encoder and I/O failures. */
final class AtomicFile implements AutoCloseable {

    @FunctionalInterface
    interface Move {
        void move(Path from, Path to, CopyOption... options) throws IOException;
    }

    @FunctionalInterface
    interface Content<E extends Exception> {
        void write(OutputStream output) throws E;
    }

    private static final FileAttribute<?>[] DEFAULT_ACCESS = {};
    private static final FileAttribute<?>[] OWNER_ONLY = {
        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))
    };

    private final Path target;
    private final Path pending;
    private boolean created;
    private boolean published;
    private Path backup;

    AtomicFile(Path target) {
        this.target = target;
        this.pending = target.resolveSibling(".configured-" + UUID.randomUUID() + ".tmp");
    }

    <E extends Exception> void write(Content<E> content) throws IOException, E {
        // CREATE_NEW obtains an exclusive name and an open handle in the same operation.
        try (FileChannel channel = FileChannel.open(pending,
            EnumSet.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE), initialAccess())) {
            created = true;
            content.write(new FilterOutputStream(Channels.newOutputStream(channel)) {
                @Override
                public void write(byte[] bytes, int offset, int length) throws IOException {
                    out.write(bytes, offset, length);
                }

                @Override
                public void close() throws IOException {
                    // The callback may close its writer. The channel still needs to be forced.
                    flush();
                }
            });
            channel.force(false);
        }
    }

    private FileAttribute<?>[] initialAccess() throws IOException {
        if (Files.getFileAttributeView(target, PosixFileAttributeView.class) != null) return OWNER_ONLY;
        AclFileAttributeView view = Files.getFileAttributeView(target, AclFileAttributeView.class);
        if (view == null) return DEFAULT_ACCESS;
        try {
            List<AclEntry> acl = view.getAcl();
            return new FileAttribute<?>[]{new FileAttribute<List<AclEntry>>() {
                @Override public String name() { return "acl:acl"; }
                @Override public List<AclEntry> value() { return acl; }
            }};
        } catch (NoSuchFileException missing) {
            return DEFAULT_ACCESS;
        }
    }

    void commit() throws IOException {
        commit(Files::move);
    }

    void commit(Move move) throws IOException {
        boolean exists = checkTarget();
        if (exists) preserveAccess();
        try {
            move.move(pending, target, ATOMIC_MOVE, REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException | FileAlreadyExistsException unsupported) {
            replaceWithBackup(move, exists);
        }
        published = true;
    }

    private boolean checkTarget() throws IOException {
        try {
            BasicFileAttributes attributes = Files.readAttributes(target, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isRegularFile()) throw new AccessDeniedException(target.toString());
            // A rename may succeed on a read-only file. Check write access without truncating it.
            // Opening a handle also avoids an expensive separate Windows ACL access check.
            if (target.getFileSystem().supportedFileAttributeViews().contains("acl")) {
                FileChannel.open(target, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).close();
            } else if (!Files.isWritable(target)) {
                throw new AccessDeniedException(target.toString());
            }
            return true;
        } catch (NoSuchFileException missing) {
            return false;
        }
    }

    private void preserveAccess() throws IOException {
        PosixFileAttributeView posix = Files.getFileAttributeView(target, PosixFileAttributeView.class);
        if (posix != null) {
            PosixFileAttributes original = posix.readAttributes();
            PosixFileAttributeView staged = Files.getFileAttributeView(pending, PosixFileAttributeView.class);
            PosixFileAttributes created = staged.readAttributes();
            if (!original.owner().equals(created.owner())) staged.setOwner(original.owner());
            if (!original.group().equals(created.group())) staged.setGroup(original.group());
            staged.setPermissions(original.permissions());
        } else if (Files.getFileAttributeView(target, FileOwnerAttributeView.class) != null) {
            UserPrincipal owner = Files.getOwner(target);
            if (!owner.equals(Files.getOwner(pending))) Files.setOwner(pending, owner);
        }
    }

    private void replaceWithBackup(Move move, boolean exists) throws IOException {
        if (exists) {
            backup = Files.createTempFile(target.getParent(), ".configured-", ".bak");
            Files.copy(target, backup, REPLACE_EXISTING, COPY_ATTRIBUTES);
        }
        try {
            if (exists) move.move(pending, target, REPLACE_EXISTING);
            else move.move(pending, target);
        } catch (IOException | RuntimeException failure) {
            try {
                if (backup != null) {
                    move.move(backup, target, REPLACE_EXISTING);
                    backup = null;
                } else if (!(failure instanceof FileAlreadyExistsException)) {
                    Files.deleteIfExists(target);
                }
            } catch (IOException | RuntimeException recovery) {
                String message = backup == null ? "Could not remove partial output " + target
                    : "Restore the previous configuration from " + backup;
                failure.addSuppressed(new IOException(message, recovery));
                backup = null; // Keep the recovery copy.
            }
            throw failure;
        }
    }

    @Override
    public void close() throws IOException {
        if (created && !published) Files.deleteIfExists(pending);
        if (backup != null) {
            try {
                Files.deleteIfExists(backup);
            } catch (IOException cleanup) {
                if (!published) throw cleanup;
                throw new IOException("Configuration saved, but could not remove backup " + backup, cleanup);
            }
        }
    }
}
