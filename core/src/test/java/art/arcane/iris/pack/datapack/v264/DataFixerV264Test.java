package art.arcane.iris.pack.datapack.v264;

import art.arcane.iris.pack.datapack.IDataFixer.Dimension;
import art.arcane.iris.pack.datapack.v263.DataFixerV263;
import art.arcane.volmlib.util.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DataFixerV264Test {
    private static final String SKY_OCCLUDER = "minecraft:visual/has_sky_occluder";

    private final DataFixerV264 fixer = new DataFixerV264();

    @Test
    public void overworldDimensionTypesOccludeTheSky() {
        assertTrue(attributes(fixer, Dimension.OVERWORLD).getBoolean(SKY_OCCLUDER));
    }

    @Test
    public void netherAndEndKeepTheirOpenSky() {
        assertFalse(attributes(fixer, Dimension.NETHER).has(SKY_OCCLUDER));
        assertFalse(attributes(fixer, Dimension.END).has(SKY_OCCLUDER));
    }

    @Test
    public void earlierReleasesDoNotWriteTheSkyOccluder() {
        assertFalse(attributes(new DataFixerV263(), Dimension.OVERWORLD).has(SKY_OCCLUDER));
    }

    @Test
    public void bedRulesKeepThe26_3Spelling() {
        JSONObject rule = attributes(fixer, Dimension.NETHER).getJSONObject("minecraft:gameplay/bed_rule");
        assertTrue(rule.getBoolean("destroy_on_use"));
        assertFalse(rule.has("explodes"));
    }

    @Test
    public void dimensionTypesMatchThe26_3OutputApartFromTheSkyOccluder() {
        for (Dimension dimension : Dimension.values()) {
            JSONObject current = fixer.createDimension(dimension, -64, 384, 384, null);
            current.getJSONObject("attributes").remove(SKY_OCCLUDER);
            JSONObject previous = new DataFixerV263().createDimension(dimension, -64, 384, 384, null);
            assertEquals(dimension.name(), previous.toString(), current.toString());
        }
    }

    private static JSONObject attributes(DataFixerV263 fixer, Dimension dimension) {
        return fixer.createDimension(dimension, -64, 384, 384, null).getJSONObject("attributes");
    }
}
