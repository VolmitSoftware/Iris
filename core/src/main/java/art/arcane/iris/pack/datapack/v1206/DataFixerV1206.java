package art.arcane.iris.pack.datapack.v1206;

import art.arcane.iris.pack.datapack.OlderLootTables;
import art.arcane.iris.pack.datapack.v1192.DataFixerV1192;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.JsonObject;

public class DataFixerV1206 extends DataFixerV1192 {
    @Override
    public JSONObject fixCustomBiome(IrisBiomeCustom biome, JSONObject json) {
        int spawnRarity = biome.getSpawnRarity();
        if (spawnRarity > 0) {
            json.put("creature_spawn_probability", Math.min(spawnRarity/20d, 0.9999999));
        } else {
            json.remove("creature_spawn_probability");
        }
        return json;
    }

    @Override
    public JsonObject fixLootTable(JsonObject table) {
        return OlderLootTables.withModelNumbers(super.fixLootTable(table));
    }

    @Override
    public void fixDimension(Dimension dimension, JSONObject json) {
        super.fixDimension(dimension, json);
        if (!(json.get("monster_spawn_light_level") instanceof JSONObject lightLevel))
            return;
        var value = (JSONObject) lightLevel.remove("value");
        lightLevel.put("max_inclusive", value.get("max_inclusive"));
        lightLevel.put("min_inclusive", value.get("min_inclusive"));
    }
}
