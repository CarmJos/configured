package cc.carm.lib.configuration.value.impl;

import cc.carm.lib.configuration.adapter.ValueAdapter;
import cc.carm.lib.configuration.adapter.ValueParser;
import cc.carm.lib.configuration.adapter.ValueSerializer;
import cc.carm.lib.configuration.source.section.ConfigureSource;
import cc.carm.lib.configuration.value.ConfigValue;
import cc.carm.lib.configuration.value.ValueManifest;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public abstract class CachedConfigValue<T, U> extends ConfigValue<T, U> {

    protected volatile @Nullable T cachedValue;
    protected volatile long parsedTime = -1;
    private volatile CacheBinding cachedBinding;

    private static final class CacheBinding {
        private final Object revision;
        private final String path;

        private CacheBinding(Object revision, String path) {
            this.revision = revision;
            this.path = path;
        }
    }

    protected CachedConfigValue(@NotNull ValueManifest<T, U> manifest) {
        super(manifest);
    }

    protected T updateCache(T value) {
        this.cachedValue = value;
        String currentPath = path;
        this.parsedTime = System.currentTimeMillis();
        Object revision = config().cacheRevision();
        if (!matchesCacheBinding(revision, currentPath)) {
            this.cachedBinding = new CacheBinding(revision, currentPath);
        }
        return getCachedValue();
    }

    private boolean matchesCacheBinding(Object revision, String currentPath) {
        CacheBinding binding = cachedBinding;
        return binding != null && binding.revision == revision && binding.path == currentPath;
    }

    // Run user parsers outside the source monitor. A late result must not replace a newer write or reload.
    protected final T cacheParsed(Object revision, String readPath, T value) {
        ConfigureSource<?, ?, ?> source = config();
        synchronized (source) {
            if (revision != source.cacheRevision() || readPath != path) return value;
            if (!cacheExpired()) {
                T current = getCachedValue();
                return current == null ? value : current;
            }
            T result = updateCache(value);
            // A binding can change outside the source monitor, including inside an overridden hook.
            if (!matchesCacheBinding(revision, readPath)) cachedBinding = null;
            return result;
        }
    }

    protected final void storeAndCache(T value, @Nullable Object data) {
        synchronized (config()) {
            setData(data);
            updateCache(value);
        }
    }

    protected final void cacheOnly(T value) {
        synchronized (config()) {
            updateCache(value);
        }
    }

    public @Nullable T getCachedValue() {
        return cachedValue;
    }

    public boolean cacheExpired() {
        long parsed = parsedTime;
        if (parsed <= 0) return true;
        ConfigureSource<?, ?, ?> source = config();
        return !matchesCacheBinding(source.cacheRevision(), path) || source.isExpired(parsed);
    }

    protected final T getDefaultFirst(@Nullable T value) {
        T fallback = defaults();
        return updateCache(fallback == null ? value : fallback);
    }

    protected final T getDefaultFirst(Object revision, String readPath, @Nullable T value) {
        T fallback = defaults();
        return cacheParsed(revision, readPath, fallback == null ? value : fallback);
    }

    /**
     * Get the cached value or the default value if the cached value is null
     *
     * @return the cached value or the default value
     */
    protected @Nullable T getCachedOrDefault() {
        return getCachedOrDefault(null);
    }

    /**
     * Get the cached value or the default value if the cached value is null
     *
     * @param emptyValue the value to return if the cached value and the default value are null
     * @return the cached value or the default value
     */
    @Contract("!null->!null")
    protected T getCachedOrDefault(@Nullable T emptyValue) {
        T value = getCachedValue();
        if (value != null) return value;
        T fallback = defaults();
        return fallback != null ? fallback : emptyValue;
    }

    /**
     * @param adapter Value adapter
     * @param <O>     Base object type
     * @return Value's parser, parse base object to value.
     */
    protected <O> @Nullable ValueParser<O> parserFor(@NotNull ValueAdapter<O> adapter) {
        ValueParser<O> parser = adapter.parser();
        if (parser != null) return parser;
        ValueAdapter<O> registered = holder().adapters().adapterOf(adapter.type());
        if (registered == null) return null;
        return registered.parser();
    }

    /**
     * @param adapter Value adapter
     * @param <O>     Base object type
     * @return Value's serializer, parse value to base object.
     */
    protected <O> @Nullable ValueSerializer<O> serializerFor(@NotNull ValueAdapter<O> adapter) {
        ValueSerializer<O> serializer = adapter.serializer();
        if (serializer != null) return serializer;
        ValueAdapter<O> registered = holder().adapters().adapterOf(adapter.type());
        if (registered == null) return null;
        return registered.serializer();
    }

}
