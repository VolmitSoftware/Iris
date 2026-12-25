package art.arcane.iris.pack.validation;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.world.loot.IrisLootTable;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** What a pack loses on a server without a mod it names: the entry that names it, and nothing beside it. */
public class ModContentWalkerTest {
    private static final Gson GSON = new Gson();
    private static final String[] MISSING = {"somemod:ore", "somemod:planks", "somemod:reed", "minecraft:sulfur"};

    private static ContentGate gate() {
        return new ContentGate(CompatFixtures.registries(MISSING), Map.of(), new PackCompatReport());
    }

    private static <T extends IrisRegistrant> T load(Class<T> type, String json) {
        T loaded = GSON.fromJson(json, type);
        loaded.setLoadKey("test");
        return loaded;
    }

    /** Loads the file, gates it, and returns the part of it at {@code field} as it is generated. */
    private static JsonElement survives(Class<? extends IrisRegistrant> type, String json, String field, String... dropped) {
        IrisRegistrant loaded = load(type, json);
        CompatStatus status = gate().evaluate(loaded);
        assertFalse(status.reasons().toString(), status.excluded());
        assertEquals(List.of(dropped), status.reasons().stream().map(CompatFinding::detail).toList());
        status.reasons().forEach(finding -> assertEquals(CompatAction.DROPPED, finding.action()));
        JsonElement left = GSON.toJsonTree(loaded);
        for (String step : field.split("/")) {
            left = left instanceof JsonObject object ? object.get(step) : left.getAsJsonArray().get(Integer.parseInt(step));
        }
        return left;
    }

    private static List<String> blocks(JsonElement palette) {
        return palette.getAsJsonArray().asList().stream().map(entry -> entry.getAsJsonObject().get("block").getAsString()).toList();
    }

    private static CompatStatus excluded(Class<? extends IrisRegistrant> type, String json) {
        CompatStatus status = gate().evaluate(load(type, json));
        assertTrue(status.reasons().toString(), status.excluded());
        return status;
    }

    @Test
    public void aLayerLosesTheBlockAndKeepsItsOthers() {
        assertEquals(List.of("stone", "sand"), blocks(survives(IrisBiome.class, """
                {"layers":[{"palette":[{"block":"stone"},{"block":"somemod:ore"},{"block":"sand"}]}]}""",
                "layers/0/palette", "layers[0].palette[1]")));
    }

    @Test
    public void aLayerWithoutBlocksLeavesTheOtherLayers() {
        JsonElement layers = survives(IrisBiome.class, """
                {"layers":[{"palette":[{"block":"somemod:ore"}]},{"palette":[{"block":"sand"}]}],
                 "slab":{"palette":[{"block":"somemod:planks"}]}}""", "layers", "slab.palette[0]", "layers[0].palette[0]");

        assertEquals(1, layers.getAsJsonArray().size());
        assertEquals(List.of("sand"), blocks(layers.getAsJsonArray().get(0).getAsJsonObject().get("palette")));
    }

    @Test
    public void aSlabOfAMissingBlockIsNoSlab() {
        assertTrue(survives(IrisBiome.class, """
                {"slab":{"palette":[{"block":"somemod:planks"}]}}""", "slab/palette", "slab.palette[0]").getAsJsonArray().isEmpty());
    }

    @Test
    public void aDecoratorWithoutBlocksLeavesTheOthers() {
        JsonElement decorators = survives(IrisBiome.class, """
                {"decorators":[{"palette":[{"block":"somemod:reed"}]},{"palette":[{"block":"sand"},{"block":"somemod:reed"}],
                 "topPalette":[{"block":"somemod:reed"}],"whitelist":[{"block":"somemod:ore"}]}]}""", "decorators",
                "decorators[0].palette[0]", "decorators[1].palette[1]", "decorators[1].topPalette[0]");

        assertEquals(1, decorators.getAsJsonArray().size());
        assertEquals(List.of("sand"), blocks(decorators.getAsJsonArray().get(0).getAsJsonObject().get("palette")));
        assertEquals(List.of("somemod:ore"), blocks(decorators.getAsJsonArray().get(0).getAsJsonObject().get("whitelist")));
    }

    @Test
    public void aDepositAndAnOreWithoutBlocksLeaveTheOthers() {
        String json = """
                {"deposits":[{"palette":[{"block":"stone"}]},{"palette":[{"block":"somemod:ore"}]}],
                 "ores":[{"palette":{"palette":[{"block":"somemod:ore"}]}},{"palette":{"palette":[{"block":"stone"},{"block":"somemod:ore"}]}}]}""";
        String[] dropped = {"deposits[1].palette[0]", "ores[0].palette.palette[0]", "ores[1].palette.palette[1]"};

        assertEquals(1, survives(IrisDimension.class, json, "deposits", dropped).getAsJsonArray().size());
        JsonElement ores = survives(IrisDimension.class, json, "ores", dropped);
        assertEquals(1, ores.getAsJsonArray().size());
        assertEquals(List.of("stone"), blocks(ores.getAsJsonArray().get(0).getAsJsonObject().getAsJsonObject("palette").get("palette")));
    }

