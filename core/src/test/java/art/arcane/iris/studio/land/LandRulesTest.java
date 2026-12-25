package art.arcane.iris.studio.land;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class LandRulesTest {
    private static final Set<String> BIOMES = Set.of("minecraft:plains", "mod:b", "mod:a", "modern:c");

    private static JsonElement json(String text) {
        return JsonParser.parseString(text.replace('\'', '"'));
    }

    @Test
    public void vanilla_mergedRule_triesTheModFirstAndThenTheBase() {
        JsonElement merged = json("{'type':'terrablender:merged','base':{'type':'game:base'},"
                + "'sources':{'mod':{'type':'game:mod'},'empty':{'type':'game:empty'}}}");
        assertEquals(json("{'type':'minecraft:sequence','sequence':["
                + "{'type':'minecraft:condition','if_true':{'type':'minecraft:biome','biome_is':['mod:a','mod:b']},'then_run':{'type':'game:mod'}},"
                + "{'type':'game:base'}]}"), LandRules.vanilla(merged, BIOMES));
    }

    @Test
    public void vanilla_mergedRuleInsideOthers_isReplacedThere() {
        JsonElement settings = json("{'surface_rule':{'type':'minecraft:sequence','sequence':["
                + "{'type':'terrablender:merged','base':'game:named','sources':{}}]}}");
        assertEquals(json("{'surface_rule':{'type':'minecraft:sequence','sequence':["
                + "{'type':'minecraft:sequence','sequence':['game:named']}]}}"), LandRules.vanilla(settings, BIOMES));
    }

    @Test
    public void vanilla_otherRules_stayTheSame() {
        JsonElement settings = json("{'surface_rule':{'type':'minecraft:sequence','sequence':[]}}");
        assertEquals(settings, LandRules.vanilla(settings, BIOMES));
        JsonElement text = json("'terrablender:merged'");
        assertSame(text, LandRules.vanilla(text, BIOMES));
    }
}
