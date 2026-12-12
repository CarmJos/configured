package cc.carm.lib.configuration.source.json;

import cc.carm.lib.configuration.source.section.SourcedSection;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonSerializer;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class SourceLockTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void customDeserializersCanReadThePreviousDocumentDuringReload() throws Exception {
        File file = temp.newFile();
        JSONSource writer = JSONConfigFactory.from(file).build().config();
        writer.set("value", "old");
        writer.save();
        AtomicReference<JSONSource> active = new AtomicReference<>();
        JsonDeserializer<LinkedHashMap<?, ?>> deserializer = (json, type, context) -> {
            JSONSource source = active.get();
            if (source != null) {
                assertFalse(Thread.holdsLock(source));
                assertEquals("old", source.get("value"));
            }
            return JSONSource.DEFAULT_GSON.fromJson(json, type);
        };
        JSONSource reader = JSONConfigFactory.from(file)
            .gson(builder -> builder.registerTypeAdapter(LinkedHashMap.class, deserializer)).build().config();
        active.set(reader);
        writer.set("value", "new");
        writer.save();
        reader.reload();
        assertEquals("new", reader.get("value"));
    }

    @Test
    public void slowSerializerDoesNotLockTheSourceOrSeeLaterSectionMutations() throws Exception {
        File file = temp.newFile();
        CountDownLatch serializing = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        JsonSerializer<SourcedSection> serializer = (section, type, context) -> {
            serializing.countDown();
            assertFalse(Thread.holdsLock(section.source()));
            try {
                assertTrue(resume.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
            return context.serialize(section.data());
        };
        JSONSource source = JSONConfigFactory.from(file)
            .gson(builder -> builder.registerTypeAdapter(SourcedSection.class, serializer)).build().config();
        source.set("nested.value", "before");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> save = pool.submit(() -> {
                source.save();
                return null;
            });
            assertTrue(serializing.await(5, TimeUnit.SECONDS));
            pool.submit(() -> source.set("nested.value", "after")).get(5, TimeUnit.SECONDS);
            resume.countDown();
            save.get(5, TimeUnit.SECONDS);
            assertEquals("before", JSONConfigFactory.from(file).build().config().get("nested.value"));
            assertEquals("after", source.get("nested.value"));
            assertTrue(source.toString().contains("after"));
        } finally {
            resume.countDown();
            pool.shutdownNow();
        }
    }
}