    @Test
    public void aDimensionMadeOfAMissingBlockIsLeftOut() {
        CompatStatus status = excluded(IrisDimension.class, """
                {"rockPalette":{"palette":[{"block":"somemod:ore"}]}}""");

        assertEquals(List.of("rockPalette.palette[0]", "rockPalette"), status.reasons().stream().map(CompatFinding::detail).toList());
        assertEquals("somemod:ore", status.reasons().getLast().key());
        assertFalse(gate().evaluate(load(IrisDimension.class, """
                {"rockPalette":{"palette":[{"block":"stone"},{"block":"somemod:ore"}]}}""")).excluded());
    }

    @Test
    public void whatIsUnsetWhenItsBlocksAreMissingTakesItsDefault() {
        JsonElement hydrology = survives(IrisDimension.class, """
                {"hydrology":{"fluids":[{"name":"ooze","palette":{"palette":[{"block":"somemod:ore"}]}}],
                 "ponds":{"materials":{"bed":{"palette":[{"block":"somemod:ore"}]},"shore":{"palette":[{"block":"sand"}]}}}}}""", "hydrology",
                "hydrology.ponds.materials.bed.palette[0]", "hydrology.fluids[0].palette.palette[0]");

        JsonObject fluid = hydrology.getAsJsonObject().getAsJsonArray("fluids").get(0).getAsJsonObject();
        assertEquals("ooze", fluid.get("name").getAsString());
        assertEquals(List.of("minecraft:water"), blocks(fluid.getAsJsonObject("palette").get("palette")));
        JsonObject materials = hydrology.getAsJsonObject().getAsJsonObject("ponds").getAsJsonObject("materials");
        assertFalse(materials.has("bed"));
        assertEquals(List.of("sand"), blocks(materials.getAsJsonObject("shore").get("palette")));
    }

    @Test
    public void aThemeLosesTheMaterialAndAStructureTheTheme() {
        JsonElement themes = survives(IrisStructure.class, """
                {"layout":{"themes":[{"name":"a","materials":[{"role":"wall","block":"somemod:planks"},{"role":"roof","block":"stone"}]},
                 {"name":"b","materials":[{"role":"wall","palette":{"palette":[{"block":"somemod:planks"}]}}]}]}}""", "layout/themes",
                "layout.themes[0].materials[0].block", "layout.themes[1].materials[0].palette.palette[0]");

        assertEquals(1, themes.getAsJsonArray().size());
        JsonElement materials = themes.getAsJsonArray().get(0).getAsJsonObject().get("materials");
        assertEquals(List.of("stone"), blocks(materials));
    }

    @Test
    public void aRoadOfAMissingBlockTakesTheDefaultOne() {
        JsonElement town = survives(IrisStructure.class, """
                {"layout":{"town":{"road":{"surface":{"palette":[{"block":"somemod:ore"}]}},"fields":[{"plants":{"palette":[{"block":"somemod:reed"}]},
                 "fence":{"blocks":{"palette":[{"block":"somemod:planks"}]}}}]}}}""", "layout/town",
                "layout.town.road.surface.palette[0]", "layout.town.fields[0].plants.palette[0]", "layout.town.fields[0].fence.blocks.palette[0]");

        assertEquals(List.of("minecraft:dirt_path", "minecraft:gravel", "minecraft:coarse_dirt"),
                blocks(town.getAsJsonObject().getAsJsonObject("road").getAsJsonObject("surface").get("palette")));
        JsonObject field = town.getAsJsonObject().getAsJsonArray("fields").get(0).getAsJsonObject();
        assertFalse(field.has("plants"));
        assertFalse(field.has("fence"));
    }

    @Test
    public void anEditRuleWithoutBlocksLeavesTheOthers() {
        JsonElement edit = survives(IrisStructure.class, """
                {"edit":[{"find":[{"block":"stone"}],"replace":{"palette":[{"block":"somemod:planks"}]}},
                 {"find":[{"block":"sand"}],"replace":{"palette":[{"block":"stone"}]}}]}""", "edit", "edit[0].replace.palette[0]");

        assertEquals(1, edit.getAsJsonArray().size());
        assertEquals(List.of("sand"), blocks(edit.getAsJsonArray().get(0).getAsJsonObject().get("find")));
    }

