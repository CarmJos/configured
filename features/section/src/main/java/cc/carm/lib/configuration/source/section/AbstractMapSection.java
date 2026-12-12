package cc.carm.lib.configuration.source.section;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnmodifiableView;

import java.util.*;

public abstract class AbstractMapSection<R extends AbstractMapSection<R>> implements ConfigureSection {

    protected final @NotNull Map<String, Object> data;
    protected final @Nullable R parent;
    protected final @NotNull String path;

    protected AbstractMapSection(@Nullable R parent, @NotNull String path) {
        this.parent = parent;
        this.path = path;
        this.data = new LinkedHashMap<>();
    }

    public void migrate(Map<?, ?> data) {
        for (Map.Entry<?, ?> entry : data.entrySet()) {
            String key = (entry.getKey() == null) ? "" : entry.getKey().toString();
            migrateEntry(key, entry.getValue());
        }
    }

    /** Import one decoded entry, treating its key as a literal even if it contains a path separator. */
    @ApiStatus.Internal
    public final void migrateEntry(@NotNull String key, @Nullable Object value) {
        if (value instanceof Map) {
            value = createSection(key, (Map<?, ?>) value);
        } else if (value instanceof List) {
            List<?> input = (List<?>) value;
            List<Object> list = new ArrayList<>(input.size());
            for (Object item : input) {
                if (item instanceof Map) {
                    item = createSection(key + "[" + list.size() + "]", (Map<?, ?>) item);
                }
                list.add(item);
            }
            value = list;
        }
        this.data.put(key, value);
    }

    public abstract @NotNull R self();

    @Override
    public abstract @NotNull R createSection(@NotNull String path, @NotNull Map<?, ?> data);

    @Override
    public @NotNull String path() {
        return this.path;
    }

    @Override
    public boolean contains(@NotNull String path) {
        return containsPath(path, pathSeparator());
    }

    private boolean containsPath(String path, char separator) {
        if (data().containsKey(path)) return true;

        // A raw key may itself include the separator. Match getKeys(true) without flattening unrelated branches.
        for (int i = path.indexOf(separator); i >= 0; i = path.indexOf(separator, i + 1)) {
            Object child = data().get(path.substring(0, i));
            if (child instanceof AbstractMapSection<?> &&
                ((AbstractMapSection<?>) child).containsPath(path.substring(i + 1), separator)) return true;
        }
        return false;
    }

    public @NotNull Map<String, Object> data() {
        return this.data;
    }

    @Override
    public boolean isEmpty() {
        return this.data.isEmpty();
    }

    @Override
    public int size(boolean deep) {
        return deep ? getKeys(true).size() : this.data.size();
    }

    @Override
    @UnmodifiableView
    public @NotNull Map<String, Object> asMap() {
        Map<String, Object> output = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : this.data.entrySet()) {
            if (entry.getValue() instanceof AbstractMapSection<?>) {
                output.put(entry.getKey(), ((AbstractMapSection<?>) entry.getValue()).asMap());
            } else if (entry.getValue() instanceof List<?>) {
                List<?> input = (List<?>) entry.getValue();
                List<Object> list = new ArrayList<>(input.size());
                for (Object obj : input) {
                    if (obj instanceof AbstractMapSection<?>) {
                        list.add(((AbstractMapSection<?>) obj).asMap());
                    } else {
                        list.add(obj);
                    }
                }
                output.put(entry.getKey(), list);
            } else {
                output.put(entry.getKey(), entry.getValue());
            }
        }
        return output;
    }

    public @Nullable R parent() {
        return this.parent;
    }


    @Override
    public @NotNull Map<String, Object> getValues(boolean deep) {
        return Collections.unmodifiableMap(deep ? mappingValues(this, null, true, String.valueOf(pathSeparator())) : data());
    }

    @Override
    public @NotNull @UnmodifiableView Set<String> getKeys(boolean deep) {
        return Collections.unmodifiableSet(deep ? mappingKeys(this, null, true, String.valueOf(pathSeparator())) : data().keySet());
    }

    @Override
    public void set(@NotNull String path, @Nullable Object value) {
        if (value instanceof Map) value = createSection(path, (Map<?, ?>) value);

        R section = getOrCreateSectionFor(path);
        if (section == this) {
            // Even this value is null, we still need to put it in the map
            // to ensure that the path is marked as existing.
            this.data.put(path, value);
        } else {
            section.set(childPath(path), value);
        }
    }

    @Override
    public void remove(@NotNull String path) {
        int index = path.indexOf(pathSeparator());
        if (index < 0) {
            this.data.remove(path);
            return;
        }
        ConfigureSection child = getSection(path.substring(0, index));
        if (child != null) child.remove(childPath(path));
    }

    @Override
    public @Nullable Object get(@NotNull String path) {
        int index = path.indexOf(pathSeparator());
        if (index < 0) return data.get(path);
        ConfigureSection child = getSection(path.substring(0, index));
        return child == null ? null : child.get(childPath(path));
    }

    @SuppressWarnings("unchecked")
    private R getOrCreateSectionFor(String path) {
        int index = path.indexOf(pathSeparator());
        if (index == -1) return self();

        String root = path.substring(0, index);
        return (R) computeSection(root);
    }

    /**
     * Map the values of the children of the section to the output map.
     *
     * @param section The section to map the values from
     * @param parent  The parent path
     * @param deep    If the mapping should be deep
     */
    protected static Map<String, Object> mappingValues(@NotNull AbstractMapSection<?> section, @Nullable String parent, boolean deep, String pathSeparator) {
        Map<String, Object> output = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : section.data().entrySet()) {
            String path = (parent == null ? "" : parent + pathSeparator) + entry.getKey();
            output.remove(path);
            output.put(path, entry.getValue());
            if (deep && entry.getValue() instanceof AbstractMapSection<?>) {
                output.putAll(mappingValues((AbstractMapSection<?>) entry.getValue(), path, true, pathSeparator));
            }
        }
        return output;
    }

    protected static Set<String> mappingKeys(@NotNull AbstractMapSection<?> section, @Nullable String parent, boolean deep, String pathSeparator) {
        Set<String> keys = new LinkedHashSet<>();
        for (Map.Entry<String, Object> entry : section.data().entrySet()) {
            String path = (parent == null ? "" : parent + pathSeparator) + entry.getKey();
            keys.add(path);
            if (deep && entry.getValue() instanceof AbstractMapSection<?>) {
                keys.addAll(mappingKeys((AbstractMapSection<?>) entry.getValue(), path, true, pathSeparator));
            }
        }
        return keys;
    }


}
