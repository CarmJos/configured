package cc.carm.lib.configuration.commentable;

import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.loader.ConfigurationInitializer;
import cc.carm.lib.configuration.source.meta.ConfigurationMetaHolder;
import cc.carm.lib.configuration.source.meta.ConfigurationMetadata;
import cc.carm.lib.configuration.source.option.StandardOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

public class Commentable {

    private Commentable() {
        throw new UnsupportedOperationException();
    }

    public static void registerMeta(@NotNull ConfigurationInitializer initializer) {
        CommentableMeta.register(initializer);
    }

    public static @Nullable String getInlineComment(@NotNull ConfigurationHolder<?> holder, @NotNull String path) {
        String comment = getInlineComment(holder, path, null);
        if (comment != null) return comment;

        char separator = holder.option(StandardOptions.PATH_SEPARATOR);
        // Match the original split order and ignore trailing empty components.
        int end = path.length();
        while (end > 0 && path.charAt(end - 1) == separator) end--;
        for (int i = path.indexOf(separator); i >= 0 && i < end; i = path.indexOf(separator, i + 1)) {
            comment = getInlineComment(holder, path.substring(0, i), path.substring(i + 1, end));
            if (comment != null) return comment;
        }
        return null;
    }

    public static @Nullable String getInlineComment(@NotNull ConfigurationHolder<?> holder, @NotNull String path, @Nullable String sectionKey) {
        Map<String, String> pathComment = lookup(holder, path, CommentableMeta.INLINE);
        if (pathComment == null || pathComment.isEmpty()) return null;
        if (sectionKey == null) return pathComment.get(null);
        for (Map.Entry<String/*regex*/, String/*content*/> entry : pathComment.entrySet()) {
            if (entry.getKey() == null) continue;
            if (Objects.equals(entry.getKey(), sectionKey)) return entry.getValue();
            Pattern pattern = Pattern.compile(entry.getKey().replace(".", "\\.").replace("*", "(.*)"));
            if (pattern.matcher(sectionKey).matches()) return entry.getValue();
        }
        return null;
    }

    public static @Nullable List<String> getHeaderComments(@NotNull ConfigurationHolder<?> holder, @Nullable String path) {
        return lookup(holder, path, CommentableMeta.HEADER);
    }

    public static @Nullable List<String> getFooterComments(@NotNull ConfigurationHolder<?> holder, @Nullable String path) {
        return lookup(holder, path, CommentableMeta.FOOTER);
    }

    private static <T> @Nullable T lookup(ConfigurationHolder<?> holder, @Nullable String path, ConfigurationMetadata<T> type) {
        // Reading a comment during save must not register every key of every reloaded document.
        ConfigurationMetaHolder metadata = holder.metadata().get(path);
        return metadata == null ? type.defaults() : metadata.get(type);
    }

}
