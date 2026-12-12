import cc.carm.lib.configuration.adapter.ValueAdapter;
import cc.carm.lib.configuration.adapter.ValueAdapterRegistry;
import cc.carm.lib.configuration.adapter.ValueType;
import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.hocon.HOCONConfigFactory;
import cc.carm.lib.configuration.source.hocon.HOCONSource;
import cc.carm.lib.configuration.source.json.JSONConfigFactory;
import cc.carm.lib.configuration.source.json.JSONSource;
import cc.carm.lib.configuration.source.temp.TempConfigFactory;
import cc.carm.lib.configuration.source.yaml.YAMLConfigFactory;
import cc.carm.lib.configuration.source.yaml.YAMLSource;
import cc.carm.lib.configuration.value.standard.ConfiguredValue;
import com.sun.management.ThreadMXBean;
import com.typesafe.config.ConfigFactory;
import org.yaml.snakeyaml.constructor.BaseConstructor;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Run with the same JDK, JVM options and dependencies against each version. */
public final class ReloadMeasurements {
    private static final int HOCON_KEYS = 300;
    private static final int YAML_KEYS = 40;

    private static volatile Object sink;

    private final ThreadMXBean allocations;
    private final long threadId = Thread.currentThread().getId();

    private ReloadMeasurements() {
        java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        if (!(bean instanceof ThreadMXBean)) {
            throw new IllegalStateException("The JVM must expose com.sun.management.ThreadMXBean");
        }
        allocations = (ThreadMXBean) bean;
        if (!allocations.isThreadAllocatedMemorySupported()) {
            throw new IllegalStateException("The JVM must support per-thread allocation accounting");
        }
        if (!allocations.isThreadAllocatedMemoryEnabled()) {
            allocations.setThreadAllocatedMemoryEnabled(true);
        }
    }

    public static void main(String[] args) throws Exception {
        ReloadMeasurements benchmark = new ReloadMeasurements();
        System.out.println("JDK " + System.getProperty("java.version"));
        System.out.printf("%-43s %12s %14s %14s%n", "operation", "iterations", "bytes/op", "ns/op");
        benchmark.configuredValue();
        benchmark.adapterCache();
        benchmark.conversions();
        benchmark.hocon(false);
        benchmark.hocon(true);
        benchmark.yaml();
        benchmark.json();
    }

    private void configuredValue() throws Exception {
        ConfigurationHolder<?> holder = TempConfigFactory.create().build();
        holder.config().set("number", "42");
        ConfiguredValue<Integer> value = ConfiguredValue.of(Integer.class, -1);
        value.initialize(holder, "number");
        require(Integer.valueOf(42).equals(value.resolve()), "Configured value");
        measure("ConfiguredValue.resolve (cache hit)", 100_000, 1_000_000, value::resolve);
    }

    private void adapterCache() throws Exception {
        InspectableRegistry registry = new InspectableRegistry();
        ValueType<List<Integer>> captured = new ValueType<List<Integer>>() {};
        ValueAdapter<List<Integer>> adapter = new ValueAdapter<>(captured);
        registry.register(adapter);
        require(registry.adapterOf(ValueType.ofList(Integer.class)) == adapter, "Generic adapter");

        measure("Generic adapter register + lookup", 2_000, 8_000, () -> {
            registry.register(adapter);
            return registry.adapterOf(ValueType.ofList(Integer.class));
        });
        measure("Generic adapter equivalent lookup", 2_000, 8_000,
            () -> registry.adapterOf(ValueType.ofList(Integer.class)));
        require(sink == adapter, "Adapter lookup after repeated registration");
        System.out.println("Generic adapter cache entries = " + registry.cachedEntries());
    }

    private void conversions() throws Exception {
        ConfigurationHolder<?> holder = TempConfigFactory.create().build();
        List<Map<String, List<String>>> input = new ArrayList<>();
        for (int row = 0; row < 8; row++) {
            Map<String, List<String>> settings = new LinkedHashMap<>();
            for (int column = 0; column < 4; column++) {
                settings.put("key_" + column, Arrays.asList(" EnAbLeD ", " OFF ", "true", "false"));
            }
            input.add(settings);
        }
        ValueType<List<Map<String, List<Boolean>>>> outputType = new ValueType<List<Map<String, List<Boolean>>>>() {};
        Object serialized = holder.serialize(input);
        require(input.equals(serialized), "Nested list/map serialization");
        require(Arrays.asList(true, false, true, false).equals(
            holder.deserialize(outputType, serialized).get(0).get("key_0")), "Nested list/map deserialization");

        measure("Nested List/Map serialize", 1_000, 5_000, () -> holder.serialize(input));
        measure("Nested List/Map deserialize", 1_000, 5_000, () -> holder.deserialize(outputType, serialized));
        measure("Boolean deserialize (mixed case)", 25_000, 250_000,
            () -> holder.deserialize(Boolean.class, " EnAbLeD "));
    }

