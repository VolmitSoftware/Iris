package art.arcane.iris.studio.land;

import art.arcane.volmlib.nativelib.terrain.land.LandFormat;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/** The {@code pack.mcmeta} of captured land. */
public final class LandMeta {
    public static final String FILE = "pack.mcmeta";
    /** The first format that takes a range in place of {@code pack_format}. */
    private static final int RANGES = 82;

    private LandMeta() {
    }

    /** As {@code min_format} has it: a number, or a pair when there is a minor number. */
    public static JsonElement format(LandFormat format) {
        return format.minor() == 0 ? new JsonPrimitive(format.major()) : pair(format);
    }

    static JsonObject json(LandFormat format) {
        JsonObject pack = new JsonObject();
        pack.addProperty("description", "Land of a running server");
        if (format.major() < RANGES) {
            pack.addProperty("pack_format", format.major());
        } else {
            pack.add("min_format", pair(format));
            pack.add("max_format", pair(format));
        }
        JsonObject meta = new JsonObject();
        meta.add("pack", pack);
        return meta;
    }

    private static JsonArray pair(LandFormat format) {
        JsonArray pair = new JsonArray();
        pair.add(format.major());
        pair.add(format.minor());
        return pair;
    }
}
