package cc.carm.lib.configuration.source.json;

import cc.carm.lib.configuration.source.option.FileConfigOptions;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class FilePublicationTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void partialWritesThroughBothProtectedHooksLeaveTheConfigIntact() throws Exception {
        File config = temp.newFile();
        JSONSource seed = JSONConfigFactory.from(config).build().config();
        seed.set("message", "intact");
        seed.save();
        byte[] expected = Files.readAllBytes(config.toPath());
        class TestSource extends JSONSource {
            TestSource() {
                super(seed.holder(), config, null);
            }

            void fail(boolean binary, IOException failure) throws Exception {
                if (binary) {
                    fileOutputStream(output -> {
                        output.write(42);
                        output.flush();
                        throw failure;
                    });
                } else {
                    fileWriter(writer -> {
                        writer.write("invalid");
                        writer.flush();
                        throw failure;
                    });
                }
            }

            void replace() throws Exception {
                fileOutputStream(output -> output.write("{\"message\":\"restored\"}".getBytes(StandardCharsets.UTF_8)));
            }
        }
        TestSource source = new TestSource();
        for (boolean binary : new boolean[]{false, true}) {
            IOException failure = new IOException("injected");
            assertSame(failure, assertThrows(IOException.class, () -> source.fail(binary, failure)));
            assertArrayEquals(expected, Files.readAllBytes(config.toPath()));
            assertArrayEquals(new String[]{config.getName()}, temp.getRoot().list());
        }
        source.replace();
        seed.reload();
        assertEquals("restored", seed.get("message"));
    }

    @Test
    public void unchangedSavesPreserveTimestampButStillDetectSameLengthExternalChanges() throws Exception {
        File file = temp.newFile();
        JSONSource first = JSONConfigFactory.from(file).build().config();
        first.set("marker", "abc");
        first.save();
        Path path = file.toPath();
        FileTime saved = Files.getLastModifiedTime(Files.setLastModifiedTime(path, FileTime.fromMillis(1234567800000L)));
        byte[] expected = Files.readAllBytes(path);
        first.save();
        assertEquals(saved, Files.getLastModifiedTime(path));

        JSONSource second = JSONConfigFactory.from(file).build().config();
        second.set("marker", "xyz");
        second.save();
        assertEquals(expected.length, Files.size(path));
        Files.setLastModifiedTime(path, saved);
        first.save();
        assertArrayEquals(expected, Files.readAllBytes(path));

        Files.delete(path);
        first.save();
        assertArrayEquals(expected, Files.readAllBytes(path));
    }

    @Test
    public void replacementPreservesAccessAndRejectsDirectories() throws Exception {
        File file = temp.newFile();
        Path path = file.toPath();
        AclFileAttributeView acl = Files.getFileAttributeView(path, AclFileAttributeView.class);
        List<AclEntry> permissions = acl == null ? null : acl.getAcl();
        JSONSource source = JSONConfigFactory.from(file).build().config();
        source.set("message", "first");
        source.save();
        if (acl != null) assertEquals(permissions, acl.getAcl());
        Files.delete(path);
        Files.createDirectory(path);
        source.set("message", "second");
        assertThrows(IOException.class, source::save);
        assertTrue(Files.isDirectory(path));
        assertArrayEquals(new String[]{file.getName()}, temp.getRoot().list());
    }

    @Test
    public void encodedContentAcrossBufferBoundariesSurvivesReplacement() throws Exception {
        File file = temp.newFile();
        JSONSource source = JSONConfigFactory.from(file)
            .option(FileConfigOptions.CHARSET, StandardCharsets.UTF_16LE).build().config();
        String prefix = String.join("", Collections.nCopies(16000, "\u6D4B\uD83C\uDF0F"));
        source.set("message", prefix + "A");
        source.save();
        source.save();
        source.set("message", prefix + "B");
        source.save();
        source.reload();
        assertEquals(prefix + "B", source.get("message"));
    }
}
