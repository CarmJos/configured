package cc.carm.lib.configuration.source.yaml;

import cc.carm.lib.configuration.source.option.FileConfigOptions;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class YAMLSourceTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void reloadDecodesTheConfiguredCharsetAndPreservesUnicode() throws Exception {
        File file = temp.newFile("config.yml");
        String prefix = "message: \"";
        StringBuilder value = new StringBuilder();
        while (prefix.length() + value.length() < 1022) {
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
    public void loadFromStringPreservesBomAndMalformedSurrogateHandling() throws Exception {
        YAMLSource source = YAMLConfigFactory.from(temp.newFile("empty.yml")).build().config();

        assertTrue(source.loadFromString("\uFEFF").isEmpty());
        assertEquals("a?b?", source.loadFromString("\uFEFFmessage: \"a\uD800b\uDC00\"").get("message"));
    }
}
