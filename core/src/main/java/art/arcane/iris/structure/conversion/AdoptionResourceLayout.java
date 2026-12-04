package art.arcane.iris.structure.conversion;

import art.arcane.iris.pack.StructurePackageClosure;
import art.arcane.iris.structure.authoring.StructureResourceBundle;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Where graph resources live in a pack, and where a clone of a graph places its private copies. */
final class AdoptionResourceLayout {
    static final String OWNED_NAMESPACE = "iris";
    static final String STRUCTURES = "structures";
    static final String POOLS = "jigsaw-pools";
    static final String PIECES = "jigsaw-pieces";
    static final String OBJECTS = "objects";
    static final String LOOT = "loot";
    static final String MANIFESTS = ".iris/structure-manifests";
    static final String JSON_EXTENSION = ".json";
    static final String OBJECT_EXTENSION = ".iob";

    private AdoptionResourceLayout() {
    }

    static String path(String folder, String key, String extension) {
        return folder + "/" + key + extension;
    }

    static boolean isIn(String relativePath, String folder) {
        return relativePath.startsWith(folder + "/");
    }

    /** Callers pass paths they built or selected under {@code folder} with {@code extension}. */
    static String internalKey(String relativePath, String folder, String extension) {
        return relativePath.substring(folder.length() + 1, relativePath.length() - extension.length());
    }

    static Set<String> sourcePaths(StructurePackageClosure closure) {
        TreeSet<String> resources = new TreeSet<>();
        addPaths(resources, STRUCTURES, closure.structures(), JSON_EXTENSION);
        addPaths(resources, POOLS, closure.pools(), JSON_EXTENSION);
        addPaths(resources, PIECES, closure.pieces(), JSON_EXTENSION);
        addPaths(resources, OBJECTS, closure.objects(), OBJECT_EXTENSION);
        addPaths(resources, LOOT, closure.loot(), JSON_EXTENSION);
        return Collections.unmodifiableSet(resources);
    }

    static Map<String, String> cloneMappings(String sourceStructure, String targetStructure, Set<String> sourcePaths) {
        TreeMap<String, String> mappings = new TreeMap<>();
        for (String sourcePath : sourcePaths) {
            String targetPath = clonePath(sourcePath, sourceStructure, targetStructure);
            mappings.put(sourcePath, StructureResourceBundle.validateRelativePath(targetPath));
        }
        return Collections.unmodifiableMap(mappings);
    }

    static Map<String, String> identityMappings(Set<String> sourcePaths) {
        TreeMap<String, String> mappings = new TreeMap<>();
        for (String sourcePath : sourcePaths) {
            mappings.put(sourcePath, sourcePath);
        }
        return Collections.unmodifiableMap(mappings);
    }

    private static String clonePath(String sourcePath, String sourceStructure, String targetStructure) {
        if (sourcePath.equals(path(STRUCTURES, sourceStructure, JSON_EXTENSION))) {
            return path(STRUCTURES, targetStructure, JSON_EXTENSION);
        }
        if (isIn(sourcePath, POOLS)) {
            return privatePath(sourcePath, POOLS, targetStructure, "pool", JSON_EXTENSION);
        }
        if (isIn(sourcePath, PIECES)) {
            return privatePath(sourcePath, PIECES, targetStructure, "piece", JSON_EXTENSION);
        }
        if (isIn(sourcePath, OBJECTS)) {
            return privatePath(sourcePath, OBJECTS, targetStructure, "object", OBJECT_EXTENSION);
        }
        if (isIn(sourcePath, LOOT)) {
            return privatePath(sourcePath, LOOT, targetStructure, "loot", JSON_EXTENSION);
        }
        throw new IllegalArgumentException("Unsupported graph resource path " + sourcePath);
    }

    private static String privatePath(String sourcePath, String folder, String targetStructure, String kind,
                                      String extension) {
        return folder + "/" + targetStructure + "/" + kind + "/" + internalKey(sourcePath, folder, extension) + extension;
    }

    private static void addPaths(Set<String> resources, String folder, Set<String> keys, String extension) {
        for (String key : keys) {
            resources.add(path(folder, key, extension));
        }
    }
}
