package art.arcane.iris.world.runtime;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

public final class TransientWorldCleanupSupport {
    private static final Pattern TRANSIENT_STUDIO_WORLD_PATTERN = Pattern.compile("^iris-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$", Pattern.CASE_INSENSITIVE);

    private TransientWorldCleanupSupport() {
    }

    public static boolean isTransientStudioWorldName(String worldName) {
        return transientStudioBaseWorldName(worldName) != null;
    }

    public static String transientStudioBaseWorldName(String worldName) {
        if (worldName == null) {
            return null;
        }

        String candidate = worldName.trim();
        if (candidate.endsWith("_nether")) {
            candidate = candidate.substring(0, candidate.length() - "_nether".length());
        } else if (candidate.endsWith("_the_end")) {
            candidate = candidate.substring(0, candidate.length() - "_the_end".length());
        }

        if (!TRANSIENT_STUDIO_WORLD_PATTERN.matcher(candidate).matches()) {
            return null;
        }

        return candidate;
    }

    public static List<String> worldFamilyNames(String worldName) {
        String normalized = normalizeWorldName(worldName);
        return normalized == null ? List.of() : List.of(normalized, normalized + "_nether", normalized + "_the_end");
    }

    public static LinkedHashSet<String> collectTransientStudioWorldNames(File levelRoot) {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        File namespacesRoot = new File(Objects.requireNonNull(levelRoot, "levelRoot"), "dimensions");
        if (!isDirectory(levelRoot) || !isDirectory(namespacesRoot)) {
            return names;
        }
        File[] namespaces = namespacesRoot.listFiles(TransientWorldCleanupSupport::isDirectory);
        if (namespaces == null) {
            return names;
        }

        for (File namespace : namespaces) {
            collectTransientStudioWorldNames(namespace, names);
        }
        return names;
    }

    private static boolean isDirectory(File file) {
        return Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS);
    }

    private static void collectTransientStudioWorldNames(File folder, LinkedHashSet<String> names) {
        File[] children = folder.listFiles(TransientWorldCleanupSupport::isDirectory);
        if (children == null) {
            return;
        }

        for (File child : children) {
            String name = child.getName();
            if (!name.equals(name.trim())) {
                continue;
            }
            String baseName = transientStudioBaseWorldName(name);
            if (baseName != null) {
                names.add(baseName);
                continue;
            }
            collectTransientStudioWorldNames(child, names);
        }
    }

    private static String normalizeWorldName(String worldName) {
        if (worldName == null) {
            return null;
        }

        String normalized = worldName.trim();
        if (normalized.isEmpty()) {
            return null;
        }

        return normalized;
    }
}
