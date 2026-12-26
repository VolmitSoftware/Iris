package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.pack.FixedNames;
import art.arcane.iris.generation.datapack.pack.PackFiles;
import art.arcane.iris.generation.datapack.pack.PackFilter;
import art.arcane.iris.generation.datapack.pack.PackFormat;
import art.arcane.iris.generation.datapack.pack.PackStack;
import art.arcane.iris.generation.datapack.terrain.LandChunk;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Land of a pack for 1.21.1: ground up to {@link #GROUND} with a hollow from -40 to -1. */
public final class OlderPackTest {
    private static final int GROUND = 70;
    private static final String HEIGHT = """
            {"type": "y_clamped_gradient", "from_y": -100, "to_y": 400, "from_value": -100, "to_value": 400}""";
    private static final String SLOPE = """
            {"type": "y_clamped_gradient", "from_y": 0, "to_y": %1$d, "from_value": %1$d, "to_value": -%1$d}""".formatted(2 * GROUND);

    private boolean aquifers;
    private boolean veins;
    private boolean inline;
    private double floodedness;
    private double lava;
    private double toggle = 0.7D;
    private String rule = """
            {"type": "sequence", "sequence": [
             {"type": "condition", "if_true": {"type": "vertical_gradient", "random_name": "t:floor", "true_at_and_below": {"above_bottom": 0},
              "false_at_and_above": {"above_bottom": 1}}, "then_run": {"type": "block", "result_state": {"Name": "minecraft:bedrock"}}},
             {"type": "condition", "if_true": {"type": "stone_depth", "offset": 0, "surface_type": "floor", "add_surface_depth": false,
              "secondary_depth_range": 0}, "then_run": {"type": "condition", "if_true": {"type": "above_preliminary_surface"},
              "then_run": {"type": "block", "result_state": {"Name": "minecraft:grass_block", "Properties": {"snowy": "true"}}}}}]}""";

    private LandDimension land() {
        String settings = """
                {"noise": {"min_y": -64, "height": 256, "size_horizontal": 1, "size_vertical": 2}, "sea_level": 63, "legacy_random_source": false,
                 "disable_mob_generation": false, "aquifers_enabled": %s, "ore_veins_enabled": %s, "default_block": {"Name": "t:rock"},
                 "default_fluid": {"Name": "minecraft:water", "Properties": {"level": "0"}}, "spawn_target": [], "surface_rule": %s,
                 "noise_router": {"temperature": 0, "vegetation": 0, "continents": 0, "erosion": 0, "depth": 0, "ridges": 0, "barrier": 0,
                  "fluid_level_floodedness": %s, "fluid_level_spread": 0, "lava": %s, "vein_toggle": %s, "vein_ridged": -1, "vein_gap": 1,
                  "initial_density_without_jaggedness": %s, "final_density": {"type": "range_choice", "input": %s, "min_inclusive": -40,
                   "max_exclusive": 0, "when_in_range": -1, "when_out_of_range": %s}}}""".formatted(aquifers, veins, rule, floodedness, lava, toggle,
                SLOPE, HEIGHT, SLOPE);
        Map<String, byte[]> files = new TreeMap<>();
        put(files, "worldgen/noise_settings/s", settings);
        put(files, "worldgen/biome/b", "{\"has_precipitation\": false, \"temperature\": 0.8, \"downfall\": 0, \"carvers\": {}}");
        put(files, "dimension/d", """
                {"type": {"min_y": -64, "height": 256}, "generator": {"type": "noise", "settings": %s, "biome_source": {"type": "fixed", "biome": "t:b"}}}"""
                .formatted(inline ? settings : "\"t:s\""));
        for (String noise : FixedNames.noises()) {
            game(files, "worldgen/noise/" + noise, "{\"firstOctave\": -6, \"amplitudes\": [1.0]}");
        }
        for (String tag : FixedNames.blockTags(PackFormat.of(48))) {
            game(files, "tags/block/" + tag, "{\"values\": []}");
        }
        return LandDimension.load(new PackStack(List.of(new PackFiles("old", PackFormat.of(48), PackFilter.NONE, files))), "t:d", LandDimension.NORMAL, 3L);
    }

    /** A file of the game, whose id ends the path. */
    private static void game(Map<String, byte[]> files, String path, String text) {
        files.put("data/minecraft/" + path.replace("minecraft:", "") + ".json", text.getBytes(StandardCharsets.UTF_8));
    }

    private static void put(Map<String, byte[]> files, String path, String text) {
        files.put("data/t/" + path + ".json", text.getBytes(StandardCharsets.UTF_8));
    }

    private static String block(LandDimension land, LandChunk chunk, int y) {
        return land.states().name(chunk.block(5, y, 6));
    }

    @Test
    public void groundHasItsRockAndItsSoil() {
        for (boolean inside : new boolean[]{false, true}) {
            inline = inside;
            LandDimension land = land();
            LandChunk chunk = land.generator().chunk(1, -3);
            assertEquals("minecraft:bedrock", block(land, chunk, -64));
            assertEquals("t:rock", block(land, chunk, -63));
            assertEquals("t:rock", block(land, chunk, GROUND - 2));
            assertEquals("minecraft:grass_block[snowy=true]", block(land, chunk, GROUND - 1));
            assertEquals("minecraft:air", block(land, chunk, GROUND));
            // Without aquifers everything below the sea is full.
            assertEquals("minecraft:water", block(land, chunk, -1));
            assertEquals("minecraft:water", block(land, chunk, -40));
        }
    }

    @Test
    public void aquifersDecideAboutHollows() {
        aquifers = true;
        floodedness = -1D;
        LandDimension dry = land();
        assertEquals("minecraft:air", block(dry, dry.generator().chunk(1, -3), -20));
        floodedness = 1D;
        LandDimension full = land();
        assertEquals("minecraft:water", block(full, full.generator().chunk(1, -3), -20));
        floodedness = 0.5D;
        lava = 0.5D;
        LandDimension hot = land();
        assertEquals("minecraft:lava", block(hot, hot.generator().chunk(1, -3), -26));
        assertEquals("minecraft:air", block(hot, hot.generator().chunk(1, -3), -10));
    }

    @Test
    public void veinsLieWhereTheOldGameHadThem() {
        veins = true;
        assertVeins(0, 50, "minecraft:copper_ore", "minecraft:raw_copper_block", "minecraft:granite");
        toggle = -0.7D;
        assertVeins(-60, -41, "minecraft:deepslate_iron_ore", "minecraft:raw_iron_block", "minecraft:tuff");
        toggle = 0.35D;
        LandDimension land = land();
        assertEquals(0L, counts(land).keySet().stream().filter(name -> name.endsWith("_ore")).count());
    }

    /** With a full strength, seven of ten blocks belong to the vein and three of ten of those are ore. */
    private void assertVeins(int minY, int maxY, String ore, String raw, String filler) {
        LandDimension land = land();
        LandChunk chunk = land.generator().chunk(7, 1);
        double vein = 0D;
        double ores = 0D;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = -63; y < GROUND - 1; y++) {
                    String name = land.states().name(chunk.block(x, y, z));
                    boolean isOre = name.equals(ore) || name.equals(raw);
                    if (isOre || name.equals(filler)) {
                        assertTrue(name + " at " + y, y >= minY && y <= maxY);
                        vein++;
                        ores += isOre ? 1D : 0D;
                    }
                }
            }
        }
        assertEquals(0.7D, vein / (256D * (maxY - minY + 1)), 0.02D);
        assertEquals(0.3D, ores / vein, 0.02D);
    }

    private static Map<String, Integer> counts(LandDimension land) {
        Map<String, Integer> counts = new TreeMap<>();
        for (int block : land.generator().chunk(0, 0).blocks()) {
            counts.merge(land.states().name(block), 1, Integer::sum);
        }
        return counts;
    }

    @Test
    public void unknownRulesAreRefusedWithTheirFile() {
        rule = "{\"type\": \"mod:paint\"}";
        assertEquals("old/data/t/worldgen/noise_settings/s.json: unknown surface rule mod:paint", assertThrows(DatapackException.class, this::land).getMessage());
        rule = "{\"type\": \"condition\", \"if_true\": {\"type\": \"mod:night\"}, \"then_run\": {\"type\": \"bandlands\"}}";
        String message = assertThrows(DatapackException.class, this::land).getMessage();
        assertTrue(message, message.startsWith("old/data/t/worldgen/noise_settings/s.json: ") && message.endsWith("mod:night"));
    }
}
