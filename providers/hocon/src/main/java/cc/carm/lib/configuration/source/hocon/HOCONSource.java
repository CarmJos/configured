package cc.carm.lib.configuration.source.hocon;

import cc.carm.lib.configuration.commentable.Commentable;
import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.file.FileConfigSource;
import cc.carm.lib.configuration.source.section.SourcedSection;
import com.typesafe.config.*;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class HOCONSource
    extends FileConfigSource<SourcedSection, Map<String, Object>, HOCONSource> {
    protected volatile @Nullable SourcedSection rootSection;

    protected HOCONSource(
        @NotNull ConfigurationHolder<? extends HOCONSource> holder,
        @NotNull File file, @Nullable String resourcePath
    ) {
        super(holder, 0, file, resourcePath);

        this.initialize();
    }

    public void initialize() {
        try {
            this.initializeFile();
            super.reload();
        } catch (Exception e) {
            //noinspection CallToPrintStackTrace
            e.printStackTrace();
        }
    }

    @Override
    protected @NotNull HOCONSource self() {
        return this;
    }

    @Override
    public @NotNull Map<String, Object> original() {
        return this.section().data();
    }

    @Override
    public @NotNull SourcedSection section() {
        return Objects.requireNonNull(this.rootSection, "Root section is not initialized.");
    }

    public synchronized @NotNull String saveToString() {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : getValues(true).entrySet()) {
            String key = entry.getKey();
            ConfigValue value = toConfigValue(entry.getValue());
            value = value.withOrigin(value.origin().withComments(getHeaderComments(key)));

            putPath(values, ConfigUtil.splitPath(key), value);
        }
        return ConfigValueFactory.fromMap(values).render(
            ConfigRenderOptions.defaults()
                .setJson(false)
                .setOriginComments(false)
        );
    }

    @SuppressWarnings("unchecked")
    private static void putPath(Map<String, Object> parent, List<String> path, ConfigValue value) {
        // Build ordinary branches in place. Repeated Config.withValue calls copy every sibling.
        int last = path.size() - 1;
        for (int i = 0; i < last; i++) {
            String key = path.get(i);
            Object child = parent.get(key);
            if (child instanceof ConfigObject) {
                // A raw map already stored at this key can carry its own origin and comments.
                String suffix = ConfigUtil.joinPath(path.subList(i + 1, path.size()));
                parent.put(key, ((ConfigObject) child).toConfig().withValue(suffix, value).root());
                return;
            }
            if (!(child instanceof Map)) {
                child = new LinkedHashMap<String, Object>();
                parent.put(key, child);
            }
            parent = (Map<String, Object>) child;
        }
        parent.put(path.get(last), value);
    }

    @SuppressWarnings("unchecked")
    private static ConfigValue toConfigValue(@Nullable Object value) {
        if (value == null || value instanceof Boolean || value instanceof String || value instanceof Number) {
            return ConfigValueFactory.fromAnyRef(value);
        }
        if (value instanceof List) {
            return ConfigValueFactory.fromIterable(listValues((List<?>) value));
        }
        if (value instanceof Iterable) {
            return ConfigValueFactory.fromIterable((Iterable<?>) value);
        }
        if (value instanceof SourcedSection && ((SourcedSection) value).isEmpty()) {
            return ConfigValueFactory.fromMap(Collections.emptyMap());
        }
        if (value instanceof Map) {
            return ConfigValueFactory.fromMap((Map<String, ?>) value);
        }
        return ConfigValueFactory.fromAnyRef(String.valueOf(value));
    }

    private static List<Object> listValues(List<?> input) {
        List<Object> values = new ArrayList<>(input.size());
        for (Object value : input) {
            if (value instanceof SourcedSection) {
                value = ((SourcedSection) value).asMap();
            } else if (value instanceof List) {
                value = listValues((List<?>) value);
            }
            values.add(value);
        }
        return values;
    }

    @Override
    public void save() throws Exception {
        String output = saveToString();
        this.fileWriter(w -> w.write(output));
    }

    @Override
    protected void onReload() throws Exception {
        SourcedSection loaded = this.fileReadString(this::loadFromString);
        synchronized (this) {
            this.rootSection = loaded;
        }
    }

    protected @NotNull SourcedSection loadFromString(@NotNull String data) {
        ConfigObject config = ConfigFactory.parseString(data).root();
        return SourcedSection.root(this, config.unwrapped());
    }

    public @Nullable List<String> getHeaderComments(@Nullable String key) {
        return Commentable.getHeaderComments(holder(), key);
    }
}
