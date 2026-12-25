package art.arcane.iris.pack.datapack.export.compile.structure;

import art.arcane.iris.pack.datapack.export.VanillaData;
import com.google.gson.JsonObject;

import java.util.Objects;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;

final class StructureDefinitions {
    private static final String STRUCTURE_FOLDER = "/worldgen/structure/";
    private static final String VANILLA_STRUCTURES = "data/minecraft" + STRUCTURE_FOLDER;
    private static final String JSON_SUFFIX = ".json";

    private final VanillaData vanilla;

    StructureDefinitions(VanillaData vanilla) {
        this.vanilla = Objects.requireNonNull(vanilla);
    }

    static String path(String key) {
        int separator = key.indexOf(':');
        return "data/" + key.substring(0, separator) + STRUCTURE_FOLDER + key.substring(separator + 1) + JSON_SUFFIX;
    }

    SortedSet<String> keys() {
        SortedSet<String> keys = new TreeSet<>();
        for (String path : vanilla.list(VANILLA_STRUCTURES)) {
            keys.add("minecraft:" + path.substring(VANILLA_STRUCTURES.length(), path.length() - JSON_SUFFIX.length()));
        }
        return keys;
    }

    Optional<JsonObject> read(String key) {
        return vanilla.read(path(key));
    }
}
