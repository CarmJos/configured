package cc.carm.lib.configuration.source.json;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonParseException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;

public class SharedFileTest {

    private static final int ROUNDS = 20;
    private static final int TIMEOUT_SECONDS = 10;

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void concurrentSavesAndReloadsSeeCompleteSnapshotsThroughEquivalentPaths() throws Exception {
        File file = new File(temp.getRoot(), "settings.json");
        File alias = new File(temp.getRoot(), "./settings.json");
        JSONSource seed = snapshot(file, "seed");
        seed.save();
        JSONSource first = snapshot(file, "first");
        JSONSource second = snapshot(alias, "second");
        JSONSource reader = JSONConfigFactory.from(alias).build().config();
        List<Map<String, Object>> snapshots = Arrays.asList(seed.original(), first.original(), second.original());

        CyclicBarrier start = new CyclicBarrier(3);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            Future<?> firstWriter = pool.submit(() -> {
                saveRepeatedly(first, start);
                return null;
            });
            Future<?> secondWriter = pool.submit(() -> {
                saveRepeatedly(second, start);
                return null;
            });
            Future<?> concurrentReader = pool.submit(() -> {
                for (int round = 0; round < ROUNDS; round++) {
                    start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    reader.reload();
                    assertTrue("Expected a complete snapshot", snapshots.contains(reader.original()));
                }
                return null;
            });
            concurrentReader.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            firstWriter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            secondWriter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        reader.reload();
        assertTrue(first.original().equals(reader.original()) || second.original().equals(reader.original()));
        first.save();
        reader.reload();
        assertEquals(first.original(), reader.original());
        assertDirectoryContents(temp.getRoot(), "settings.json");
    }

    @Test
    public void concurrentInitializationLoadsCompleteDefaults() throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = pool.submit(() -> {
                initializeRepeatedly(start, "settings.json");
                return null;
            });
            Future<?> second = pool.submit(() -> {
                initializeRepeatedly(start, "./settings.json");
                return null;
            });
            first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        for (int round = 0; round < ROUNDS; round++) {
            File directory = new File(temp.getRoot(), "defaults-" + round);
            JSONSource source = JSONConfigFactory.from(directory, "settings.json").build().config();
            assertEquals("from resource", source.get("message"));
            assertDirectoryContents(directory, "settings.json");
        }
    }

    @Test
    public void slowDeserializerDoesNotBlockOtherHoldersOrChangeItsOpenSnapshot() throws Exception {
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean pauseRead = new AtomicBoolean();

        File slowFile = new File(temp.getRoot(), "slow.json");
        JSONSource seed = JSONConfigFactory.from(slowFile).build().config();
        seed.set("message", "slow");
        seed.save();
        JsonDeserializer<LinkedHashMap<?, ?>> deserializer = (json, type, context) -> {
            if (pauseRead.get()) {
                reading.countDown();
                try {
                    assertTrue("Timed out waiting to resume reload", release.await(2 * TIMEOUT_SECONDS, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new JsonParseException(e);
                }
            }
            return JSONSource.DEFAULT_GSON.fromJson(json, type);
        };
        JSONSource slow = JSONConfigFactory.from(slowFile).gson(new GsonBuilder()
            .registerTypeAdapter(LinkedHashMap.class, deserializer).create()).build().config();
        File otherFile = new File(temp.getRoot(), "other.json");
        JSONSource other = JSONConfigFactory.from(otherFile).build().config();
        pauseRead.set(true);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> reload = pool.submit(() -> {
                slow.reload();
                return null;
            });
            assertTrue("Reload did not reach the deserializer", reading.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            Future<?> save = pool.submit(() -> {
                other.set("message", "other");
                other.save();
                other.reload();
                assertEquals("other", other.get("message"));
                seed.set("message", "updated");
                seed.save();
                return null;
            });

            save.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            release.countDown();
            reload.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertEquals("slow", slow.get("message"));
            slow.reload();
            assertEquals("updated", slow.get("message"));
        } finally {
            release.countDown();
            pool.shutdownNow();
        }

        assertDirectoryContents(temp.getRoot(), "other.json", "slow.json");
    }

    private static JSONSource snapshot(File file, String marker) {
        JSONSource source = JSONConfigFactory.from(file).build().config();
        source.set("marker", marker);
        source.set("payload", String.join("", Collections.nCopies(8192, marker)));
        return source;
    }

    private static void saveRepeatedly(JSONSource source, CyclicBarrier start) throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            source.save();
        }
    }

    private void initializeRepeatedly(CyclicBarrier start, String fileName) throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            File directory = new File(temp.getRoot(), "defaults-" + round);
            start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            JSONSource source = JSONConfigFactory.from(directory, fileName)
                .resourcePath("defaults.json").build().config();
            assertEquals("from resource", source.get("message"));
        }
    }

    private static void assertDirectoryContents(File directory, String... names) {
        String[] contents = directory.list();
        assertNotNull(contents);
        Arrays.sort(contents);
        assertArrayEquals(names, contents);
    }
}
