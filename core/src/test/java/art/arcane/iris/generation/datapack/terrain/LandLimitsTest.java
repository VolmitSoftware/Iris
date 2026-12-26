package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.land.SampleHills;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** What a dimension may not ask for is refused while its files are read, with the file and the value. */
public final class LandLimitsTest {
    private static final String BLOCK = "{\"type\": \"minecraft:block\", \"result_state\": \"minecraft:stone\"}";

    @Test
    public void rulesThatDoubleWithEveryNameAreRefused() {
        assertEquals(384, land(-64, 384, rules(10)).groundHeight());
        String message = refusal(-64, 384, rules(25));
        assertTrue(message, message.startsWith("sample:r"));
        assertTrue(message, message.contains("262144"));
        assertTrue(message, message.contains("worldgen/material_rule sample:r0 > worldgen/material_rule sample:r1"));
    }

    @Test
    public void heightsStayWithinTheLimitsOfTheGame() {
        assertEquals(4064, land(-2032, 4064, Map.of("worldgen/material_rule/sample:r0", BLOCK)).groundHeight());
        for (int[] space : new int[][]{{-2048, 384}, {0, 2048}, {-60, 384}, {0, 100}, {2147483632, 16}, {0, -16}}) {
            Map<String, String> files = new HashMap<>(Map.of("worldgen/material_rule/sample:r0", BLOCK));
            String named = "a height of " + space[1] + " from " + space[0];
            String settings = refusal(space[0], space[1], files);
            assertTrue(settings, settings.startsWith(SampleHills.DIMENSION + ": ") && settings.contains(named));
            files.put("dimension_type/sample:type", "{\"min_y\": %d, \"height\": %d}".formatted(space[0], space[1]));
            files.put("dimension/" + SampleHills.DIMENSION, """
                    {"type": "sample:type", "generator": {"type": "minecraft:noise", "settings": "%s",
                     "biome_source": {"type": "minecraft:fixed", "biome": "%s"}}}""".formatted(SampleHills.DIMENSION, SampleHills.MEADOW));
            String type = refusal(-64, 384, files);
            assertTrue(type, type.startsWith("sample:type: ") && type.contains(named));
        }
    }

    /** A chain in which every rule names the next one twice. */
    private static Map<String, String> rules(int length) {
        Map<String, String> files = new HashMap<>();
        for (int i = 0; i < length; i++) {
            files.put("worldgen/material_rule/sample:r" + i, "{\"type\": \"minecraft:sequence\", \"sequence\": [\"sample:r%1$d\", \"sample:r%1$d\"]}"
                    .formatted(i + 1));
        }
        files.put("worldgen/material_rule/sample:r" + length, BLOCK);
        return files;
    }

    private static String refusal(int minY, int height, Map<String, String> files) {
        return assertThrows(DatapackException.class, () -> land(minY, height, files)).getMessage();
    }

    private static LandDimension land(int minY, int height, Map<String, String> others) {
        Map<String, String> files = new HashMap<>(others);
        files.put("worldgen/noise_settings/" + SampleHills.DIMENSION, """
                {"noise": {"min_y": %d, "height": %d}, "sea_level": 63, "legacy_random_source": false, "default_fluid": "minecraft:water",
                 "noise_router": {"temperature": 0, "vegetation": 0, "continents": 0, "erosion": 0, "depth": 0, "ridges": 0,
                  "chunk_surface_level": 0, "final_density": 1}, "material_rule": "sample:r0"}""".formatted(minY, height));
        files.putIfAbsent("dimension/" + SampleHills.DIMENSION, """
                {"type": {"min_y": -2032, "height": 4064}, "generator": {"type": "minecraft:noise", "settings": "%s",
                 "biome_source": {"type": "minecraft:fixed", "biome": "%s"}}}""".formatted(SampleHills.DIMENSION, SampleHills.MEADOW));
        return LandDimension.load(new SampleHills(files), SampleHills.DIMENSION, LandDimension.NORMAL, 1L);
    }
}
