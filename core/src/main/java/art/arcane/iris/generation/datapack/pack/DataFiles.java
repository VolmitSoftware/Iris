package art.arcane.iris.generation.datapack.pack;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** The registry entries and tags that a stack of packs gives. Registries are named by their folder, such as {@code worldgen/noise}. */
public interface DataFiles {
    /** Null when no pack has the entry. */
    DataFile find(String registry, String id);

    /** The ids of all entries of a registry, sorted. */
    Set<String> ids(String registry);

    /** The ids that a tag holds in the order of its files. Fails when no pack has the tag. */
    Set<String> tag(String registry, String id);

    /** Whether a tag holds an entry. */
    default boolean isTagged(String registry, String tag, String entry) {
        return tag(registry, tag).contains(entry);
    }

    default DataFile get(String registry, String id) {
        DataFile file = find(registry, id);
        if (file == null) {
            throw new DatapackException("No pack has " + registry + " " + id);
        }
        return file;
    }

    /** The entries that a file lists as one id, as a tag with a #, or as a list of ids and entries of its own. */
    default List<Json> list(String registry, Json entries) {
        if (!entries.isString()) {
            return entries.isArray() ? entries.elements() : List.of(entries);
        }
        String id = entries.asString();
        if (!id.startsWith("#")) {
            return List.of(entries);
        }
        List<Json> listed = new ArrayList<>();
        for (String entry : tag(registry, fullId(id.substring(1)))) {
            listed.add(Json.of(entry));
        }
        return listed;
    }

    static String fullId(String id) {
        return id.indexOf(':') < 0 ? "minecraft:" + id : id.startsWith(":") ? "minecraft" + id : id;
    }
}
