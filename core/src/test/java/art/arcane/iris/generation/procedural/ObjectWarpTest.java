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

    @Test public void aMaskLeavesLowerLayersFixedAndCarriesTheAnchoredChest() {
        String stage = """
                {"mode":"SHEAR","amount":8,"span":12,"mask":{"bottom":7}}
                """;
        Map<String,String> original = shape(""), moved = shape(stage);
        assertEquals(original.size(), moved.size());
        assertNotEquals(original, moved);
        original.forEach((at, block) -> {
            int[] pos = BakedBlocks.position(at);
            if (pos[1] < 7) assertEquals(block, moved.get(at));
        });
        var model = fixture.written(FORM.formatted(stage)).previewVariant(0).orElseThrow();
        var lamp = model.getDetails().anchor("lamp").position();
        assertTrue(model.getBlocks().get(lamp).key().contains("chest"));
        assertEquals("test/chest", model.getDetails().fixtures().get(lamp).loot().getFirst());
        assertEquals(original, shape(stage.replace("\"bottom\":7", "\"bottom\":30")));
        assertEquals(original, shape(stage.replace("\"bottom\":7", "\"region\":\"CONNECTED\"").replace("\"span\":12", "\"pivotZ\":99")));
        for (String bad : new String[]{"\"bottom\":9,\"top\":5", "\"on\":[\"missing\"]"}) {
            assertThrows(IllegalArgumentException.class, () -> ProceduralObjectValidator.validateRecipe(
                    fixture.written(FORM.formatted(stage.replace("\"bottom\":7", bad))).definition()));
        }
    }

    @Test public void paintedRowsFollowTheIncomingSilhouette() {
        String stage = """
                {"mode":"SHEAR","amount":5,"span":8,"mask":{"stencil":["1","0"]}}
                """;
        var painted = shape(stage);
        assertNotEquals(shape(""), painted);
        assertEquals(shape(""), shape(stage.replace("1", "0")));
        assertEquals(shape(stage.replace("0", "1")), shape(stage.replace("[\"1\",\"0\"]", "[]")));
        assertNotEquals(painted, shape(stage.replace("\"stencil\"", "\"overhead\":true,\"stencil\"")));
        for (String bad : new String[]{"x", "01", ""}) {
            assertThrows(IllegalArgumentException.class, () -> ProceduralObjectValidator.validateRecipe(
                    fixture.written(FORM.formatted(stage.replace("1", bad))).definition()));
        }
    }

    @Test public void cutsCopiesContractionAndSeparationAreDistinct() {
        int count = shape("").size();
        for (String cut : new String[]{"HOLLOW", "BEVEL", "INSET","TAPER"}) {
            var shape = shape("{\"mode\":\"" + cut + "\",\"amount\":" + (cut.equals("TAPER") ? 65 : 1) + "}");
            assertTrue(cut, shape.size() < count);
            assertEquals(1, shape.values().stream().filter(v -> v.contains("chest")).count());
        }
        assertTrue(shape("{\"mode\":\"EXTRUDE\",\"amount\":3}").size() > count);
        assertTrue(shape("{\"mode\":\"REPEAT\",\"amount\":2}").size() > count);
        for (String mode : new String[]{"BEND", "TWIST", "FRACTURE", "EXPLODE", "SUBDIVIDE"}) {
            var moved = shape("{\"mode\":\"" + mode + "\",\"span\":6,\"amount\":25}");
            assertEquals(mode, count, moved.size());
            assertNotEquals(mode, shape(""), moved);
        }
    }

    @Test public void formulasDriveStagesAndRejectCyclesAndBadWeights() {
        String source = """
                {"params":[{"name":"scale","value":3},{"name":"bend","value":4,"formula":{"operation":"MULTIPLY","b":{"param":"scale"}}}],
                """ + FORM.formatted("{\"mode\":\"BEND\",\"amount\":{\"param\":\"bend\"}}").substring(1);
        var variants = fixture.written(source);
        ProceduralObjectValidator.validateRecipe(variants.definition());
        assertEquals(shape("{\"mode\":\"BEND\",\"amount\":12}"), BakedBlocks.of(variants.previewVariant(0).orElseThrow()));
        for (String bad : new String[]{source.replace("\"param\":\"scale\"", "\"param\":\"bend\""),
                source.replace("\"MULTIPLY\"", "\"PICK\",\"low\":0.85,\"high\":0.3")}) {
            assertThrows(IllegalArgumentException.class, () -> ProceduralObjectValidator.validateRecipe(fixture.written(bad).definition()));
        }
    }

    @Test public void fallingBlocksStopOnSupportsAndKeepTheirContents() {
        String lift = "{\"mode\":\"EXPLODE\",\"span\":4,\"amount\":3}";
        String fall = "{\"mode\":\"COLLAPSE\",\"amount\":25}";
        assertEquals(shape(fall), shape(lift + "," + fall));
        assertNotEquals(shape(lift), shape(lift + "," + fall));
    }

    @Test public void baysLeaveTheMarginsFreeAndRefitWhenTheSpanChanges() {
        String row = """
                {"materials":[{"role":"wall","block":"minecraft:stone"}],
                "parts":[{"cluster":{"layout":"BAYS","facing":0,"radius":%d,"spacing":4,"margin":2,
                "part":{"box":{"width":1,"height":1,"depth":1}}}}]}
                """;
        var blocks = BakedBlocks.of(fixture.written(row.formatted(8)).previewVariant(0).orElseThrow());
        assertEquals(java.util.Set.of("-4,0,0", "0,0,0", "4,0,0"), blocks.keySet());
        assertEquals(5, BakedBlocks.of(fixture.written(row.formatted(12)).previewVariant(0).orElseThrow()).size());
        assertTrue(fixture.written(row.formatted(3)).previewVariant(0).isEmpty());
    }

    @Test public void siteRulesRespectPriorityAndNoise() {
        String source = """
                {"materials":[{"role":"wall","block":"minecraft:stone","rules":[
                {"site":"SKY","block":"minecraft:gold_block","field":{"style":"FLAT"},"threshold":0},
                {"site":"CORNER","block":"minecraft:bricks"},
                {"site":"BASE","block":"minecraft:dirt"}]}],
                "parts":[{"box":{"width":3,"height":3,"depth":3}}]}
                """;
        var blocks = BakedBlocks.of(fixture.written(source).previewVariant(0).orElseThrow());
        assertEquals("minecraft:gold_block",blocks.get("1,2,1"));
        assertEquals("minecraft:bricks",blocks.get("1,1,1"));
        assertEquals("minecraft:dirt",blocks.get("0,0,0"));
        assertEquals("minecraft:stone",blocks.get("0,1,0"));
    }

    @Test public void accessOverridesInversionAndStopsCopiesFillingDoorways() {
        String source = """
                {"materials":[{"role":"wall","block":"minecraft:stone"},{"role":"door","block":"minecraft:oak_planks"}],
                "parts":[{"role":"door","box":{"width":1,"height":2,"depth":1}},
                         {"role":"wall","offset":{"x":-2},"box":{"width":1,"height":2,"depth":1}}],
                "warps":[{"mode":"REPEAT","span":1,"amount":1,"mask":{"protectAccess":%s,"invert":true,"top":-1}}]}
                """;
        var guarded = BakedBlocks.of(fixture.written(source.formatted(true)).previewVariant(0).orElseThrow());
        var loose = BakedBlocks.of(fixture.written(source.formatted(false)).previewVariant(0).orElseThrow());
        assertEquals(4, guarded.size());
        assertTrue(loose.size() > guarded.size());
    }

    @Test public void aRoofShadesTheCrownWithoutChangingUnconfiguredTrees() {
        String source = """
                {"seed":517,"materials":[{"role":"wall","block":"minecraft:stone"},{"role":"wood","block":"minecraft:oak_log"}],
                "parts":[{"offset":{"y":20},"box":{"width":21,"height":1,"depth":21}},
                         {"role":"wood","colony":{"radius":5,"trunk":4,"points":60,%s"height":7}}]}
                """;
        var base = BakedBlocks.of(fixture.written(source.formatted("")).previewVariant(0).orElseThrow());
        assertEquals(base, BakedBlocks.of(fixture.written(source.formatted("\"sunlight\":0,\"avoidance\":0,")).previewVariant(0).orElseThrow()));
        var shaded = BakedBlocks.of(fixture.written(source.formatted("\"sunlight\":1,")).previewVariant(0).orElseThrow());
        assertTrue(shaded.size() < base.size());
    }
}
