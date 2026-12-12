package art.arcane.iris.pack.datapack.v1217;

import art.arcane.iris.pack.datapack.IDataFixer.Dimension;
import art.arcane.iris.pack.datapack.v263.DataFixerV263;
import art.arcane.volmlib.util.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DataFixerV1217BedRuleTest {
    private final DataFixerV1217 fixer = new DataFixerV1217();
    private final DataFixerV1217 fixer263 = new DataFixerV263();

    @Test
    public void overworldBedsSleepWhenDark() {
        JSONObject rule = bedRule(Dimension.OVERWORLD);

        assertEquals("when_dark", rule.getString("can_sleep"));
        assertEquals("always", rule.getString("can_set_spawn"));
        assertTrue(rule.has("error_message"));
    }

    @Test
    public void netherBedsExplodeBefore263() {
        assertNoSleep(bedRule(fixer, Dimension.NETHER), "explodes", "destroy_on_use");
    }

    @Test
    public void endBedsExplodeBefore263() {
        assertNoSleep(bedRule(fixer, Dimension.END), "explodes", "destroy_on_use");
    }

    @Test
    public void netherBedsAreDestroyedOnUseFrom263() {
        assertNoSleep(bedRule(fixer263, Dimension.NETHER), "destroy_on_use", "explodes");
    }

    @Test
    public void endBedsAreDestroyedOnUseFrom263() {
        assertNoSleep(bedRule(fixer263, Dimension.END), "destroy_on_use", "explodes");
    }

    @Test
    public void overworldBedsSleepWhenDarkFrom263() {
        JSONObject rule = bedRule(fixer263, Dimension.OVERWORLD);

        assertEquals("when_dark", rule.getString("can_sleep"));
        assertFalse(rule.has("explodes"));
        assertFalse(rule.has("destroy_on_use"));
    }

    private JSONObject bedRule(Dimension dimension) {
        return bedRule(fixer, dimension);
    }

    private static JSONObject bedRule(DataFixerV1217 fixer, Dimension dimension) {
        return fixer.createDimension(dimension, -64, 384, 384, null)
                .getJSONObject("attributes")
                .getJSONObject("minecraft:gameplay/bed_rule");
    }

    private static void assertNoSleep(JSONObject rule, String presentKey, String absentKey) {
        assertEquals("never", rule.getString("can_sleep"));
        assertEquals("never", rule.getString("can_set_spawn"));
        assertTrue(rule.getBoolean(presentKey));
        assertFalse(rule.has(absentKey));
    }
}
