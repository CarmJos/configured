package cc.carm.lib.configuration.source.yaml;

import cc.carm.lib.configuration.commentable.Commentable;
import cc.carm.lib.configuration.commentable.CommentableMeta;
import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.file.FileConfigFactory;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.serializer.NumberAnchorGenerator;

import java.io.File;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.TimeZone;
import java.util.function.Consumer;

public class YAMLConfigFactory extends FileConfigFactory<YAMLSource, ConfigurationHolder<YAMLSource>, YAMLConfigFactory> {

    public static YAMLConfigFactory from(@NotNull String path) {
        return new YAMLConfigFactory(new File(path));
    }

    public static YAMLConfigFactory from(@NotNull File file) {
        return new YAMLConfigFactory(file);
    }

    public static YAMLConfigFactory from(@NotNull File parent, @NotNull String configName) {
        return new YAMLConfigFactory(new File(parent, configName));
    }

    public YAMLConfigFactory(@NotNull File file) {
        super(file);
        // Factory modifiers must not mutate the shared option defaults or another holder's parser.
        options.set(YAMLOptions.LOADER, copyLoader(YAMLOptions.LOADER.defaults()));
        options.set(YAMLOptions.DUMPER, copyDumper(YAMLOptions.DUMPER.defaults()));
    }

    private static LoaderOptions copyLoader(LoaderOptions defaults) {
        LoaderOptions copy = new LoaderOptions();
        copy.setAllowDuplicateKeys(defaults.isAllowDuplicateKeys());
        copy.setWarnOnDuplicateKeys(defaults.isWarnOnDuplicateKeys());
        copy.setWrappedToRootException(defaults.isWrappedToRootException());
        copy.setMaxAliasesForCollections(defaults.getMaxAliasesForCollections());
        copy.setAllowRecursiveKeys(defaults.getAllowRecursiveKeys());
        copy.setProcessComments(defaults.isProcessComments());
        copy.setEnumCaseSensitive(defaults.isEnumCaseSensitive());
        copy.setNestingDepthLimit(defaults.getNestingDepthLimit());
        copy.setCodePointLimit(defaults.getCodePointLimit());
        copy.setMergeOnCompose(defaults.isMergeOnCompose());
        copy.setTagInspector(defaults.getTagInspector());
        return copy;
    }

    private static DumperOptions copyDumper(DumperOptions defaults) {
        DumperOptions copy = new DumperOptions();
        copy.setAllowUnicode(defaults.isAllowUnicode());
        copy.setDefaultScalarStyle(defaults.getDefaultScalarStyle());
        copy.setIndent(defaults.getIndent());
        copy.setIndicatorIndent(defaults.getIndicatorIndent());
        copy.setIndentWithIndicator(defaults.getIndentWithIndicator());
        copy.setVersion(defaults.getVersion());
        copy.setCanonical(defaults.isCanonical());
        copy.setPrettyFlow(defaults.isPrettyFlow());
        copy.setWidth(defaults.getWidth());
        copy.setSplitLines(defaults.getSplitLines());
        copy.setDefaultFlowStyle(defaults.getDefaultFlowStyle());
        copy.setLineBreak(defaults.getLineBreak());
        copy.setExplicitStart(defaults.isExplicitStart());
        copy.setExplicitEnd(defaults.isExplicitEnd());
        copy.setAllowReadOnlyProperties(defaults.isAllowReadOnlyProperties());
        copy.setMaxSimpleKeyLength(defaults.getMaxSimpleKeyLength());
        copy.setProcessComments(defaults.isProcessComments());
        copy.setNonPrintableStyle(defaults.getNonPrintableStyle());
        copy.setDereferenceAliases(defaults.isDereferenceAliases());
        if (defaults.getTags() != null) copy.setTags(new LinkedHashMap<>(defaults.getTags()));
        if (defaults.getTimeZone() != null) copy.setTimeZone((TimeZone) defaults.getTimeZone().clone());
        // Keep SnakeYAML's new per-dumper counter unless the application supplied its own strategy.
        if (defaults.getAnchorGenerator() == null || defaults.getAnchorGenerator().getClass() != NumberAnchorGenerator.class) {
            copy.setAnchorGenerator(defaults.getAnchorGenerator());
        }
        return copy;
    }

