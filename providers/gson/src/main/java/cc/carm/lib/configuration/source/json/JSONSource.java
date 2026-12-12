package cc.carm.lib.configuration.source.json;

import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.file.FileConfigSource;
import cc.carm.lib.configuration.source.section.SourcedSection;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSerializer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public class JSONSource extends FileConfigSource<SourcedSection, Map<String, Object>, JSONSource> {

    public static final @NotNull Gson DEFAULT_GSON = new GsonBuilder()
        .serializeNulls().disableHtmlEscaping().setPrettyPrinting()
        .registerTypeAdapter(
            SourcedSection.class,
            (JsonSerializer<SourcedSection>) (src, t, c) -> c.serialize(src.data())
        ).create();

    protected final @NotNull Gson gson;
    protected volatile @Nullable SourcedSection rootSection;

    protected JSONSource(@NotNull ConfigurationHolder<? extends JSONSource> holder,
                         @NotNull File file, @Nullable String resourcePath) {
        this(holder, file, resourcePath, DEFAULT_GSON);
    }

    protected JSONSource(@NotNull ConfigurationHolder<? extends JSONSource> holder,
                         @NotNull File file, @Nullable String resourcePath, @NotNull Gson gson) {
        super(holder, 0, file, resourcePath);
        this.gson = gson;
        initialize();
    }

    public void initialize() {
        try {
            initializeFile();
            super.reload();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    protected @NotNull JSONSource self() {
        return this;
    }

    @Override
    public @NotNull Map<String, Object> original() {
        return section().data();
    }

    @Override
    public @NotNull SourcedSection section() {
        return Objects.requireNonNull(this.rootSection, "Root section is not initialized");
    }

    @Override
    public void save() throws Exception {
        Map<String, Object> snapshot = snapshot();
        fileWriter(writer -> gson.toJson(snapshot, writer));
    }

    private synchronized Map<String, Object> snapshot() {
        // Keep nested sections as SourcedSection for applications with custom Gson adapters.
        SourcedSection copy = SourcedSection.root(this);
        copySections(original(), copy);
        return copy.data();
    }

    private static void copySections(Map<String, Object> values, SourcedSection copy) {
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof SourcedSection) {
                SourcedSection child = (SourcedSection) value;
                SourcedSection nested = copy.createSection(child.path(), Collections.emptyMap());
                copySections(child.data(), nested);
                value = nested;
            }
            copy.data().put(entry.getKey(), value);
        }
    }

    @Override
    protected void onReload() throws Exception {
        Map<?, ?> data = fileReader(reader -> gson.fromJson(reader, LinkedHashMap.class));
        SourcedSection loaded = SourcedSection.root(this, data);
        synchronized (this) {
            this.rootSection = loaded;
        }
    }

    @Override
    public String toString() {
        return gson.toJson(snapshot());
    }
}
