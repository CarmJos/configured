package cc.carm.lib.configuration.source.temp;

import cc.carm.lib.configuration.source.option.StandardOptions;
import cc.carm.lib.configuration.source.section.ImmutableSection;
import cc.carm.lib.configuration.source.section.SourcedSection;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SectionLookupTest {

    @Test
    public void missingPathsLeaveTheSourceUnchanged() {
        TempSource source = TempConfigFactory.create().build().config();
        source.set("server.port", 8080);
        source.set("empty", null);
        Map<String, Object> before = source.asMap();

        assertNull(source.get("server.port.number"));
        assertFalse(source.section().contains("missing.child"));
        source.remove("empty.child");
        source.remove("another.missing.key");
        assertEquals(before, source.asMap());
    }

    @Test
    public void missingSectionsAndBooleansRespectTheirDefaults() {
        TempSource source = TempConfigFactory.create().build().config();
        assertNull(ImmutableSection.of(source).getSection("missing"));
        assertFalse(source.getBoolean("missing"));
        assertNull(source.getBoolean("missing", null));
    }

    @Test
    public void presenceMatchesFlattenedKeysIncludingLiteralSeparators() {
        TempSource source = TempConfigFactory.create()
            .option(StandardOptions.PATH_SEPARATOR, '/')
            .defaults(data -> {
                data.put("a/b", Collections.singletonMap("c/d", 1));
                data.put("a", Collections.singletonMap("other", 2));
            }).build().config();
        source.set("server/http/port", null);
        source.set("literal.dot", false);

        for (String path : source.getKeys(true)) {
            assertTrue(path, source.contains(path));
        }
        assertFalse(source.contains("a/b/c"));
        assertFalse(source.contains("server/http/missing"));
        assertFalse(source.containsValue("server/http/port"));
        source.remove("server/http/port");
        assertFalse(source.contains("server/http/port"));
        source.set("a/other/key", 3);
        assertEquals(3, source.get("a/other/key"));
    }

    @Test
    public void readAndRemovalUseTheSameChildPathAsWrites() {
        TempSource source = TempConfigFactory.create().build().config();
        source.rootSection = new SourcedSection(source, Collections.emptyMap(), null, "") {
            @Override
            public String childPath(String path) {
                return "server.old".equals(path) ? "new" : super.childPath(path);
            }
        };
        source.set("server.old", 42);
        assertEquals(42, source.get("server.new"));
        assertEquals(42, source.get("server.old"));
        source.remove("server.old");
        assertFalse(source.contains("server.new"));
    }

    @Test
    public void presenceChecksDoNotEnumerateTheTree() {
        TempSource source = TempConfigFactory.create().build().config();
        source.rootSection = new SourcedSection(source, Collections.emptyMap(), null, "") {
            @Override
            public Set<String> getKeys(boolean deep) {
                throw new AssertionError("Single-key lookup should not enumerate keys");
            }
        };
        source.set("server.port", 8080);
        assertTrue(source.contains("server.port"));
        assertFalse(source.contains("other.value"));
    }

}
