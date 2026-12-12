package cc.carm.lib.configuration.source.hocon;

import cc.carm.lib.configuration.commentable.CommentableMeta;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigFactory;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class HOCONSourceTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void rendersWideConfigurationsWithCommentsAndPathExpressions() throws Exception {
        HOCONSource source = HOCONConfigFactory.from(temp.newFile("wide.conf")).build().config();
        for (int index = 0; index < 256; index++) {
            source.set("setting_" + index, index);
            source.set("group.nested.setting_" + index, index);
        }
        source.set("group.empty", Collections.emptyMap());
        source.original().put("container", Collections.singletonMap("existing", true));
        source.original().put("container.added", 7);
        source.original().put("replaced", "discarded");
        source.original().put("replaced.child", true);
        source.original().put("\"literal.key\"", "quoted");
        source.holder().metadata("container.added")
            .set(CommentableMeta.HEADER, Collections.singletonList("Nested value"));
        source.holder().metadata("setting_0")
            .set(CommentableMeta.HEADER, Collections.singletonList("Top-level value"));

        int registered = source.holder().metadata().size();
        String rendered = source.saveToString();
        assertEquals(registered, source.holder().metadata().size());
        Config output = ConfigFactory.parseString(rendered);
        for (int index = 0; index < 256; index++) {
            assertEquals(index, output.getInt("setting_" + index));
            assertEquals(index, output.getInt("group.nested.setting_" + index));
        }
        assertTrue(output.getObject("group.empty").isEmpty());
        assertTrue(output.getBoolean("container.existing"));
        assertEquals(7, output.getInt("container.added"));
        assertTrue(output.getBoolean("replaced.child"));
        assertEquals("quoted", output.getString("\"literal.key\""));
        assertTrue(rendered.contains("# Nested value"));
        assertTrue(rendered.contains("# Top-level value"));
    }

    @Test
    public void savesAndReloadsListsWithNestedListsAndObjects() throws Exception {
        File file = temp.newFile("lists.conf");
        Files.write(file.toPath(), "items = [one, {enabled = true}, [2, three]]\n".getBytes(StandardCharsets.UTF_8));
        HOCONSource source = HOCONConfigFactory.from(file).build().config();
        List<?> expected = Arrays.asList("one", Collections.singletonMap("enabled", true), Arrays.asList(2, "three"));

        source.save();
        assertEquals(expected, ConfigFactory.parseFile(file).getAnyRefList("items"));
        source.reload();
        assertEquals(expected, source.section().asMap().get("items"));
    }
}
