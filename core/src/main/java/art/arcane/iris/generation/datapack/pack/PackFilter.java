package art.arcane.iris.generation.datapack.pack;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** The files of lower packs that a pack hides. A null pattern matches everything. */
public record PackFilter(List<Pattern> namespaces, List<Pattern> paths) {
    public static final PackFilter NONE = new PackFilter(List.of(), List.of());

    static PackFilter read(Json section) {
        if (section == null) {
            return NONE;
        }
        List<Pattern> namespaces = new ArrayList<>();
        List<Pattern> paths = new ArrayList<>();
        for (Json block : section.get("block").elements()) {
            namespaces.add(pattern(block.get("namespace")));
            paths.add(pattern(block.get("path")));
        }
        return new PackFilter(namespaces, paths);
    }

    private static Pattern pattern(Json text) {
        return text == null ? null : Pattern.compile(text.asString());
    }

    // The game tests both lists on their own, so the namespace of one entry works with the path of another.
    boolean hides(String namespace, String path) {
        return matches(namespaces, namespace) && matches(paths, path);
    }

    private static boolean matches(List<Pattern> patterns, String text) {
        for (Pattern pattern : patterns) {
            if (pattern == null || pattern.matcher(text).find()) {
                return true;
            }
        }
        return false;
    }
}