    @Override
    protected YAMLConfigFactory self() {
        return this;
    }

    public YAMLConfigFactory loader(@NotNull LoaderOptions loaderOptions) {
        return option(YAMLOptions.LOADER, loaderOptions);
    }

    public YAMLConfigFactory loader(@NotNull Consumer<LoaderOptions> modifier) {
        return option(YAMLOptions.LOADER, modifier);
    }

    public YAMLConfigFactory dumper(@NotNull DumperOptions dumperOptions) {
        return option(YAMLOptions.DUMPER, dumperOptions);
    }

    public YAMLConfigFactory dumper(@NotNull Consumer<DumperOptions> modifier) {
        return option(YAMLOptions.DUMPER, modifier);
    }

    /**
     * Set the indent(in spaces) for the yaml file.
     * <p>e.g. for 2 spaces indent, the yaml file will look like:
     * <blockquote><pre>
     *     key:
     *       value: 1
     * </pre></blockquote>
     *
     * @param indent The indent (space) count, from 2 to 8.
     * @return Current {@link YAMLConfigFactory}
     * @see DumperOptions#setIndent(int)
     */
    public YAMLConfigFactory indent(@Range(from = 2, to = 8) int indent) {
        return dumper(d -> d.setIndent(indent));
    }

    /**
     * Set the indicator indent for the yaml file.
     * <p>Indicator indent is the indent for the indicators like '-'.
     * <p>e.g. for 2 spaces indicator indent, the yaml file will look like:
     * <blockquote><pre>
     *     key:
     *       - value1
     *       - value2
     * </pre></blockquote>
     *
     * @param indent The indicator indent, from 2 to 8.
     * @return Current {@link YAMLConfigFactory}
     * @see DumperOptions#setIndicatorIndent(int)
     */
    public YAMLConfigFactory indicatorIndent(@Range(from = 0, to = 9) int indent) {
        return dumper(d -> d.setIndicatorIndent(indent));
    }

    /**
     * Set the line width for a yaml file.
     * <p>When the line width is reached, the yaml file will be split into multiple lines.
     *
     * @param width The line width, from 8 to 1000.
     * @return Current {@link YAMLConfigFactory}
     * @see DumperOptions#setWidth(int)
     */
    public YAMLConfigFactory width(@Range(from = 8, to = 1000) int width) {
        return dumper(d -> d.setWidth(width));
    }

    /**
     * Set the header comments for the configuration file.
     * <p> This will override {@link cc.carm.lib.configuration.annotation.HeaderComments} in root classes.
     *
     * @param header The header comments to set
     * @return The current factory instance
     */
    public YAMLConfigFactory header(@NotNull String... header) {
        return metadata(null, holder -> holder.set(CommentableMeta.HEADER, Arrays.asList(header)));
    }

    /**
     * Set the footer comments for the configuration file.
     * <p> This will override {@link cc.carm.lib.configuration.annotation.FooterComments} in root classes.
     *
     * @param footer The footer comments to set
     * @return The current factory instance
     */
    public YAMLConfigFactory footer(@NotNull String... footer) {
        return metadata(null, holder -> holder.set(CommentableMeta.FOOTER, Arrays.asList(footer)));
    }

    @Override
    public @NotNull ConfigurationHolder<YAMLSource> build() {

        File configFile = this.file;
        String sourcePath = this.resourcePath;

        Commentable.registerMeta(this.initializer); // Register commentable meta types

        return new ConfigurationHolder<YAMLSource>(this.adapters, this.options, this.metadata, this.initializer) {
            final @NotNull YAMLSource source = new YAMLSource(this, configFile, sourcePath);

            @Override
            public @NotNull YAMLSource config() {
                return this.source;
            }
        };
    }


}