    @Test
    public void aRecipeKeepsWhatItCanDrawWithout() {
        JsonElement recipe = survives(ProceduralObject.class, """
                {"materials":[{"role":"wood","palette":{"palette":[{"block":"stone"},{"block":"somemod:planks"}]},
                 "forms":{"stairs":"somemod:planks","slab":"stone"},"rules":[{"block":"somemod:reed"},{"block":"sand"}]}],
                 "themes":[{"name":"mod","materials":[{"role":"wood","block":"somemod:planks"}]}],
                 "decorations":[{"block":"somemod:reed"},{"block":"stone"}]}""", "materials/0",
                "materials[0].palette.palette[1]", "materials[0].forms.stairs", "materials[0].rules[0].block",
                "themes[0].materials[0].block", "decorations[0].block");

        assertEquals(List.of("stone"), blocks(recipe.getAsJsonObject().getAsJsonObject("palette").get("palette")));
        assertEquals("", recipe.getAsJsonObject().getAsJsonObject("forms").get("stairs").getAsString());
        assertEquals("stone", recipe.getAsJsonObject().getAsJsonObject("forms").get("slab").getAsString());
        assertEquals(List.of("sand"), blocks(recipe.getAsJsonObject().get("rules")));
    }

    @Test
    public void aRecipeWithoutOneOfItsMaterialsIsLeftOut() {
        CompatStatus status = excluded(ProceduralObject.class, """
                {"materials":[{"role":"leaves","block":"stone"},{"role":"wood","block":"somemod:planks"}]}""");

        assertEquals(List.of("materials[1].block", "materials"), status.reasons().stream().map(CompatFinding::detail).toList());
        assertEquals(List.of(CompatAction.DROPPED, CompatAction.EXCLUDED), status.reasons().stream().map(CompatFinding::action).toList());
    }

    @Test
    public void furnitureLosesTheBlockAndKeepsItsOthers() {
        assertEquals(1, survives(IrisStructure.class, """
                {"layout":{"dungeon":{"contents":[{"furniture":[{"blocks":[{"fixture":{"block":"somemod:planks"}},{"fixture":{"block":"stone"}}]}]}]}}}""",
                "layout/dungeon/contents/0/furniture/0/blocks",
                "layout.dungeon.contents[0].furniture[0].blocks[0].fixture.block").getAsJsonArray().size());
    }

    @Test
    public void aLootEntryOfAMissingItemLeavesTheTable() {
        assertEquals(1, survives(IrisLootTable.class, """
                {"loot":[{"type":"minecraft:diamond"},{"type":"somemod:gem"}]}""", "loot", "loot[1].type").getAsJsonArray().size());
    }

    @Test
    public void aBiomeOfAMissingDerivativeIsLeftOut() {
        assertEquals("somemod:grove", excluded(IrisBiome.class, """
                {"derivative":"somemod:grove"}""").reasons().getFirst().key());
    }

    @Test
    public void aBlockOfThePackThatNamesAMissingBlockCountsAsMissing() {
        IrisBlockData broken = new IrisBlockData("somemod:ore");
        broken.setLoadKey("broken");
        broken.setCompat(gate().evaluate(broken));
        assertTrue(broken.isCompatExcluded());
        Function<String, IrisBlockData> blocks = key -> "broken".equals(key) ? broken : null;
        ContentGate gate = new ContentGate(CompatFixtures.registries(MISSING), Map::of, new PackCompatReport(), blocks);
        IrisBiome biome = load(IrisBiome.class, """
                {"layers":[{"palette":[{"block":"stone"},{"block":"broken"}]}]}""");

        assertFalse(gate.evaluate(biome).excluded());
        assertEquals(1, biome.getLayers().getFirst().getPalette().size());
    }

    @Test
    public void aBackupOrAFallbackStandsInForAMissingBlock() {
        ContentGate gate = new ContentGate(CompatFixtures.registries(MISSING), Map.of("somemod:ore", "minecraft:stone"), new PackCompatReport());
        IrisBiome biome = load(IrisBiome.class, """
                {"layers":[{"palette":[{"block":"somemod:ore"},{"block":"somemod:reed","backup":{"block":"sand"}},{"block":"somemod:planks","backup":{"block":"somemod:reed"}}]}]}""");

        CompatStatus status = gate.evaluate(biome);

        assertEquals(List.of(CompatAction.SUBSTITUTED, CompatAction.SUBSTITUTED, CompatAction.DROPPED),
                status.reasons().stream().map(CompatFinding::action).toList());
        assertEquals(2, biome.getLayers().getFirst().getPalette().size());
    }

    @Test
    public void aMissingBlockOfTheGameLeavesTheWholeFileOut() {
        excluded(IrisBiome.class, """
                {"layers":[{"palette":[{"block":"stone"},{"block":"minecraft:sulfur"},{"block":"somemod:ore"}]}]}""");
    }

    @Test
    public void aCompletePaletteKeepsItsEntriesAndWeights() {
        IrisBiome biome = load(IrisBiome.class, """
                {"layers":[{"palette":[{"block":"stone","weight":3},{"block":"othermod:clay"},{"block":"sand"}]}]}""");
        String written = GSON.toJson(biome);

        assertEquals(List.of(), gate().evaluate(biome).reasons());
        assertEquals(written, GSON.toJson(biome));
    }
}
