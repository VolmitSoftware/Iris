package art.arcane.iris.pack.datapack.v1213;

import art.arcane.iris.pack.datapack.OlderLootTables;
import art.arcane.iris.pack.datapack.v1206.DataFixerV1206;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.JsonObject;

public class DataFixerV1213 extends DataFixerV1206 {

    @Override
    public JSONObject fixCustomBiome(IrisBiomeCustom biome, JSONObject json) {
        json = super.fixCustomBiome(biome, json);
        json.put("carvers", new JSONArray());
        return json;
    }

    @Override
    public JsonObject fixLootTable(JsonObject table) {
        return OlderLootTables.renamed(table);
    }
}
