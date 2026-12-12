package cc.carm.lib.configuration.source.file;

import cc.carm.lib.configuration.function.DataConsumer;
import cc.carm.lib.configuration.function.DataFunction;
import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.option.FileConfigOptions;
import cc.carm.lib.configuration.source.section.ConfigureSection;
import cc.carm.lib.configuration.source.section.ConfigureSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.*;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.Objects;

/**
 * File providers publish a complete document using a temporary file in the target directory.
 * On filesystems without atomic replacement, a backup protects the previous document during
 * the move. If rollback fails, the original exception includes the recovery path as a
 * suppressed exception.
 * <p>
 * Holders using the same real path and class loader coordinate file access. A save replaces
 * the entire document, without merging changes or refreshing other holders. Call
 * {@link #reload()} on a holder to read a newer document. Unchanged encoded text leaves the
 * file's modification time intact. Parsing and formatting happen outside the shared file lock.
 * <p>
 * Replacement requires write access to the parent directory. It follows existing symbolic
 * links and replaces the target directory entry, so other hard links keep the old contents.
 * This protocol does not lock out other processes or guarantee recovery after power loss.
 */
public abstract class FileConfigSource<SECTION extends ConfigureSection, ORIGINAL, SELF extends FileConfigSource<SECTION, ORIGINAL, SELF>>
    extends ConfigureSource<SECTION, ORIGINAL, SELF> {

    protected final @NotNull File file;
    protected final @Nullable String resourcePath;

    protected FileConfigSource(@NotNull ConfigurationHolder<? extends SELF> holder, long lastUpdateMillis,
                               @NotNull File file, @Nullable String resourcePath) {
        super(holder, lastUpdateMillis);
        this.file = file;
        this.resourcePath = resourcePath;
    }


    public Charset charset() {
        return holder().options().get(FileConfigOptions.CHARSET);
    }

    public boolean copyDefaults() {
        return holder().options().get(FileConfigOptions.COPY_DEFAULTS);
    }

    public void initializeFile() throws IOException {
        ensureParentDirectory();
        if (file.exists()) return;
        if (resourcePath != null && copyDefaults()) {
            try {
                saveResource(resourcePath, false);
            } catch (IllegalArgumentException e) {
                e.printStackTrace();
            }
        }
        synchronized (FileTarget.of(file)) {
            if (!file.exists() && !file.createNewFile() && !file.isFile()) {
                throw new IOException("Failed to create file " + file.getAbsolutePath());
            }
        }
    }

    private void ensureParentDirectory() throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory()) Files.createDirectories(parent.toPath());
    }

    protected <R> R fileInputStream(@NotNull DataFunction<InputStream, R> loader) throws Exception {
        try (InputStream is = new ByteArrayInputStream(FileTarget.of(file).snapshot())) {
            return loader.handle(is);
        }
    }

    protected <R> R fileReader(@NotNull DataFunction<Reader, R> loader) throws Exception {
        byte[] snapshot = FileTarget.of(file).snapshot();
        try (Reader reader = new InputStreamReader(new ByteArrayInputStream(snapshot), charset())) {
            return loader.handle(reader);
        }
    }

    protected <R> R fileReadString(@NotNull DataFunction<String, R> loader) throws Exception {
        return loader.handle(readText());
    }

    protected void fileReadString(@NotNull DataConsumer<String> loader) throws Exception {
        loader.accept(readText());
    }

    private String readText() throws IOException {
        return new String(FileTarget.of(file).snapshot(), charset());
    }

    protected void fileOutputStream(@NotNull DataConsumer<OutputStream> stream) throws Exception {
        FileTarget target = FileTarget.of(file);
        try (AtomicFile staged = new AtomicFile(target.path)) {
            staged.write(stream::accept);
            synchronized (target) {
                staged.commit();
            }
        }
    }

    protected void fileWriter(@NotNull DataConsumer<Writer> writer) throws Exception {
        StringWriter buffer = new StringWriter(1024);
        writer.accept(buffer);
        byte[] bytes = buffer.toString().getBytes(charset());
        FileTarget.of(file).save(bytes);
    }

    protected void saveResource(@NotNull String resourcePath, boolean replace)
        throws IOException, IllegalArgumentException {
        Objects.requireNonNull(resourcePath, "ResourcePath cannot be null");
        if (resourcePath.isEmpty()) throw new IllegalArgumentException("ResourcePath cannot be empty");

        resourcePath = resourcePath.replace('\\', '/');

        URL url = this.getClass().getClassLoader().getResource(resourcePath);
        if (url == null) throw new IllegalArgumentException("The resource '" + resourcePath + "' not exists");

        ensureParentDirectory();
        FileTarget target = FileTarget.of(file);
        if (!replace && Files.exists(target.path)) return;
        URLConnection connection = url.openConnection();
        connection.setUseCaches(false);
        try (AtomicFile staged = new AtomicFile(target.path)) {
            staged.write(out -> {
                try (InputStream in = connection.getInputStream()) {
                    byte[] buf = new byte[8192];
                    int len;
                    while ((len = in.read(buf)) != -1) out.write(buf, 0, len);
                }
            });
            // A concurrent initializer or save may have published while the resource was read.
            synchronized (target) {
                if (!replace && Files.exists(target.path)) return;
                staged.commit();
            }
        }
    }

    @Nullable
    protected InputStream getResource(@NotNull String filename) {
        try {
            URL url = this.getClass().getClassLoader().getResource(filename);
            if (url == null) return null;
            URLConnection connection = url.openConnection();
            connection.setUseCaches(false);
            return connection.getInputStream();
        } catch (IOException ex) {
            return null;
        }
    }

}
