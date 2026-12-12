package cc.carm.lib.configuration.adapter;

import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.temp.TempConfigFactory;
import org.junit.Test;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ValueAdapterRegistryTest {

    @Test
    public void constructedTypeMatchesCapturedTypeAndOwnsItsArguments() {
        Type[] arguments = {String.class, ValueType.ofList(Integer.class).getType()};
        ValueType<Map<String, List<Integer>>> constructed = ValueType.of(Map.class, arguments);
        ValueType<Map<String, List<Integer>>> captured = new ValueType<Map<String, List<Integer>>>() {};

        arguments[0] = Integer.class;
        ParameterizedType type = (ParameterizedType) constructed.getType();
        type.getActualTypeArguments()[1] = String.class;

        assertEquals(captured.getType(), type);
        assertEquals(type, captured.getType());
        assertEquals(captured, constructed);
        assertEquals(captured.hashCode(), constructed.hashCode());
        assertNotEquals(ValueType.ofMap(String.class, String.class), constructed);
        assertEquals(new ValueType<Map.Entry<String, Integer>>() {},
            ValueType.of(Map.Entry.class, String.class, Integer.class));
        assertSame(ValueType.of(SpecificValue.class), ValueType.of(new SpecificValue()));
        assertSame(ValueType.INTEGER, ValueType.of(Integer.class));
        assertSame(ValueType.ofList(Integer.class), ValueType.ofList(ValueType.INTEGER));
    }

    @Test
    public void equivalentGenericLookupsShareEntriesAndMatchExactAdapters() throws Exception {
        ConfigurationHolder<?> holder = TempConfigFactory.create().build();
        ValueAdapterRegistry registry = holder.adapters();
        ValueType<List<Integer>> captured = new ValueType<List<Integer>>() {};
        ValueAdapter<List<String>> strings = new ValueAdapter<>(ValueType.ofList(String.class), null,
            (provider, type, data) -> Collections.singletonList(data.toString()));
        ValueAdapter<List<Integer>> integers = new ValueAdapter<>(captured, null,
            (provider, type, data) -> Collections.singletonList(Integer.valueOf(data.toString())));

        assertNull(registry.adapterOf(captured));
        assertNull(registry.adapterOf(ValueType.ofList(Integer.class)));
        assertEquals(1, registry.adapterCache.size());

        registry.register(strings, integers);
        assertSame(strings, registry.adapterOf(ValueType.ofList(String.class)));
        assertSame(integers, registry.adapterOf(ValueType.ofList(Integer.class)));
        assertSame(integers, registry.adapterOf(captured));
        assertEquals(Collections.singletonList(17), holder.deserialize(ValueType.ofList(Integer.class), "17"));
        assertEquals(2, registry.adapterCache.size());
        registry.register(integers);
        registry.unregister(SpecificValue.class);
        assertEquals(2, registry.adapterCache.size());
    }

    @Test
    public void registrationInvalidatesCachedMissesAndFallbacks() {
        ValueAdapterRegistry registry = new ValueAdapterRegistry();
        ValueAdapter<BaseValue> base = new ValueAdapter<>(ValueType.of(BaseValue.class));
        ValueAdapter<SpecificValue> specific = new ValueAdapter<>(ValueType.of(SpecificValue.class));

        assertNull(registry.adapterOf(SpecificValue.class));
        registry.register(base);
        assertSame(base, registry.adapterOf(SpecificValue.class));
        registry.register(specific);
        assertSame(specific, registry.adapterOf(SpecificValue.class));
        registry.unregister(SpecificValue.class);
        assertSame(base, registry.adapterOf(SpecificValue.class));
        registry.unregister(BaseValue.class);
        assertNull(registry.adapterOf(SpecificValue.class));
    }

    @Test
    public void standardAdapterCustomizationStaysWithItsHolder() throws Exception {
        ConfigurationHolder<?> customized = TempConfigFactory.create().build();
        ConfigurationHolder<?> defaults = TempConfigFactory.create().build();
        customized.adapters().register(ValueType.INTEGER,
            (holder, type, value) -> "custom:" + value,
            (holder, type, source) -> 99);

        assertEquals("custom:42", customized.serialize(42));
        assertEquals(Integer.valueOf(99), customized.deserialize(Integer.class, "42"));
        assertEquals(42, defaults.serialize(42));
        assertEquals(Integer.valueOf(42), defaults.deserialize(Integer.class, "42"));
        assertEquals(42, TempConfigFactory.create().build().serialize(42));

        assertEquals(Boolean.TRUE, defaults.deserialize(Boolean.class, " EnAbLeD "));
        assertEquals(Boolean.FALSE, defaults.deserialize(Boolean.class, " OFF "));
        assertEquals(Boolean.FALSE, defaults.deserialize(boolean.class, "yes"));
    }

    @Test
    public void conversionsContinueDuringAdapterRegistration() throws Exception {
        ConfigurationHolder<?> holder = TempConfigFactory.create().build();
        ValueAdapterRegistry registry = holder.adapters();
        ValueAdapter<SpecificValue> adapter = new ValueAdapter<>(ValueType.of(SpecificValue.class));
        ExecutorService workers = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> readers = new ArrayList<>();
        try {
            Future<?> writer = workers.submit(() -> {
                start.await();
                for (int i = 0; i < 1000; i++) {
                    registry.register(adapter);
                    assertSame(adapter, registry.adapterOf(SpecificValue.class));
                    registry.unregister(SpecificValue.class);
                    assertNull(registry.adapterOf(SpecificValue.class));
                }
                return null;
            });
            for (int i = 0; i < 3; i++) {
                readers.add(workers.submit(() -> {
                    start.await();
                    for (int j = 0; j < 1000; j++) {
                        assertEquals(42, holder.serialize(42));
                        assertEquals(Collections.singletonList(42), holder.deserialize(
                            ValueType.ofList(Integer.class), Collections.singletonList("42")));
                        ValueAdapter<SpecificValue> current = registry.adapterOf(SpecificValue.class);
                        assertTrue(current == null || current == adapter);
                    }
                    return null;
                }));
            }
            start.countDown();
            writer.get(10, TimeUnit.SECONDS);
            for (Future<?> reader : readers) reader.get(10, TimeUnit.SECONDS);
            assertNull(registry.adapterOf(SpecificValue.class));
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    public void overriddenSettersRunOutsideRegistryLock() throws Exception {
        ConfigurationHolder<?> holder = TempConfigFactory.create().build();
        ValueAdapterRegistry registry = holder.adapters();
        ValueType<SpecificValue> type = ValueType.of(SpecificValue.class);
        ValueAdapter<SpecificValue> adapter = new ValueAdapter<SpecificValue>(type) {
            @Override
            public ValueAdapter<SpecificValue> serializer(ValueSerializer<SpecificValue> serializer) {
                assertFalse(Thread.holdsLock(registry));
                return super.serializer(serializer);
            }

            @Override
            public ValueAdapter<SpecificValue> parser(ValueParser<SpecificValue> parser) {
                assertFalse(Thread.holdsLock(registry));
                return super.parser(parser);
            }
        };
        registry.register(adapter);

        ValueSerializer<SpecificValue> serializer = (provider, valueType, value) -> "custom";
        ValueParser<SpecificValue> parser = (provider, valueType, data) -> new SpecificValue();
        registry.register(type, serializer);
        registry.register(type, parser);
        assertSame(serializer, adapter.serializer());
        assertSame(parser, adapter.parser());

        registry.register(type, serializer, parser);
        registry.register(ValueType.STRING, type, value -> new SpecificValue(), value -> "derived");
        assertSame(adapter, registry.adapterOf(type));
        assertEquals("derived", holder.serialize(new SpecificValue()));
        assertTrue(holder.deserialize(type, "input") instanceof SpecificValue);
    }

    @Test
    public void concurrentRegistrationsKeepBuiltInAdapterPairsTogether() throws Exception {
        ConfigurationHolder<?> holder = TempConfigFactory.create().build();
        ValueAdapterRegistry registry = holder.adapters();
        ValueAdapter<Integer> adapter = registry.adapterOf(ValueType.INTEGER);
        ValueSerializer<Integer> firstSerializer = (provider, type, value) -> "first";
        ValueParser<Integer> firstParser = (provider, type, data) -> 1;
        ValueSerializer<Integer> secondSerializer = (provider, type, value) -> "second";
        ValueParser<Integer> secondParser = (provider, type, data) -> 2;
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CyclicBarrier paired = new CyclicBarrier(2);
        try {
            Future<?> first = workers.submit(() -> {
                for (int i = 0; i < 1000; i++) {
                    paired.await(5, TimeUnit.SECONDS);
                    registry.register(ValueType.INTEGER, firstSerializer, firstParser);
                    paired.await(5, TimeUnit.SECONDS);
                    ValueSerializer<Integer> serializer = adapter.serializer();
                    assertTrue(serializer == firstSerializer || serializer == secondSerializer);
                    assertSame(serializer == firstSerializer ? firstParser : secondParser, adapter.parser());
                }
                return null;
            });
            Future<?> second = workers.submit(() -> {
                for (int i = 0; i < 1000; i++) {
                    paired.await(5, TimeUnit.SECONDS);
                    registry.register(ValueType.INTEGER, secondSerializer, secondParser);
                    paired.await(5, TimeUnit.SECONDS);
                }
                return null;
            });
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        } finally {
            workers.shutdownNow();
        }
    }

    private static class BaseValue {}

    private static final class SpecificValue extends BaseValue {}
}
