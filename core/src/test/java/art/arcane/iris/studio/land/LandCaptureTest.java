package art.arcane.iris.studio.land;

import art.arcane.iris.spi.PlatformLand;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;
import art.arcane.volmlib.nativelib.terrain.land.LandFormat;
import art.arcane.volmlib.nativelib.terrain.land.LandLoss;
import art.arcane.volmlib.nativelib.terrain.land.LandPart;
import art.arcane.volmlib.nativelib.terrain.land.LandTerrain;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LandCaptureTest {
    private static final String NOISE = "{\"type\":\"minecraft:overworld\",\"generator\":{\"type\":\"minecraft:noise\","
            + "\"settings\":\"mod:hills\",\"biome_source\":{\"type\":\"minecraft:fixed\",\"biome\":\"mod:meadow\"}}}";

    private final FakeLand game = new FakeLand().dimension("mod:deep/hills", NOISE, "mod:meadow", "mod:hidden")
            .put("dimension_type", "minecraft:overworld", "{\"height\":384}")
            .put("worldgen/noise_settings", "mod:hills", "{\"noise_router\":{\"final_density\":\"mod:shape\"},\"material_rule\":\"mod:ground\"}")
            .put("worldgen/noise_settings", "mod:other", "{}")
            .put("worldgen/density_function", "mod:shape", "{\"type\":\"minecraft:noise\",\"noise\":\"mod:bumps\"}")
            .put("worldgen/noise", "mod:bumps", "{\"firstOctave\":-3,\"amplitudes\":[1.0]}")
            .put("worldgen/material_rule", "mod:ground", "{\"type\":\"minecraft:sequence\",\"sequence\":[]}")
            .put("worldgen/biome", "mod:meadow", "{\"temperature\":0.5,\"has_precipitation\":true,\"carvers\":[\"mod:tunnel\"],\"features\":[[],[\"mod:pebble\"]]}")
            .put("worldgen/biome", "mod:hidden", "{\"temperature\":1.0,\"has_precipitation\":true,\"carvers\":[],\"features\":[]}")
            .put("worldgen/carver", "mod:tunnel", "{\"type\":\"minecraft:cave\",\"replaceable\":\"#mod:diggable\"}")
            .put("worldgen/placed_feature", "mod:pebble", "{\"feature\":\"mod:pebble\",\"placement\":[]}")
            .put("worldgen/placed_feature", "mod:flower", "{\"feature\":\"mod:flower\",\"placement\":[]}")
            .put("worldgen/feature", "mod:pebble", "{\"type\":\"minecraft:block_pile\"}")
            .put("worldgen/feature", "mod:flower", "{\"type\":\"minecraft:simple_block\"}");

    private LandCapture capture() {
        game.tags.put("block#mod:diggable", List.of("minecraft:stone", "mod:slate"));
        return LandCapture.of(game, new NativeLandDimension("mod:deep/hills", "world"));
    }

    private static JsonElement json(String text) {
        return JsonParser.parseString(text);
    }

    @Test
    public void of_followsEveryNameAndLeavesTheRestOut() {
        LandCapture capture = capture();
        assertEquals(Set.of("pack.mcmeta", "data/mod/dimension/deep/hills.json",
                "data/minecraft/dimension_type/overworld.json",
                "data/mod/worldgen/noise_settings/hills.json",
                "data/mod/worldgen/density_function/shape.json",
                "data/mod/worldgen/noise/bumps.json",
                "data/mod/worldgen/material_rule/ground.json",
                "data/mod/worldgen/biome/meadow.json",
                "data/mod/worldgen/biome/hidden.json",
                "data/mod/worldgen/carver/tunnel.json",
                "data/mod/worldgen/placed_feature/pebble.json",
                "data/mod/worldgen/feature/pebble.json",
                "data/mod/tags/block/diggable.json",
                "data/minecraft/tags/block/uncarvable.json",
                "data/minecraft/tags/block/blocks_motion_in_heightmap.json",
                "data/minecraft/tags/worldgen/biome/is_ocean.json",
                "data/minecraft/tags/worldgen/biome/is_deep_ocean.json",
                "data/minecraft/tags/worldgen/biome/is_river.json",
                "data/minecraft/tags/worldgen/biome/is_beach.json"), capture.files().keySet());
        assertEquals(List.of(), capture.missing());
        assertEquals(json(NOISE), capture.files().get("data/mod/dimension/deep/hills.json"));
        assertEquals(json("{\"replace\":true,\"values\":[\"minecraft:stone\",\"mod:slate\"]}"),
                capture.files().get("data/mod/tags/block/diggable.json"));
    }

    @Test
    public void biomes_areThoseOfTheDimension_notThoseThatARuleNames() {
        game.put("worldgen/material_rule", "mod:ground", "{\"type\":\"minecraft:biome\",\"biome_is\":[\"mod:elsewhere\"]}")
                .put("worldgen/biome", "mod:elsewhere", "{\"features\":[]}").put("worldgen/biome", "mod:region", "{\"features\":[]}");
        game.terrains.put("mod:deep/hills", new LandTerrain(NOISE, "{\"regions\":{\"list\":[{\"biomes\":[{\"biome\":\"mod:region\"}]}]}}",
                null, List.of("mod:meadow"), List.of()));
        LandCapture capture = capture();
        assertEquals(List.of("mod:meadow", "mod:region"), List.copyOf(capture.biomes()));
        assertTrue(capture.files().containsKey("data/mod/worldgen/biome/elsewhere.json"));
    }

    @Test
    public void of_biomeChangedInCode_writesWhatItHasNow() {
        game.biomes.put("mod:meadow", new PlatformLand.LiveBiome(0.1F, false, List.of(List.of(), List.of("mod:pebble", "mod:flower"))));
        LandCapture capture = capture();
        assertEquals(json("{\"temperature\":0.1,\"has_precipitation\":false,\"carvers\":[\"mod:tunnel\"],"
                        + "\"features\":[[],[\"mod:pebble\",\"mod:flower\"]]}"),
                json(capture.files().get("data/mod/worldgen/biome/meadow.json").toString()));
        assertTrue(capture.files().containsKey("data/mod/worldgen/feature/flower.json"));
    }

    @Test
    public void of_partWithoutJson_isNamedAndNothingPointsAtIt() {
        LandLoss loss = new LandLoss("worldgen/feature/mod:pebble", "mod.PebbleFeature", "mod", "no codec");
        game.put("worldgen/feature", "mod:pebble", null, loss);
        LandCapture capture = capture();
        assertFalse(capture.files().containsKey("data/mod/worldgen/feature/pebble.json"));
        assertFalse(capture.files().containsKey("data/mod/worldgen/placed_feature/pebble.json"));
        assertEquals(json("[[],[]]"), capture.files().get("data/mod/worldgen/biome/meadow.json").getAsJsonObject().get("features"));
        assertEquals(List.of(loss, new LandLoss("worldgen/placed_feature/mod:pebble", "mod.PebbleFeature", "mod",
                "It needs worldgen/feature/mod:pebble.")), capture.missing());
    }

    @Test
    public void of_terrainWithoutJson_keepsItsBiomes() {
        LandLoss loss = new LandLoss("generator", "plugin.Generator", "Plugin", "no codec");
        game.terrains.put("mod:deep/hills", new LandTerrain(null, null, null, List.of("mod:hidden"), List.of(loss)));
        LandCapture capture = capture();
        assertEquals(Set.of("pack.mcmeta", "data/mod/worldgen/biome/hidden.json"), capture.files().keySet());
        assertEquals(List.of(loss), capture.missing());
    }

    @Test
    public void of_biomesPlacedByMods_goIntoAFileOfTheirOwn() {
        String placement = "{\"regions\":{\"size\":3,\"list\":[{\"name\":\"mod:land\",\"weight\":2,"
                + "\"biomes\":[{\"parameters\":{},\"biome\":\"mod:hidden\"}]}]}}";
        game.terrains.put("mod:deep/hills", new LandTerrain(NOISE, placement, null, List.of("mod:meadow"), List.of()));
        LandCapture capture = capture();
        assertEquals(json(placement), capture.files().get("data/mod/iris/biome_placement/deep/hills.json"));
        assertTrue(capture.files().containsKey("data/mod/worldgen/biome/hidden.json"));
    }

    @Test
    public void of_settingsOfThisDimensionOnly_takeThePlaceOfTheRegistrys() {
        LandLoss loss = new LandLoss("worldgen/noise_settings/mod:hills", "mod.Rule", "mod", "no codec");
        String settings = "{\"noise_router\":{\"depth\":\"mod:shape\"},\"surface_rule\":{\"type\":\"terrablender:merged\",\"base\":\"mod:ground\","
                + "\"sources\":{\"mod\":{\"type\":\"minecraft:block\"}}}}";
        game.terrains.put("mod:deep/hills", new LandTerrain(NOISE, null, new LandPart(settings, List.of(loss)), List.of("mod:meadow"), List.of()));
        LandCapture capture = capture();
        JsonObject rule = capture.files().get("data/mod/worldgen/noise_settings/hills.json").getAsJsonObject().getAsJsonObject("surface_rule");
        assertEquals("minecraft:sequence", rule.get("type").getAsString());
        assertEquals("mod:ground", rule.getAsJsonArray("sequence").get(1).getAsString());
        assertTrue(capture.files().containsKey("data/mod/worldgen/material_rule/ground.json"));
        assertEquals(json(NOISE), capture.files().get("data/mod/dimension/deep/hills.json"));
        assertEquals(List.of(loss), capture.missing());
    }

    @Test
    public void capturesBlockTagsInTheMinecraft1201Folder() {
        game.format = new LandFormat(15, 0);
        LandCapture capture = capture();
        assertTrue(capture.files().containsKey("data/minecraft/tags/blocks/overworld_carver_replaceables.json"));
        assertFalse(capture.files().containsKey("data/minecraft/tags/block/overworld_carver_replaceables.json"));
    }

    @Test
    public void of_tagsThatOnlyCodeNames_areThoseOfTheGame() {
        game.put("worldgen/biome", "mod:sea", "{\"features\":[]}");
        game.tags.put("worldgen/biome#minecraft:is_ocean", List.of("mod:sea"));
        game.tags.put("block#minecraft:nether_carver_replaceables", List.of("mod:slate"));
        game.format = new LandFormat(101, 1);
        LandCapture capture = capture();
        assertEquals(json("{\"replace\":true,\"values\":[\"mod:sea\"]}"), capture.files().get("data/minecraft/tags/worldgen/biome/is_ocean.json"));
        assertFalse(capture.files().containsKey("data/mod/worldgen/biome/sea.json"));
        assertEquals(json("{\"replace\":true,\"values\":[\"mod:slate\"]}"),
                capture.files().get("data/minecraft/tags/block/nether_carver_replaceables.json"));
        assertTrue(capture.files().containsKey("data/minecraft/tags/block/overworld_carver_replaceables.json"));
        assertFalse(capture.files().containsKey("data/minecraft/tags/block/uncarvable.json"));
    }

    @Test
    public void of_tagThatOnlyCodeNamesIsGone_losesGround() {
        game.tags.remove("block#minecraft:uncarvable");
        LandLoss loss = new LandLoss("tags/block/minecraft:uncarvable", "", "", "The game does not give this tag.");
        assertEquals(List.of(loss), capture().missing());
        assertEquals(List.of(loss), capture().lostGround());
    }

    @Test
    public void of_tagNamedWithoutItsSign_isWritten() {
        game.put("worldgen/feature", "mod:pebble", "{\"type\":\"minecraft:x\",\"target\":{\"tag\":\"mod:soil\"},\"state\":{\"Name\":\"mod:flower\"}}");
        game.tags.put("block#mod:soil", List.of());
        LandCapture capture = capture();
        assertEquals(json("{\"replace\":true,\"values\":[]}"), capture.files().get("data/mod/tags/block/soil.json"));
        assertFalse(capture.files().containsKey("data/mod/worldgen/feature/flower.json"));
    }

    @Test
    public void of_nameUsedInTwoRegistries_bringsNoOtherDimension() {
        game.put("dimension_type", "minecraft:overworld", "{\"timelines\":\"mod:day\"}")
                .put("timeline", "mod:day", "{\"clock\":\"mod:other\"}").put("world_clock", "mod:other", "{}");
        LandCapture capture = capture();
        assertTrue(capture.files().containsKey("data/mod/world_clock/other.json"));
        assertFalse(capture.files().containsKey("data/mod/worldgen/noise_settings/other.json"));
    }

    @Test
    public void of_noiseThatOnlyTheGamesCodeNames_isWritten() {
        game.put("worldgen/noise", "minecraft:clay_bands_offset", "{}").put("worldgen/noise", "mod:unused", "{}");
        LandCapture capture = capture();
        assertTrue(capture.files().containsKey("data/minecraft/worldgen/noise/clay_bands_offset.json"));
        assertFalse(capture.files().containsKey("data/mod/worldgen/noise/unused.json"));
    }

    @Test
    public void of_lostCarver_leavesBothFormsOfTheBiome() {
        game.put("worldgen/carver", "mod:tunnel", null).put("worldgen/configured_carver", "mod:tunnel", null)
                .put("worldgen/biome", "mod:hidden", "{\"carvers\":{\"air\":[\"mod:tunnel\",\"mod:other\"]}}");
        LandCapture capture = capture();
        assertEquals(json("[]"), capture.files().get("data/mod/worldgen/biome/meadow.json").getAsJsonObject().get("carvers"));
        assertEquals(json("{\"carvers\":{\"air\":[\"mod:other\"]}}"), capture.files().get("data/mod/worldgen/biome/hidden.json"));
    }

    @Test
    public void of_oneBrokenRegistry_doesNotStopTheRest() {
        game.put("worldgen/noise", "mod:bumps", "not json {");
        LandCapture capture = capture();
        assertEquals(1, capture.missing().size());
        assertEquals("worldgen/noise/mod:bumps", capture.missing().get(0).part());
        assertTrue(capture.files().containsKey("data/mod/worldgen/material_rule/ground.json"));
    }
}
