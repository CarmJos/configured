package cc.carm.lib.configuration.source.loader;

import cc.carm.lib.configuration.annotation.ConfigPath;
import cc.carm.lib.configuration.source.ConfigurationHolder;
import cc.carm.lib.configuration.source.option.StandardOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.function.UnaryOperator;

/**
 * Path generator for configuration.
 * <p>
 * Path generator is a utility class that helps to generate the path of the configuration.
 * It can be used to generate the path of the field or class.
 */
public class PathGenerator {

    public static PathGenerator of() {
        return of(PathGenerator::covertPathName);
    }

    public static PathGenerator of(UnaryOperator<String> pathConverter) {
        return new PathGenerator(pathConverter);
    }

    protected UnaryOperator<String> pathConverter;

    public PathGenerator(UnaryOperator<String> pathConverter) {
        this.pathConverter = pathConverter;
    }

    public @NotNull UnaryOperator<String> getPathConverter() {
        return pathConverter;
    }

    public void setPathConverter(UnaryOperator<String> pathConverter) {
        this.pathConverter = pathConverter;
    }

    public String covertPath(String name) {
        return pathConverter.apply(name);
    }

    public @Nullable String getFieldPath(@NotNull ConfigurationHolder<?> holder,
                                         @Nullable String parentPath, @NotNull Field field) {
        ConfigPath path = field.getAnnotation(ConfigPath.class);
        if (path == null)
            return link(holder, parentPath, false, covertPath(field.getName())); // No annotation, use field name.
        else return link(holder, parentPath, path.root(), select(path.value(), covertPath(field.getName())));
    }

    public @Nullable String getClassPath(@NotNull ConfigurationHolder<?> holder,
                                         @Nullable String parentPath, @NotNull Class<?> clazz, @Nullable Field clazzField) {
        // For standard path generator, we generate path following by:
        // 1. Check if the class has a ConfigPath annotation, if so, use the root and value as the path.
        // 2. If the class defined as a field, check if the field has a ConfigPath annotation,
        //    and use filed information.
        ConfigPath clazzPath = clazz.getAnnotation(ConfigPath.class);
        if (clazzPath != null) return link(holder, parentPath, clazzPath.root(), clazzPath.value());

        if (clazzField != null) {
            ConfigPath fieldPath = clazzField.getAnnotation(ConfigPath.class);
            if (fieldPath == null) return link(holder, parentPath, false, covertPath(clazzField.getName()));
            else return getFieldPath(holder, parentPath, clazzField);
        }

        return link(holder, parentPath, false, covertPath(clazz.getSimpleName())); // No field, use class name.

    }

    protected String select(String path, String defaultValue) {
        if (path == null || path.isEmpty()) return defaultValue;
        else return isBlank(path) ? null : path;
    }

    protected @Nullable String link(@NotNull ConfigurationHolder<?> holder,
                                    @Nullable String parent, boolean root, @Nullable String path) {
        if (path == null || path.isEmpty()) return root ? null : parent;
        return (root || parent == null) ? path : (parent + pathSeparator(holder) + path);
    }

    public static boolean isBlank(String path) {
        if (path == null) return true;
        for (int i = 0; i < path.length(); i++) {
            if (path.charAt(i) != ' ') return false;
        }
        return true;
    }

    public static char pathSeparator(ConfigurationHolder<?> holder) {
        return holder.option(StandardOptions.PATH_SEPARATOR);
    }

    /**
     * Get the configuration name of the specified element.
     * Use the naming convention of all lowercase and "-" links.
     * <p>
     * e.g. "SOME_NAME" will be "some-name"
     *
     * @param name source name
     * @return the final path
     */
    public static String covertPathName(String name) {
        StringBuilder path = new StringBuilder(name.length());
        boolean previousLowercase = false;
        for (int i = 0; i < name.length(); i++) {
            char current = name.charAt(i);
            if (previousLowercase && current >= 'A' && current <= 'Z') path.append('-');
            // Preserve the original converter's treatment of underscores and its '=' marker.
            if (current != '=') path.append(current == '_' ? '-' : current);
            previousLowercase = current >= 'a' && current <= 'z';
        }
        // Retain the existing locale-dependent case conversion for persisted keys.
        return path.toString().toLowerCase();
    }


}
