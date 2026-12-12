package art.arcane.iris.pack.datapack.export.emit;

import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.ExportIrFixtures;
import art.arcane.iris.pack.datapack.export.WorldgenExportMode;
import art.arcane.iris.pack.datapack.export.ir.ExportIr;
import art.arcane.iris.pack.datapack.export.ir.MaterialProgram;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class Format26_4WriterTest {
    private static final String SETTINGS = "data/iris_export/worldgen/noise_settings/flat.json";
    private static final String MATERIAL_RULE = "data/iris_export/worldgen/material_rule/flat.json";
    private static final String DENSITY_PREFIX = "data/iris_export/worldgen/density_function/";
    private static final String STONE_FALLBACK = "{\"type\":\"minecraft:block\",\"result_state\":{\"id\":\"minecraft:stone\"}}";
    private static final String SAND_WHEN_ABOVE_WATER = "{\"type\":\"minecraft:condition\",\"if_true\":{\"type\":\"minecraft:water\",\"offset\":0,"
            + "\"surface_depth_multiplier\":0,\"add_stone_depth\":false},\"then_run\":{\"type\":\"minecraft:block\",\"result_state\":{\"id\":\"minecraft:sand\"}}}";

    @Test
    public void forTargetSelectsTheFormatWriter() {
        assertTrue(WorldgenJsonWriter.forTarget(DataVersion.V26_4) instanceof Format26_4Writer);
        assertFalse(WorldgenJsonWriter.forTarget(DataVersion.V26_3) instanceof Format26_4Writer);
    }

    @Test
    public void packMcmetaDeclares26_4Format() {
        JsonObject pack = json(write(fixture()), "pack.mcmeta").getAsJsonObject("pack");
        assertEquals(129, pack.get("min_format").getAsInt());
        assertEquals(129, pack.get("max_format").getAsInt());
    }

    @Test
    public void noiseSettingsDropTheDefaultBlock() {
        JsonObject settings = json(write(fixture()), SETTINGS);
        assertEquals(Set.of("aquifers", "default_fluid", "disable_mob_generation", "legacy_random_source", "material_rule", "noise",
                "noise_router", "sea_level", "spawn_target"), settings.keySet());
        assertEquals(JsonParser.parseString("{\"id\":\"minecraft:water\"}"), settings.get("default_fluid"));
    }

    @Test
    public void unconditionalMaterialRuleIsKeptAsIs() {
        assertEquals(JsonParser.parseString(STONE_FALLBACK), json(write(fixture()), MATERIAL_RULE));
    }

    @Test
    public void conditionalMaterialRuleFallsBackToTheDefaultBlock() {
        JsonElement rule = json(write(withRule(SAND_WHEN_ABOVE_WATER)), MATERIAL_RULE);
        assertEquals(JsonParser.parseString("{\"type\":\"minecraft:sequence\",\"sequence\":[" + SAND_WHEN_ABOVE_WATER + "," + STONE_FALLBACK + "]}"), rule);
    }

    @Test
    public void materialSequenceGainsTheDefaultBlockAsItsLastEntry() {
        String sequence = "{\"type\":\"minecraft:sequence\",\"sequence\":[" + SAND_WHEN_ABOVE_WATER + "]}";
        JsonElement rule = json(write(withRule(sequence)), MATERIAL_RULE);
        assertEquals(JsonParser.parseString("{\"type\":\"minecraft:sequence\",\"sequence\":[" + SAND_WHEN_ABOVE_WATER + "," + STONE_FALLBACK + "]}"), rule);
    }

    @Test
    public void densityFunctionsUseUpscaleInsteadOfInterpolated() {
        SortedMap<String, byte[]> files = write(fixture());
        boolean upscaled = false;
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            if (!file.getKey().startsWith(DENSITY_PREFIX)) {
                continue;
            }
            String text = new String(file.getValue(), StandardCharsets.UTF_8);
            assertFalse(file.getKey(), text.contains("minecraft:interpolated"));
            assertFalse(file.getKey(), text.contains("cell_size_xz"));
            upscaled |= text.contains("minecraft:upscale");
        }
        assertTrue(upscaled);
    }

    @Test
    public void legacyBlockStateSyntaxIsRejected() {
        ExportIr legacy = withRule("{\"type\":\"minecraft:block\",\"result_state\":{\"Name\":\"minecraft:stone\"}}");
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> write(legacy));
        assertTrue(failure.getMessage(), failure.getMessage().contains("26.4"));
    }

    @Test
    public void the26_3WriterRefuses26_4Exports() {
        assertThrows(IllegalArgumentException.class, () -> new Format26_3Writer().write(fixture()));
    }

    private static ExportIr withRule(String rule) {
        ExportIr base = fixture();
        return new ExportIr(base.namespace(), base.target(), base.mode(), base.dimension(), base.noises(), base.router(), base.climate(), base.biomes(),
                new MaterialProgram(JsonParser.parseString(rule)), base.diagnostics(), base.jsonResources(), base.binaryResources());
    }

    private static ExportIr fixture() {
        return ExportIrFixtures.flatNoise(DataVersion.V26_4, WorldgenExportMode.PRESET);
    }

    private static SortedMap<String, byte[]> write(ExportIr ir) {
        return new Format26_4Writer().write(ir);
    }

    private static JsonObject json(SortedMap<String, byte[]> files, String path) {
        byte[] bytes = files.get(path);
        assertTrue(path, bytes != null);
        return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
