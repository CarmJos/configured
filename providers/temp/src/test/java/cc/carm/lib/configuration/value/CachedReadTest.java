package cc.carm.lib.configuration.value;

import cc.carm.lib.configuration.adapter.ValueAdapter;
import cc.carm.lib.configuration.adapter.ValueType;
import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.temp.TempConfigFactory;
import cc.carm.lib.configuration.value.standard.ConfiguredList;
import cc.carm.lib.configuration.value.standard.ConfiguredMap;
import cc.carm.lib.configuration.value.standard.ConfiguredValue;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

public class CachedReadTest {

    private final ConfigurationHolder<?> holder = TempConfigFactory.create().build();

    @Test
    public void skipEmptyContainersForPopulatedCaches() {
        AtomicInteger allocations = new AtomicInteger();
        ValueAdapter<String> adapter = new ValueAdapter<>(ValueType.STRING);
        ConfiguredList<String> list = new ConfiguredList<>(
            new ValueManifest<>(ValueType.ofList(String.class)), () -> {
                allocations.incrementAndGet();
                return new ArrayList<>();
            }, adapter);
        ConfiguredMap<String, String> map = new ConfiguredMap<>(
            new ValueManifest<>(ValueType.ofMap(String.class, String.class)), () -> {
                allocations.incrementAndGet();
                return new LinkedHashMap<>();
            }, adapter, adapter);
        list.initialize(holder, "items");
        map.initialize(holder, "labels");

        List<String> items = Collections.singletonList("one");
        Map<String, String> labels = Collections.singletonMap("first", "one");
        list.set(items);
        map.set(labels);
        assertSame(items, list.get());
        assertEquals("one", list.get(0));
        assertSame(labels, map.get());
        assertEquals("one", map.get("first"));
        assertEquals(0, allocations.get());

        list.set(null);
        map.set(null);
        list.defaults(items);
        map.defaults(labels);
        assertSame(items, list.get());
        assertSame(labels, map.get());

        list.defaults(() -> null);
        map.defaults(() -> null);
        allocations.set(0);
        assertNotSame(list.get(), list.get());
        assertNotSame(map.get(), map.get());
        assertEquals(4, allocations.get());
    }

    @Test
    public void emptyContainersStillPassThroughTheFallbackHook() {
        ConfiguredList<String> list = new ConfiguredList<String>(
            new ValueManifest<>(ValueType.ofList(String.class)), ArrayList::new, new ValueAdapter<>(ValueType.STRING)) {
            @Override
            protected List<String> getCachedOrDefault(List<String> emptyValue) {
                List<String> result = super.getCachedOrDefault(emptyValue);
                if (result != null && result == emptyValue) result.add("fallback");
                return result;
            }
        };
        list.initialize(holder, "items");
        list.set(null);
        assertEquals(Collections.singletonList("fallback"), list.get());
    }

    @Test
    public void formatTheDiagnosticOnlyWhenResolutionFails() {
        AtomicInteger formats = new AtomicInteger();
        ValueType<String> type = new ValueType<String>() {
            @Override
            public String toString() {
                formats.incrementAndGet();
                return "String";
            }
        };
        ConfiguredValue<String> name = ConfiguredValue.of(type);
        name.initialize(holder, "server.name");
        name.set("local");
        assertEquals("local", name.resolve());
        assertEquals(0, formats.get());

        name.set(null);
        NullPointerException ex = assertThrows(NullPointerException.class, name::resolve);
        assertEquals("Value(String) @[server.name] is null.", ex.getMessage());
        assertEquals(1, formats.get());
    }
}
