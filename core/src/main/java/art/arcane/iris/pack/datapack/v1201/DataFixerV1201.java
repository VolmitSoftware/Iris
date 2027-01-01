package art.arcane.iris.pack.datapack.v1201;

import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.v1192.DataFixerV1192;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.StringJoiner;

/** The uniform light range still has a nested value and item stacks still carry NBT. */
public final class DataFixerV1201 extends DataFixerV1192 {
    @Override
    public int packFormat() {
        return DataVersion.V1_20_1.getPackFormat();
    }

    @Override
    public String lootFolder() {
        return "loot_tables";
    }

    @Override
    public JSONObject fixCustomBiome(IrisBiomeCustom biome, JSONObject json) {
        return DataVersion.V1_21_1.get().fixCustomBiome(biome, json);
    }

    @Override
    public JsonObject fixLootTable(JsonObject table) {
        JsonObject result = super.fixLootTable(table);
        legacyFunctions(result);
        return result;
    }

    private static void legacyFunctions(JsonElement element) {
        if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(DataFixerV1201::legacyFunctions);
        } else if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            if (object.has("function")) {
                switch (object.get("function").getAsString()) {
                    case "minecraft:set_components" -> {
                        JsonObject components = object.remove("components").getAsJsonObject();
                        StringJoiner tag = new StringJoiner(",", "{", "}");
                        if (components.has("minecraft:unbreakable")) {
                            tag.add("Unbreakable:1b");
                        }
                        if (components.has("minecraft:custom_model_data")) {
                            int model = components.getAsJsonObject("minecraft:custom_model_data")
                                    .getAsJsonArray("floats").get(0).getAsInt();
                            tag.add("CustomModelData:" + model);
                        }
                        object.addProperty("function", "minecraft:set_nbt");
                        object.addProperty("tag", tag.toString());
                    }
                    case "minecraft:set_lore" -> {
                        object.remove("mode");
                        object.addProperty("replace", true);
                    }
                    case "minecraft:set_name" -> object.remove("target");
                }
            }
            object.entrySet().forEach(entry -> legacyFunctions(entry.getValue()));
        }
    }
}
