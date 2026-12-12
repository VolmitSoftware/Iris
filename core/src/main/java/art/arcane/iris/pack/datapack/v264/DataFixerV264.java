package art.arcane.iris.pack.datapack.v264;

import art.arcane.iris.pack.datapack.v263.DataFixerV263;
import art.arcane.volmlib.util.json.JSONObject;

public final class DataFixerV264 extends DataFixerV263 {
    private static final String SKY_OCCLUDER = "minecraft:visual/has_sky_occluder";

    /** 26.4 vanilla sets has_sky_occluder on its overworld dimension types only. */
    @Override
    public void fixDimension(Dimension dimension, JSONObject json) {
        super.fixDimension(dimension, json);
        if (dimension == Dimension.OVERWORLD) {
            JSONObject attributes = json.getJSONObject("attributes");
            if (!attributes.has(SKY_OCCLUDER)) {
                attributes.put(SKY_OCCLUDER, true);
            }
        }
    }
}
