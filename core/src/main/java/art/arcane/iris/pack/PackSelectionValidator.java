package art.arcane.iris.pack;

import art.arcane.iris.generation.biome.IrisBiomeEntry;
import art.arcane.iris.generation.terrain.IrisRegionEntry;
import art.arcane.iris.pack.value.WeightedReference;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Collect child edges during the existing dimension, region and biome validation pass. */
final class PackSelectionValidator {
    private final Gson gson = new Gson();
    private final Map<String, List<String>> children = new HashMap<>();
    private final Set<String> weightedParents = new LinkedHashSet<>();

    void inspect(String folder, String key, JSONObject resource, List<String> errors) {
        List<String> fields = switch (folder) {
            case "dimensions" -> List.of("regions");
            case "regions" -> List.of("landBiomes", "seaBiomes", "shoreBiomes", "caveBiomes");
            case "biomes" -> List.of("children");
            default -> List.of();
        };
        for (String field : fields) {
            JSONArray pool = resource.optJSONArray(field);
            if (pool == null) {
                continue;
            }
            for (int i = 0; i < pool.length(); i++) {
                String path = folder + "/" + key + "." + field + "[" + i + "]";
                Object raw = pool.opt(i);
                String target;
                if (raw instanceof String name && !name.isBlank()) {
                    target = name;
                } else if (raw instanceof JSONObject entry) {
                    try {
                        WeightedReference reference = field.equals("regions")
                                ? gson.fromJson(entry.toString(), IrisRegionEntry.class)
                                : gson.fromJson(entry.toString(), IrisBiomeEntry.class);
                        target = reference.getReferenceKey();
                    } catch (JsonParseException invalid) {
                        errors.add(path + " " + invalid.getMessage());
                        continue;
                    }
                    if (field.equals("children")) {
                        weightedParents.add(key);
                    }
                } else {
                    errors.add(path + " requires a key or weighted reference.");
                    continue;
                }
                if (field.equals("children") && !key.equals(target)) {
                    children.computeIfAbsent(key, ignored -> new ArrayList<>()).add(target);
                }
            }
        }
    }

    // Self is a valid explicit choice. A path through another biome back to a
    // weighted parent is a cycle, even if some intermediate pools use strings.
    void checkCycles(List<String> errors) {
        for (String parent : weightedParents) {
            ArrayDeque<String> pending = new ArrayDeque<>(children.getOrDefault(parent, List.of()));
            Set<String> visited = new HashSet<>();
            while (!pending.isEmpty()) {
                String key = pending.removeFirst();
                if (parent.equals(key)) {
                    errors.add("Biome '" + parent + "' has a cycle in its weighted children.");
                    break;
                }
                if (visited.add(key)) {
                    pending.addAll(children.getOrDefault(key, List.of()));
                }
            }
        }
    }
}
