package art.arcane.iris.generation.procedural;

import art.arcane.iris.pack.ProceduralObjectValidator;
import art.arcane.iris.structure.object.IrisObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.*;

public class ObjectWarpTest {
    private ProceduralFixture fixture;
    private static final String FORM = """
            {"seed":310,"variants":3,"materials":[{"role":"wall","block":"minecraft:stone"}],
             "parts":[{"box":{"width":11,"depth":13,"height":16}},
                      {"anchor":"lamp","offset":{"y":16,"x":4},"blocks":[{"fixture":{"block":"minecraft:chest","loot":["test/chest"]}}]}],
             "warps":[%s]}
            """;

    @Before public void bind() throws Exception { fixture = ProceduralFixture.bind(); }
    @After public void unbind() { ProceduralFixture.unbind(); }

    private Map<String,String> shape(String warps) {
        return BakedBlocks.of(fixture.written(FORM.formatted(warps)).previewVariant(0).orElseThrow());
    }

    @Test public void disabledAndZeroStrengthLeaveTheShapeAlone() {
        assertEquals(shape(""), shape("{\"enabled\":false}"));
        assertEquals(shape(""), shape("{\"x\":0,\"z\":0}"));
        assertEquals(shape(""), shape("{\"noise\":{\"style\":\"FLAT\"}}"));
    }

    @Test public void orderMattersButMassAndAnchoredLootStayTogether() {
        String a = "{\"x\":12,\"y\":6,\"z\":0,\"noise\":{\"style\":\"SIMPLEX\",\"zoom\":0.12,\"fracture\":{\"style\":\"CLOUDS\",\"multiplier\":4}}}";
        String b = "{\"x\":0,\"z\":10}";
        assertNotEquals(shape(""), shape("{}"));
        assertNotEquals(shape(a + "," + b), shape(b + "," + a));
        var variants = fixture.written(FORM.formatted(a + "," + b));
        ProceduralObjectValidator.validateRecipe(variants.definition());
        VariantSize room = ((ProceduralVariants) variants).pool().getFirst().largest().orElseThrow();
        IrisObject object = variants.previewVariant(0).orElseThrow();
        VariantSize actual = VariantSize.of(object);
        assertTrue(room.width() >= actual.width() && room.height() >= actual.height() && room.depth() >= actual.depth());
        assertEquals(shape("").size(), BakedBlocks.of(object).size());
        assertEquals(shape(a + "," + b), BakedBlocks.of(object));
        var spot = object.getDetails().anchor("lamp").position();
        assertTrue(object.getBlocks().get(spot).key().contains("chest"));
        assertEquals("test/chest", object.getDetails().fixtures().get(spot).loot().getFirst());
    }

    @Test public void groundAndSharedAmounts() {
        String source = """
                {"rootRole":"wood","materials":[{"role":"wood","block":"minecraft:oak_log"}],
                 "parts":[{"stem":{"length":24}}],"params":[{"name":"bend","value":9}],
                 "warps":[{"x":{"param":"bend"},"y":12,"z":0,"fade":6}]}
                """;
        var recipe = fixture.written(source);
        ProceduralObjectValidator.validateRecipe(recipe.definition());
        var blocks = BakedBlocks.of(recipe.previewVariant(0).orElseThrow());
        assertTrue(blocks.containsKey("0,0,0"));
        assertTrue(blocks.keySet().stream().anyMatch(at -> BakedBlocks.position(at)[0] != 0));
        for (String invalid : new String[]{source.replace("\"param\":\"bend\"", "\"param\":\"other\""), source.replace("\"y\":12", "\"y\":33")}) {
            assertThrows(IllegalArgumentException.class, () -> ProceduralObjectValidator.validateRecipe(fixture.written(invalid).definition()));
        }
    }
}
