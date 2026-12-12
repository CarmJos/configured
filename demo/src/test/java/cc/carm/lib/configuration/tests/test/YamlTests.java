package cc.carm.lib.configuration.tests.test;

import cc.carm.lib.configuration.commentable.CommentableMeta;
import cc.carm.lib.configuration.demo.tests.ConfigurationTest;
import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.yaml.YAMLConfigFactory;
import cc.carm.lib.configuration.source.yaml.YAMLSource;
import cc.carm.lib.configuration.validators.Validators;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.List;
import java.util.Map;

public class YamlTests {

    @Rule
    public final TemporaryFolder directory = new TemporaryFolder();

    @Test
    public void test() throws Exception {

        ConfigurationHolder<YAMLSource> holder = YAMLConfigFactory.from(directory.getRoot(), "tests.yml").build();
        holder.exceptionally((path, error) -> { throw new AssertionError(path, error); });

        Validators.activate(holder);

        ConfigurationTest.testDemo(holder);
        ConfigurationTest.testInner(holder);

        Map<String, List<String>> headers = holder.extractMetadata(CommentableMeta.HEADER);
        System.out.println("Header comments: ");
        headers.forEach((k, v) -> {
            if (v.isEmpty()) return;
            System.out.println("- " + k + ": ");
            v.forEach(s -> System.out.println("- | " + s));
        });

        Map<String, List<String>> footers = holder.extractMetadata(CommentableMeta.FOOTER);
        System.out.println("Footer comments: ");
        footers.forEach((k, v) -> {
            if (v.isEmpty()) return;
            System.out.println("- " + k + ": ");
            v.forEach(s -> System.out.println("- | " + s));
        });


        ConfigurationTest.save(holder);
    }

    @Test
    public void testKotlin() {
        ConfigurationHolder<YAMLSource> holder = YAMLConfigFactory.from(directory.getRoot(), "kotlin.yml").build();
        holder.exceptionally((path, error) -> { throw new AssertionError(path, error); });

        ConfigurationTest.testKotlin(holder);

        ConfigurationTest.save(holder);
    }
}
