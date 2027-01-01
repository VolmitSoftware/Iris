package art.arcane.iris.pack.datapack;

import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.terrain.IrisDimensionTypeOptions;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

public interface IDataFixer {
    default JSONObject fixCustomBiome(IrisBiomeCustom biome, JSONObject json) {
        return json;
    }

    /** The fallback for readers that only understand pack_format. */
    default int packFormat() {
        return DataVersion.getLatest().getPackFormat();
    }

    default String lootFolder() {
        return "loot_table";
    }

    /** A loot table in the form of 26.3 as this version reads it. */
    default JsonObject fixLootTable(JsonObject table) {
        return OlderLootTables.renamed(table);
    }

    JSONObject resolve(Dimension dimension, @Nullable IrisDimensionTypeOptions options);

    void fixDimension(Dimension dimension, JSONObject json);

    default JSONObject createDimension(Dimension base, int minY, int height, int logicalHeight, @Nullable IrisDimensionTypeOptions options) {
        JSONObject obj = resolve(base, options);
        obj.put("min_y", minY);
        obj.put("height", height);
        obj.put("logical_height", logicalHeight);
        fixDimension(base, obj);
        return obj;
    }

    enum Dimension {
        OVERWORLD,
        NETHER,
        END
    }
}
