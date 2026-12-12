package cc.carm.lib.configuration.source.json;

import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.section.SourcedSection;
import cc.carm.lib.configuration.value.standard.ConfiguredValue;
import com.google.gson.JsonSyntaxException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class JSONSourceTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void failedReloadLeavesTheLastSuccessfulDocumentAndCacheIntact() throws Exception {
        File file = temp.newFile();
        Files.write(file.toPath(), "{\"port\": 80}".getBytes(StandardCharsets.UTF_8));
        ConfigurationHolder<JSONSource> holder = JSONConfigFactory.from(file).build();
        JSONSource source = holder.config();
        ConfiguredValue<Integer> port = ConfiguredValue.of(Integer.class);
        port.initialize(holder, "port");
        assertEquals(Integer.valueOf(80), port.resolve());
        SourcedSection original = source.section();
        long timestamp = source.getLastUpdateMillis();

        Files.write(file.toPath(), "{\"port\":".getBytes(StandardCharsets.UTF_8));
        assertThrows(JsonSyntaxException.class, holder::reload);
        assertSame(original, source.section());
        assertEquals(timestamp, source.getLastUpdateMillis());
        assertFalse(port.cacheExpired());
        assertEquals(Integer.valueOf(80), port.resolve());

        Files.write(file.toPath(), "{\"port\": 8080}".getBytes(StandardCharsets.UTF_8));
        holder.reload();
        assertEquals(Integer.valueOf(8080), port.resolve());
        Files.write(file.toPath(), "{\"port\": 443}".getBytes(StandardCharsets.UTF_8));
        source.initialize();
        assertEquals(Integer.valueOf(443), port.resolve());
    }

    @Test
    public void serializationFailureDoesNotTruncateTheFile() throws Exception {
        File file = temp.newFile();
        byte[] original = "{\"message\": \"hello\"}".getBytes(StandardCharsets.UTF_8);
        Files.write(file.toPath(), original);
        JSONSource source = JSONConfigFactory.from(file).build().config();
        source.set("number", Double.NaN);
        assertThrows(IllegalArgumentException.class, source::save);
        assertArrayEquals(original, Files.readAllBytes(file.toPath()));

        source.remove("number");
        source.set("message", "world");
        source.save();
        source.reload();
        assertEquals("world", source.get("message"));
    }

    @Test
    public void saveAndReloadOnOneSourceNeverExposeAnEmptyFile() throws Exception {
        File file = temp.newFile();
        Files.write(file.toPath(), "{\"message\":\"hello\"}".getBytes(StandardCharsets.UTF_8));
        ConfigurationHolder<JSONSource> holder = JSONConfigFactory.from(file).build();
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> writer = pool.submit(() -> {
                for (int i = 0; i < 30; i++) {
                    start.await(5, TimeUnit.SECONDS);
                    holder.save();
                }
                return null;
            });
            Future<?> reader = pool.submit(() -> {
                for (int i = 0; i < 30; i++) {
                    start.await(5, TimeUnit.SECONDS);
                    holder.reload();
                    assertEquals("hello", holder.config().get("message"));
                }
                return null;
            });
            reader.get(15, TimeUnit.SECONDS);
            writer.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void copiesDefaultsWhenTheFileHasNoParentComponent() {
        File file = new File(temp.getRoot(), "settings.json") {
            @Override
            public File getParentFile() {
                return null;
            }
        };
        JSONSource source = JSONConfigFactory.from(file).resourcePath("defaults.json").build().config();
        assertEquals("from resource", source.get("message"));
    }
}
