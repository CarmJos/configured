package cc.carm.lib.configuration.source.yaml;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

public class YAMLOptionsTest {

    @Rule
    public final TemporaryFolder directory = new TemporaryFolder();

    @Test
    public void configuringOneFactoryDoesNotChangePreviousOrFutureHolders() throws Exception {
        YAMLSource first = YAMLConfigFactory.from(directory.newFile()).build().config();
        int indent = first.dumperOptions().getIndent();
        int limit = first.loaderOptions().getMaxAliasesForCollections();

        YAMLSource custom = YAMLConfigFactory.from(directory.newFile())
            .indent(4).loader(options -> options.setMaxAliasesForCollections(7))
            .build().config();
        YAMLSource last = YAMLConfigFactory.from(directory.newFile()).build().config();

        assertEquals(4, custom.dumperOptions().getIndent());
        assertEquals(7, custom.loaderOptions().getMaxAliasesForCollections());
        assertEquals(indent, first.dumperOptions().getIndent());
        assertEquals(limit, first.loaderOptions().getMaxAliasesForCollections());
        assertEquals(indent, last.dumperOptions().getIndent());
        assertEquals(limit, last.loaderOptions().getMaxAliasesForCollections());
        assertNotSame(first.dumperOptions().getAnchorGenerator(), last.dumperOptions().getAnchorGenerator());
        assertNotSame(first.loaderOptions(), last.loaderOptions());
    }

    @Test
    public void explicitOptionObjectsRemainInUse() throws Exception {
        LoaderOptions loader = new LoaderOptions();
        DumperOptions dumper = new DumperOptions();
        YAMLSource source = YAMLConfigFactory.from(directory.newFile())
            .loader(loader).dumper(dumper).indent(3).build().config();
        assertSame(loader, source.loaderOptions());
        assertSame(dumper, source.dumperOptions());
        assertEquals(3, dumper.getIndent());
    }
}
