package cc.carm.lib.configuration.source.yaml;

import cc.carm.lib.configuration.commentable.CommentableMeta;
import cc.carm.lib.configuration.function.DataConsumer;
import cc.carm.lib.configuration.source.option.FileConfigOptions;
import cc.carm.lib.configuration.source.option.StandardOptions;
import cc.carm.lib.configuration.source.section.SourcedSection;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.yaml.snakeyaml.constructor.BaseConstructor;
import org.yaml.snakeyaml.constructor.DuplicateKeyException;
import org.yaml.snakeyaml.nodes.SequenceNode;

import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.AbstractList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class YAMLSourceTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void commentLookupsDoNotRetainTransientPathsAcrossSaves() throws Exception {
        YAMLSource source = YAMLConfigFactory.from(temp.newFile())
            .option(StandardOptions.PATH_SEPARATOR, '/')
            .header("Header").footer("Footer").build().config();
        source.holder().metadata("group").set(CommentableMeta.INLINE,
            Collections.singletonMap("nested/*", "parent"));
        source.holder().metadata("group/nested").set(CommentableMeta.INLINE,
            Collections.singletonMap("key", "nearer parent"));
        source.holder().metadata("group/nested/direct").set(CommentableMeta.INLINE,
            Collections.singletonMap(null, "direct"));
        int registered = source.holder().metadata().size();
        assertEquals(Collections.singletonList("Header"), source.getHeaderComments(null));
        assertEquals(Collections.singletonList("Footer"), source.getFooterComments(null));
        assertEquals("direct", source.getInlineComment("group/nested/direct"));
        assertEquals("parent", source.getInlineComment("group/nested/key"));

        for (int i = 0; i < 3; i++) {
            String key = "changing" + i;
            source.set(key, i);
            source.save();
            source.reload();
            assertEquals(i, source.get(key));
            source.remove(key);
        }
        assertEquals(registered, source.holder().metadata().size());
    }

    @Test
    public void reloadDecodesTheConfiguredCharsetAndPreservesUnicode() throws Exception {
        File file = temp.newFile("config.yml");
        String prefix = "message: \"";
        StringBuilder value = new StringBuilder();
        while (prefix.length() + value.length() < 4094) {
            value.append('a');
        }
        value.append("\uD83C\uDF0F \u6D4B\u8BD5");

        Files.write(file.toPath(), ("\uFEFF" + prefix + value + "\"\n").getBytes(StandardCharsets.UTF_16LE));
        YAMLSource source = YAMLConfigFactory.from(file)
            .option(FileConfigOptions.CHARSET, StandardCharsets.UTF_16LE)
            .build()
            .config();
        assertEquals(value.toString(), source.get("message"));

        Files.write(file.toPath(), "message: \"\u00E9\"\n".getBytes(StandardCharsets.UTF_16LE));
        source.reload();
        assertEquals("\u00E9", source.get("message"));
    }

    @Test
    public void directLoadingPreservesLiteralKeysAndSectionParents() throws Exception {
        YAMLSource source = YAMLConfigFactory.from(temp.newFile()).build().config();
        SourcedSection parsed = source.loadFromString("literal.key:\n"
            + "  items: [first, {name: second}]\n"
            + "  empty: {}\n"
            + "  missing: null\n");
        SourcedSection child = (SourcedSection) parsed.data().get("literal.key");
        assertSame(parsed, child.parent());
        assertEquals("literal.key", child.path());
        assertTrue(child.getSection("empty").isEmpty());
        assertTrue(child.contains("missing"));
        SourcedSection item = (SourcedSection) child.getList("items").get(1);
        assertSame(child, item.parent());
        assertEquals("items[1]", item.path());
        assertEquals("second", item.get("name"));
        assertTrue(source.section().isEmpty());
    }

    @Test
    public void loadFromStringPreservesBomAndMalformedSurrogateHandling() throws Exception {
        YAMLSource source = YAMLConfigFactory.from(temp.newFile("empty.yml")).build().config();

        assertTrue(source.loadFromString("\uFEFF").isEmpty());
        assertEquals("a?b?", source.loadFromString("\uFEFFmessage: \"a\uD800b\uDC00\"").get("message"));
    }

    @Test
    public void reloadKeepsAliasesAndMergesWithoutRetainingDocumentNodes() throws Exception {
        File file = temp.newFile("config.yml");
        String document = "defaults: &defaults\n"
            + "  12: first\n"
            + "  date: 2024-06-07\n"
            + "override:\n"
            + "  <<: *defaults\n"
            + "  12: second\n"
            + "copy: *defaults\n";
        Files.write(file.toPath(), document.getBytes(StandardCharsets.UTF_8));
        YAMLSource source = YAMLConfigFactory.from(file)
            .loader(options -> options.setAllowDuplicateKeys(false))
            .build()
            .config();

        assertEquals("first", source.get("defaults.12"));
        assertEquals("second", source.get("override.12"));
        assertTrue(source.get("defaults.date") instanceof Date);
        assertSame(source.get("defaults.date"), source.get("override.date"));
        assertSame(source.get("defaults.date"), source.get("copy.date"));
        assertNoRetainedNodes(source);

        Files.write(file.toPath(), "duplicate: 1\nduplicate: 2\n".getBytes(StandardCharsets.UTF_8));
        assertThrows(DuplicateKeyException.class, source::reload);
        assertEquals("second", source.get("override.12"));
        assertNoRetainedNodes(source);

        Files.write(file.toPath(), "replacement: 3\n".getBytes(StandardCharsets.UTF_8));
        source.reload();
        assertEquals(3, source.get("replacement"));
        assertNoRetainedNodes(source);
    }

    @Test
    public void failedSerializationPreservesTheFileAndClearsRepresentationState() throws Exception {
        File file = temp.newFile("config.yml");
        byte[] original = "existing: value\n".getBytes(StandardCharsets.UTF_8);
        Files.write(file.toPath(), original);
        YAMLSource source = YAMLConfigFactory.from(file).build().config();
        AtomicBoolean fail = new AtomicBoolean(true);
        List<String> value = new AbstractList<String>() {
            @Override
            public String get(int index) {
                if (fail.get()) throw new IllegalStateException("serialization failed");
                return "recovered";
            }

            @Override
            public int size() {
                return 1;
            }
        };
        source.set("item", value);

        assertThrows(IllegalStateException.class, source::save);
        assertArrayEquals(original, Files.readAllBytes(file.toPath()));

        fail.set(false);
        SequenceNode node = (SequenceNode) source.yamlRepresenter.represent(value);
        assertEquals(1, node.getValue().size());
        source.save();
        source.reload();
        assertEquals(Collections.singletonList("recovered"), source.get("item"));
    }

    @Test
    public void renderingAnotherSourceNeverNestsTheTwoSourceMonitors() throws Exception {
        File file = temp.newFile("foreign.yml");
        YAMLSource writer = YAMLConfigFactory.from(temp.newFile()).build().config();
        YAMLSource foreign = new YAMLSource(writer.holder(), file, null) {
            @Override
            public Map<String, Object> getValues(boolean deep) {
                assertFalse(Thread.holdsLock(writer));
                return super.getValues(deep);
            }

            @Override
            public Map<String, Object> asMap() {
                assertFalse(Thread.holdsLock(writer));
                return super.asMap();
            }
        };
        foreign.set("server.port", 8080);
        assertEquals(8080, writer.loadFromString(writer.saveToString(foreign)).get("server.port"));
    }

    @Test
    public void savePropagatesWriteFailureWithoutRetrying() throws Exception {
        File configFile = temp.newFile("config.yml");
        YAMLSource source = YAMLConfigFactory.from(configFile).build().config();
        IOException failure = new IOException("write failed");
        class FailingSource extends YAMLSource {
            int attempts;

            FailingSource() {
                super(source.holder(), configFile, null);
            }

            @Override
            protected void fileWriter(DataConsumer<Writer> writer) throws IOException {
                assertFalse(Thread.holdsLock(this));
                attempts++;
                throw failure;
            }
        }
        FailingSource failing = new FailingSource();

        assertSame(failure, assertThrows(IOException.class, failing::save));
        assertEquals(1, failing.attempts);
    }

    private static void assertNoRetainedNodes(YAMLSource source) throws Exception {
        Field field = BaseConstructor.class.getDeclaredField("constructedObjects");
        field.setAccessible(true);
        assertTrue(((Map<?, ?>) field.get(source.yamlConstructor)).isEmpty());
    }
}
