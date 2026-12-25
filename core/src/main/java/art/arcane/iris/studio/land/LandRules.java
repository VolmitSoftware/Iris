package art.arcane.iris.studio.land;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Turns the material rules that only a mod can read into the game's own. */
final class LandRules {
    private static final String TERRABLENDER = "terrablender:merged";

    private LandRules() {
    }

    /** {@code biomes} are the keys of all biomes of the game. */
    static JsonElement vanilla(JsonElement json, Set<String> biomes) {
        if (json instanceof JsonArray list) {
            JsonArray copy = new JsonArray(list.size());
            list.forEach(element -> copy.add(vanilla(element, biomes)));
            return copy;
        }
        if (!(json instanceof JsonObject object)) {
            return json;
        }
        JsonObject copy = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            copy.add(entry.getKey(), vanilla(entry.getValue(), biomes));
        }
        boolean merged = new JsonPrimitive(TERRABLENDER).equals(copy.get("type")) && copy.has("base")
                && copy.get("sources") instanceof JsonObject;
        return merged ? sequence(copy, biomes) : copy;
    }

    // TerraBlender asks the rule of the biome's namespace first and the base when that has no answer.
    private static JsonObject sequence(JsonObject merged, Set<String> biomes) {
        JsonArray rules = new JsonArray();
        for (Map.Entry<String, JsonElement> source : merged.getAsJsonObject("sources").entrySet()) {
            JsonArray own = new JsonArray();
            new TreeSet<>(biomes).stream().filter(biome -> biome.startsWith(source.getKey() + ":")).forEach(own::add);
            if (own.isEmpty()) {
                continue;
            }
            JsonObject condition = new JsonObject();
            condition.addProperty("type", "minecraft:biome");
            condition.add("biome_is", own);
            JsonObject rule = new JsonObject();
            rule.addProperty("type", "minecraft:condition");
            rule.add("if_true", condition);
            rule.add("then_run", source.getValue());
            rules.add(rule);
        }
        rules.add(merged.get("base"));
        JsonObject sequence = new JsonObject();
        sequence.addProperty("type", "minecraft:sequence");
        sequence.add("sequence", rules);
        return sequence;
    }
}