    private void hocon(boolean nested) throws Exception {
        Path file = Files.createTempFile("configured-measure-", ".conf");
        try {
            HOCONSource source = HOCONConfigFactory.from(file.toFile()).build().config();
            String prefix = nested ? "group.setting_" : "setting_";
            for (int i = 0; i < HOCON_KEYS; i++) {
                source.set(prefix + i, i);
            }
            String last = prefix + (HOCON_KEYS - 1);
            require(ConfigFactory.parseString(source.saveToString()).getInt(last) == HOCON_KEYS - 1, last);
            measure(nested ? "HOCON saveToString (300 nested siblings)" : "HOCON saveToString (300 top-level keys)",
                10, 25, source::saveToString);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private void yaml() throws Exception {
        Path file = Files.createTempFile("configured-measure-", ".yaml");
        try {
            StringBuilder document = new StringBuilder("group:\n");
            for (int i = 0; i < YAML_KEYS; i++) {
                document.append("  setting_").append(i).append(": [one, two, three]\n");
            }
            String yaml = document.toString();
            Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
            YAMLSource source = YAMLConfigFactory.from(file.toFile()).build().config();
            String last = "group.setting_" + (YAML_KEYS - 1);
            require(Arrays.asList("one", "two", "three").equals(source.get(last)), last);
            Map<?, ?> nodes = retainedNodes(source);
            int initialNodes = nodes.size();
            measure("YAML loadFromString (40 sequences)", 30, 80, () -> source.loadFromString(yaml));
            int afterLoad = nodes.size();

            measure("YAML reload from file (40 sequences)", 30, 80, () -> {
                source.reload();
                return source.section();
            });
            require(Arrays.asList("one", "two", "three").equals(source.get(last)), last);
            System.out.printf("YAML constructor node entries (initial / after load / after reload) = %d / %d / %d%n",
                initialNodes, afterLoad, nodes.size());
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private void json() throws Exception {
        Path file = Files.createTempFile("configured-measure-", ".json");
        try {
            JSONSource source = JSONConfigFactory.from(file.toFile()).build().config();
            for (int i = 0; i < 40; i++) {
                source.set("group.setting_" + i, Arrays.asList("one", "two", "three"));
            }
            measure("JSON save to file (40 sequences)", 30, 80, () -> {
                source.save();
                return source.section();
            });
            measure("JSON reload from file (40 sequences)", 30, 80, () -> {
                source.reload();
                return source.section();
            });
            require(Arrays.asList("one", "two", "three").equals(source.get("group.setting_39")), "JSON round trip");
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static Map<?, ?> retainedNodes(YAMLSource source) throws Exception {
        Field constructor = YAMLSource.class.getDeclaredField("yamlConstructor");
        constructor.setAccessible(true);
        Field nodes = BaseConstructor.class.getDeclaredField("constructedObjects");
        nodes.setAccessible(true);
        return (Map<?, ?>) nodes.get(constructor.get(source));
    }

    private void measure(String name, int warmup, int repetitions, Operation operation) throws Exception {
        for (int i = 0; i < warmup; i++) {
            sink = operation.run();
        }

        long bytesBefore = allocations.getThreadAllocatedBytes(threadId);
        long start = System.nanoTime();
        for (int i = 0; i < repetitions; i++) {
            sink = operation.run();
        }
        long elapsed = System.nanoTime() - start;
        long bytes = allocations.getThreadAllocatedBytes(threadId) - bytesBefore;

        System.out.printf(Locale.ROOT, "%-43s %12d %14.1f %14.1f%n",
            name, repetitions, (double) bytes / repetitions, (double) elapsed / repetitions);
    }

    private static void require(boolean valid, String description) {
        if (!valid) throw new IllegalStateException(description);
    }

    @FunctionalInterface
    private interface Operation {
        Object run() throws Exception;
    }

    private static final class InspectableRegistry extends ValueAdapterRegistry {
        int cachedEntries() {
            return adapterCache.size();
        }
    }
}
