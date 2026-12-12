package cc.carm.lib.configuration.source.section;

import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.option.StandardOptions;
import org.jetbrains.annotations.*;

import java.util.Map;
import java.util.Set;

/**
 * ConfigureSource represents the source of configuration,
 * which can be a file, a database, or any other source.
 * <p>
 * Reloads of one source run in sequence. File reads and parsing run outside
 * the monitor used by ordinary accessors and cached values. A read overlapping a reload may see the previous
 * document. A successful reload invalidates its cached values before returning.
 * Bind values and configure options before sharing a holder. Operations on live
 * sections, collection views and the original document need caller coordination.
 * The built-in file providers coordinate publication by real path within a
 * class loader. Each save publishes a full document. Other holders retain
 * their in-memory values until explicitly reloaded.
 *
 * @param <SECTION>  The type of the root section.
 * @param <ORIGINAL> The original configuration object.
 * @param <SELF>     The type of the source itself, for further implement support.
 * @see ConfigureSection
 */
public abstract class ConfigureSource<
    SECTION extends ConfigureSection, ORIGINAL,
    SELF extends ConfigureSource<SECTION, ORIGINAL, SELF>>
    implements ConfigureSection {

    protected final @NotNull ConfigurationHolder<? extends SELF> holder;
    protected volatile long lastUpdateMillis;
    private volatile Object cacheRevision = new Object();
    private final Object reloadMonitor = new Object();

    protected ConfigureSource(@NotNull ConfigurationHolder<? extends SELF> holder, long lastUpdateMillis) {
        this.holder = holder;
        this.lastUpdateMillis = lastUpdateMillis;
    }

    public @NotNull ConfigurationHolder<? extends SELF> holder() {
        return holder;
    }

    /**
     * Publish a new cache revision only after a successful reload. A timestamp alone
     * cannot distinguish two loads in the same millisecond.
     */
    public void reload() throws Exception {
        // A resolver can wait for a worker that reads the current source. Only competing
        // reloads need to wait for it. Publish cache invalidation with other cache writes.
        synchronized (reloadMonitor) {
            onReload();
            synchronized (this) {
                this.lastUpdateMillis = System.currentTimeMillis();
                this.cacheRevision = new Object();
            }
        }
    }

    /** Identity token for cached values. It holds no references to the previous document. */
    @ApiStatus.Internal
    public final @NotNull Object cacheRevision() {
        return cacheRevision;
    }

    @Contract(pure = true)
    @ApiStatus.Internal
    protected abstract @NotNull SELF self();

    /**
     * @return The original configuration object.
     */
    @Contract(pure = true)
    public abstract @NotNull ORIGINAL original();

    /**
     * @return The root {@link ConfigureSection}, which represents the entire configuration.
     */
    public abstract @NotNull SECTION section();

    /**
     * Save the whole configuration.
     *
     * @throws Exception If any error occurs while saving.
     */
    public abstract void save() throws Exception;

    /**
     * Reload the configuration.
     * <br>This used for implementation, for external usage, use {@link #reload()}
     *
     * @throws Exception If any error occurs while reloading.
     */
    @ApiStatus.OverrideOnly
    protected abstract void onReload() throws Exception;

    public char pathSeparator() {
        return holder().options().get(StandardOptions.PATH_SEPARATOR);
    }

    public long getLastUpdateMillis() {
        return this.lastUpdateMillis;
    }

    public boolean isExpired(long parsedTime) {
        return getLastUpdateMillis() > parsedTime;
    }

    /**
     * Source also represents the root section, so it has no parent
     *
     * @return null
     */
    @Override
    @Contract(pure = true, value = "->null")
    public @Nullable ConfigureSection parent() {
        return null;
    }

    @Override
    public @NotNull String path() {
        return "";
    }

    @Override
    public synchronized @NotNull Map<String, Object> getValues(boolean deep) {
        return section().getValues(deep);
    }

    @Override
    public synchronized @NotNull @UnmodifiableView Set<String> getKeys(boolean deep) {
        return section().getKeys(deep);
    }

    @Override
    public synchronized boolean contains(@NotNull String path) {
        return section().contains(path);
    }

    @Override
    public synchronized @NotNull @UnmodifiableView Map<String, Object> asMap() {
        return section().asMap();
    }

    @Override
    public @NotNull ConfigureSection createSection(@NotNull String path, @NotNull Map<?, ?> data) {
        return section().createSection(path, data);
    }

    @Override
    public synchronized void set(@NotNull String path, @Nullable Object value) {
        section().set(path, value);
    }

    @Override
    public synchronized void remove(@NotNull String path) {
        section().remove(path);
    }

    @Override
    public synchronized @Nullable Object get(@NotNull String path) {
        return section().get(path);
    }

}
