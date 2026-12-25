package art.arcane.iris.pack.datapack.export.emit;

import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.ir.ExportIr;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** 26.4 removed default_block from noise settings; the material rule now has to end in an unconditional block. */
public final class Format26_4Writer extends Format26_3Writer {
    private static final String BLOCK = "minecraft:block";
    private static final String SEQUENCE = "minecraft:sequence";

    public Format26_4Writer() {
        super(DataVersion.V26_4);
    }

    @Override
    protected JsonObject noiseSettings(ExportIr ir, Roots roots, JsonElement materialRule) {
        JsonObject settings = super.noiseSettings(ir, roots, materialRule);
        settings.remove("default_block");
        return settings;
    }

    @Override
    protected JsonElement materialRule(ExportIr ir) {
        JsonElement rule = super.materialRule(ir);
        if (alwaysPlaces(rule)) {
            return rule;
        }
        JsonObject fallback = new JsonObject();
        fallback.addProperty("type", BLOCK);
        fallback.add("result_state", blockState(ir.dimension().defaultBlock()));
        JsonArray sequence;
        if (isType(rule, SEQUENCE)) {
            sequence = rule.getAsJsonObject().getAsJsonArray("sequence").deepCopy();
        } else {
            sequence = new JsonArray(2);
            sequence.add(rule.deepCopy());
        }
        sequence.add(fallback);
        JsonObject wrapped = new JsonObject();
        wrapped.addProperty("type", SEQUENCE);
        wrapped.add("sequence", sequence);
        return wrapped;
    }

    private static boolean alwaysPlaces(JsonElement rule) {
        if (isType(rule, BLOCK)) {
            return true;
        }
        if (!isType(rule, SEQUENCE)) {
            return false;
        }
        JsonArray sequence = rule.getAsJsonObject().getAsJsonArray("sequence");
        return !sequence.isEmpty() && alwaysPlaces(sequence.get(sequence.size() - 1));
    }

    private static boolean isType(JsonElement rule, String type) {
        if (!rule.isJsonObject()) {
            return false;
        }
        JsonElement value = rule.getAsJsonObject().get("type");
        return value != null && value.isJsonPrimitive() && type.equals(value.getAsString());
    }
}
