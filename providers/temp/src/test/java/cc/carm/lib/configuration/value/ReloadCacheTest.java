package cc.carm.lib.configuration.value;

import cc.carm.lib.configuration.adapter.ValueAdapter;
import cc.carm.lib.configuration.adapter.ValueType;
import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.temp.TempConfigFactory;
import cc.carm.lib.configuration.source.temp.TempSource;
import cc.carm.lib.configuration.value.standard.ConfiguredList;
import cc.carm.lib.configuration.value.standard.ConfiguredMap;
import cc.carm.lib.configuration.value.standard.ConfiguredValue;
import org.junit.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ReloadCacheTest {

    private final ConfigurationHolder<?> holder = TempConfigFactory.create().build();

    @Test
    public void successfulReloadInvalidatesEvenWhenTimestampsMatch() throws Exception {
        class SameTickValue extends ConfiguredValue<String> {
            SameTickValue() {
                super(new ValueManifest<>(ValueType.STRING), new ValueAdapter<>(ValueType.STRING));
            }

            void simulateSameTick() {
                parsedTime = config().getLastUpdateMillis();
            }
        }
        SameTickValue value = new SameTickValue();
        value.initialize(holder, "name");
        value.set("old");
        holder.config().set("name", "new");
        holder.reload();
        value.simulateSameTick();
        assertTrue(value.cacheExpired());
        assertEquals("new", value.resolve());
        assertFalse(value.cacheExpired());
    }

    @Test
    public void rebindingAValueDoesNotReuseAnotherSourceOrPath() {
        ConfiguredValue<String> value = ConfiguredValue.of(String.class);
        value.initialize(holder, "a");
        value.set("old");
        ConfigurationHolder<?> other = TempConfigFactory.create()
            .defaults(map -> {
                map.put("a", "first");
                map.put("b", "second");
            }).build();

        value.initialize(other, "a");
        assertEquals("first", value.resolve());
        value.path("b");
        assertEquals("second", value.resolve());
        value.initialize(other, "a");
        assertEquals("first", value.resolve());
    }

    @Test
    public void changingPathDuringValidationDoesNotPublishTheOldResultUnderTheNewKey() {
        ConfiguredValue<String> value = ConfiguredValue.of(String.class);
        value.initialize(holder, "a");
        holder.config().set("a", "first");
        holder.config().set("b", "second");
        value.validator((provider, text) -> {
            if ("first".equals(text)) value.path("b");
        });

        assertEquals("first", value.resolve());
        assertTrue(value.cacheExpired());
        assertEquals("second", value.resolve());
        assertFalse(value.cacheExpired());
    }

    @Test
    public void changingPathDuringCacheUpdateRequiresAnotherRead() {
        ConfiguredValue<String> value = new ConfiguredValue<String>(
            new ValueManifest<>(ValueType.STRING), new ValueAdapter<>(ValueType.STRING)
        ) {
            @Override
            protected String updateCache(String parsed) {
                if ("first".equals(parsed)) path("b");
                return super.updateCache(parsed);
            }
        };
        value.initialize(holder, "a");
        holder.config().set("a", "first");
        holder.config().set("b", "second");

        assertEquals("first", value.get());
        assertTrue(value.cacheExpired());
        assertEquals("second", value.get());
        assertFalse(value.cacheExpired());
    }

    @Test
    public void cacheHitsHonorSourceExpirationWithoutTakingItsMonitor() throws Exception {
        class ExpiringSource extends TempSource {
            boolean expired;

            ExpiringSource(ConfigurationHolder<TempSource> owner) {
                super(owner, new LinkedHashMap<>());
            }

            @Override
            public boolean isExpired(long parsedTime) {
                return expired || super.isExpired(parsedTime);
            }
        }
        ConfigurationHolder<TempSource> expiringHolder = new ConfigurationHolder<TempSource>(
            holder.adapters(), holder.options(), holder.metadata(), holder.initializer()
        ) {
            private final ExpiringSource source = new ExpiringSource(this);

            @Override
            public ExpiringSource config() {
                return source;
            }
        };
        ExpiringSource source = (ExpiringSource) expiringHolder.config();
        ConfiguredValue<String> value = ConfiguredValue.of(String.class);
        value.initialize(expiringHolder, "name");
        value.set("cached");

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            synchronized (source) {
                assertEquals("cached", executor.submit(value::get).get(10, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }

        source.set("name", "refreshed");
        source.expired = true;
        assertTrue(value.cacheExpired());
        assertEquals("refreshed", value.get());
        source.expired = false;
        assertFalse(value.cacheExpired());
    }

    @Test
    public void slowParserCannotReplaceDataPublishedAfterReload() throws Exception {
        verifyConcurrentRead(true);
    }

    @Test
    public void slowParserCannotOverwriteAnExplicitSet() throws Exception {
        verifyConcurrentRead(false);
    }

    private void verifyConcurrentRead(boolean reload) throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        AtomicInteger parses = new AtomicInteger();
        ConfiguredValue<String> value = ConfiguredValue.builderOf(String.class).fromString()
            .parse(text -> {
                parses.incrementAndGet();
                if ("old".equals(text)) {
                    started.countDown();
                    assertTrue(resume.await(10, TimeUnit.SECONDS));
                }
                return text;
            }).serialize(text -> text).build();
        value.initialize(holder, "value");
        holder.config().set("value", "old");

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<String> reader = executor.submit(value::resolve);
            assertTrue(started.await(10, TimeUnit.SECONDS));
            if (reload) {
                holder.config().set("value", "new");
                holder.reload();
            } else {
                value.set("new");
            }
            assertEquals("new", value.resolve());
            resume.countDown();
            reader.get(10, TimeUnit.SECONDS);
            assertEquals("new", value.resolve());
            assertEquals("new", value.getCachedValue());
            assertEquals(reload ? 2 : 1, parses.get());
        } finally {
            resume.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void collectionAndMapCachesTrackEveryReload() throws Exception {
        ConfiguredList<Integer> list = ConfiguredList.with(Integer.class).build();
        ConfiguredMap<String, Integer> map = ConfiguredMap.with(String.class, Integer.class).build();
        list.initialize(holder, "list");
        map.initialize(holder, "map");
        for (int n = 0; n < 50; n++) {
            holder.config().set("list", Collections.singletonList(n));
            holder.config().set("map", Collections.singletonMap("key", n));
            holder.reload();
            assertEquals(Integer.valueOf(n), list.get(0));
            assertEquals(Integer.valueOf(n), map.get("key"));
        }
    }
}
