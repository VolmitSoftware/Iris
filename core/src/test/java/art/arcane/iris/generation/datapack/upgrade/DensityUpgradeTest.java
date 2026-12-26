package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.density.DensityCompiler;
import art.arcane.iris.generation.datapack.density.DensityEvaluator;
import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.noise.NormalNoise;
import art.arcane.iris.generation.datapack.noise.WorldNoise;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.pack.PackFiles;
import art.arcane.iris.generation.datapack.pack.PackFilter;
import art.arcane.iris.generation.datapack.pack.PackFormat;
import art.arcane.iris.generation.datapack.pack.PackStack;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Every density function of 26.2 and older against what it did there. */
public final class DensityUpgradeTest {
    private static final String CELLS = "t:f#4x8";
    private static final String POINTS = "t:f#points";
    // Goes from -2 at Y -100 to 2 at Y 100.
    private static final String SLOPE = """
            {"type": "minecraft:y_clamped_gradient", "from_y": -100, "to_y": 100, "from_value": -2, "to_value": 2}""";
    private static final String NOISE = """
            {"type": "noise", "noise": "t:n", "xz_scale": 3, "y_scale": 5}""";

    private static PackFiles pack(int format, String... idsAndTexts) {
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (int i = 0; i < idsAndTexts.length; i += 2) {
            files.put("data/t/worldgen/" + idsAndTexts[i] + ".json", idsAndTexts[i + 1].getBytes(StandardCharsets.UTF_8));
        }
        return new PackFiles("pack" + format, PackFormat.of(format), PackFilter.NONE, files);
    }

    private static PackStack older(String function) {
        return new PackStack(List.of(pack(48, "density_function/f", function, "noise/n", "{\"firstOctave\": -4, \"amplitudes\": [1, 0, 1]}")));
    }

    private static NormalNoise noise() {
        return new WorldNoise(older("0"), 5L, false).densityNoise("t:n");
    }

    private static double value(PackStack files, String id, int x, int y, int z) {
        DensityCompiler compiler = new DensityCompiler(files, new WorldNoise(files, 5L, false), new Heights(-64, 384, 63));
        int step = compiler.compile(compiler.parse(Json.of(id)));
        return new DensityEvaluator(compiler.finish(), false).value(step, x, y, z);
    }

    private static double value(String function, int x, int y, int z) {
        return value(older(function), CELLS, x, y, z);
    }

    private static double slope(int y) {
        return Math.clamp(y / 50D, -2D, 2D);
    }

    private static void assertCurve(String function, DoubleUnaryOperator expected) {
        for (int y = -130; y <= 130; y += 13) {
            assertEquals(function + " at " + y, expected.applyAsDouble(slope(y)), value(function, 3, y, 9), 1.0E-5D);
        }
    }

    private static String one(String type) {
        return "{\"type\": \"" + type + "\", \"argument\": " + SLOPE + "}";
    }

    private static String two(String type, String second) {
        return "{\"type\": \"minecraft:" + type + "\", \"argument1\": " + SLOPE + ", \"argument2\": " + second + "}";
    }

    @Test
    public void functionsOfOneValue() {
        assertCurve(SLOPE, x -> x);
        assertCurve("{\"type\": \"constant\", \"argument\": 0.25}", x -> 0.25D);
        assertCurve(one("abs"), Math::abs);
        assertCurve(one("minecraft:square"), x -> x * x);
        assertCurve(one("cube"), x -> x * x * x);
        assertCurve(one("half_negative"), x -> x > 0D ? x : x * 0.5D);
        assertCurve(one("quarter_negative"), x -> x > 0D ? x : x * 0.25D);
        assertCurve(one("squeeze"), x -> {
            double inside = Math.clamp(x, -1D, 1D);
            return inside / 2D - inside * inside * inside / 24D;
        });
        for (String cached : List.of("cache_2d", "cache_once", "cache_all_in_cell", "blend_density")) {
            assertCurve(one(cached), x -> x);
        }
        for (int y : new int[]{-60, -7, 12, 90}) {
            assertEquals(1D / slope(y), value(one("invert"), 0, y, 0), 1.0E-4D);
        }
        assertCurve("{\"type\": \"clamp\", \"input\": " + SLOPE + ", \"min\": -0.5, \"max\": 1}", x -> Math.clamp(x, -0.5D, 1D));
    }

    @Test
    public void functionsOfMoreValues() {
        assertCurve(two("add", "0.75"), x -> x + 0.75D);
        assertCurve(two("mul", SLOPE), x -> x * x);
        assertCurve(two("min", "0.1"), x -> Math.min(x, 0.1D));
        assertCurve(two("max", one("cube")), x -> Math.max(x, x * x * x));
        assertCurve("{\"type\": \"range_choice\", \"input\": " + SLOPE + ", \"min_inclusive\": -1, \"max_exclusive\": 0.5, \"when_in_range\": 7,"
                + " \"when_out_of_range\": " + SLOPE + "}", x -> x >= -1D && x < 0.5D ? 7D : x);
        assertCurve("{\"type\": \"interval_select\", \"input\": " + SLOPE + ", \"thresholds\": [-1, 0.5], \"functions\": [1, 2, " + SLOPE + "]}",
                x -> x < -1D ? 1D : x < 0.5D ? 2D : x);
        assertCurve("{\"type\": \"spline\", \"spline\": {\"coordinate\": " + SLOPE + ", \"points\": [{\"location\": -1, \"value\": 3, \"derivative\": 0},"
                + " {\"location\": 1, \"value\": 5, \"derivative\": 0}]}}", x -> {
            double part = Math.clamp((x + 1D) / 2D, 0D, 1D);
            return 3D + 2D * part * part * (3D - 2D * part);
        });
    }

    @Test
    public void functionsWithoutValues() {
        assertCurve("{\"type\": \"blend_alpha\"}", x -> 1D);
        assertCurve("{\"type\": \"blend_offset\"}", x -> 0D);
        assertCurve("{\"type\": \"beardifier\"}", x -> 0D);
        // The island in the middle, whose old function knew one value for 8 x 8 blocks.
        for (int x = 0; x < 900; x += 88) {
            double away = Math.hypot(x / 8D, 5D) * 8D;
            assertEquals((Math.clamp(100D - away, -100D, 80D) - 8D) / 128D, value("{\"type\": \"end_islands\"}", x, 70, 40), 1.0E-5D);
        }
    }

    @Test
    public void noises() {
        NormalNoise noise = noise();
        String shifted = "{\"type\": \"shifted_noise\", \"noise\": \"t:n\", \"xz_scale\": 0.25, \"y_scale\": 0, \"shift_x\": " + SLOPE
                + ", \"shift_y\": 11, \"shift_z\": -3}";
        for (int y = -90; y < 100; y += 17) {
            int x = 7 * y + 3;
            int z = 1000 - y;
            assertEquals(noise.get(x * 3D, y * 5D, z * 3D), value(NOISE, x, y, z), 1.0E-6D);
            assertEquals(noise.get(x * 0.25D + (float) slope(y), 11D, z * 0.25D - 3D), value(shifted, x, y, z), 1.0E-5D);
            assertEquals(4F * noise.get(x * 0.25D, y * 0.25D, z * 0.25D), value("{\"type\": \"shift\", \"argument\": \"t:n\"}", x, y, z), 1.0E-6D);
            assertEquals(4F * noise.get(x * 0.25D, 0D, z * 0.25D), value("{\"type\": \"shift_a\", \"argument\": \"t:n\"}", x, y, z), 1.0E-6D);
            assertEquals(4F * noise.get(z * 0.25D, x * 0.25D, 0D), value("{\"type\": \"shift_b\", \"argument\": \"t:n\"}", x, y, z), 1.0E-6D);
        }
    }

    @Test
    public void raritiesStretchTheirNoise() {
        NormalNoise noise = noise();
        for (int y = -100; y <= 100; y += 7) {
            double chooser = slope(y);
            double inSpace = chooser < -0.5D ? 0.75D : chooser < 0D ? 1D : chooser < 0.5D ? 1.5D : 2D;
            double flat = chooser < -0.75D ? 0.5D : chooser < -0.5D ? 0.75D : chooser < 0.5D ? 1D : chooser < 0.75D ? 2D : 3D;
            for (String mapper : List.of("type_1", "type_2")) {
                double rarity = mapper.equals("type_1") ? inSpace : flat;
                assertEquals(mapper + " at " + y, rarity * Math.abs(noise.get(40D / rarity, y / rarity, -9D / rarity)), value(
                        "{\"type\": \"weird_scaled_sampler\", \"noise\": \"t:n\", \"rarity_value_mapper\": \"" + mapper + "\", \"input\": " + SLOPE + "}",
                        40, y, -9), 1.0E-5D);
            }
        }
    }

    @Test
    public void cellsTakeTheSizeOfTheirNoiseSettings() {
        NormalNoise noise = noise();
        String cells = "{\"type\": \"interpolated\", \"argument\": " + NOISE + "}";
        double expected = 0D;
        for (int corner = 0; corner < 8; corner++) {
            int x = 40 + (corner & 1) * 8;
            int y = -16 + (corner >> 1 & 1) * 4;
            int z = -8 + (corner >> 2) * 8;
            double share = ((corner & 1) == 0 ? 0.625D : 0.375D) * ((corner >> 1 & 1) == 0 ? 0.75D : 0.25D) * ((corner >> 2) == 0 ? 0.875D : 0.125D);
            expected += share * noise.get(x * 3D, y * 5D, z * 3D);
        }
        assertEquals(expected, value(older(cells), "t:f#8x4", 43, -15, -7), 1.0E-5D);
        assertEquals(noise.get(43 * 3D, -15 * 5D, -7 * 3D), value(older(cells), POINTS, 43, -15, -7), 1.0E-6D);
        String flat = "{\"type\": \"flat_cache\", \"argument\": " + NOISE + "}";
        assertEquals(noise.get(40 * 3D, 0D, -8 * 3D), value(older(flat), CELLS, 43, 77, -5), 1.0E-6D);
    }

    @Test
    public void theHighestGroundIsFound() {
        String search = "{\"type\": \"find_top_surface\", \"density\": " + two("add", "0.2") + ", \"upper_bound\": %s, \"lower_bound\": -64, \"cell_height\": 8}";
        // The slope is above -0.2 from Y -10 upwards.
        assertEquals(40D, value(search.formatted("43"), 0, 0, 0), 0D);
        assertEquals(-8D, value(search.formatted("-3"), 0, 0, 0), 0D);
        assertEquals(-64D, value(search.formatted("-20"), 0, 0, 0), 0D);
    }

    @Test
    public void theOldNetherHasNoisesOfItsOwn() {
        PackStack files = older("""
                {"type": "shifted_noise", "noise": "temperature", "xz_scale": 0.25, "y_scale": 0, "shift_x": {"type": "shift_a", "argument": "offset"},
                 "shift_y": 0, "shift_z": 0}""");
        Json upgraded = files.get("worldgen/density_function", "t:f#points-nether").json();
        assertEquals("minecraft:nether/temperature", upgraded.need("noise").asString());
        assertEquals(0F, upgraded.need("shift_x").asFloat(), 0F);
        assertEquals("minecraft:temperature", files.get("worldgen/density_function", POINTS).json().need("noise").asString());
        assertEquals(-7, files.get("worldgen/noise", "minecraft:nether/temperature").json().need("base_octave").asInt());
    }

    @Test
    public void unknownThingsAreRefusedWithTheirFile() {
        String type = assertThrows(DatapackException.class, () -> value("{\"type\": \"mod:swirl\"}", 0, 0, 0)).getMessage();
        assertEquals("pack48/data/t/worldgen/density_function/f.json: unknown density function type mod:swirl", type);
        String mapper = assertThrows(DatapackException.class, () -> value(
                "{\"type\": \"weird_scaled_sampler\", \"noise\": \"t:n\", \"rarity_value_mapper\": \"type_3\", \"input\": 0}", 0, 0, 0)).getMessage();
        assertTrue(mapper, mapper.startsWith("pack48/data/t/worldgen/density_function/f.json: ") && mapper.endsWith("type_3"));
    }

    @Test
    public void newerFilesUseOlderFunctionsWithoutCells() {
        PackFiles newer = pack(129, "density_function/g", "{\"type\": \"add\", \"left\": 1, \"right\": \"t:f\"}");
        PackFiles plain = pack(48, "density_function/f", "{\"type\": \"cache_2d\", \"argument\": \"t:h\"}", "density_function/h", SLOPE);
        assertEquals(1.5D, value(new PackStack(List.of(newer, plain)), "t:g", 0, 25, 0), 1.0E-6D);
        PackFiles cells = pack(48, "density_function/f", one("interpolated"));
        String refused = assertThrows(DatapackException.class, () -> value(new PackStack(List.of(newer, cells)), "t:g", 0, 25, 0)).getMessage();
        assertTrue(refused, refused.startsWith("pack48/data/t/worldgen/density_function/f.json: ") && refused.contains("minecraft:interpolated"));
    }

    @Test
    public void theFormatOf263NamesItsCells() {
        PackStack files = new PackStack(List.of(pack(121, "density_function/f",
                "{\"type\": \"interpolated\", \"cell_size_xz\": 4, \"cell_size_y\": 8, \"input\": {\"type\": \"square\", \"input\": {\"type\": \"gradient\","
                        + " \"axis\": \"y\", \"from_coordinate\": -100, \"to_coordinate\": 100, \"from_value\": -2, \"to_value\": 2}}}")));
        double low = slope(24) * slope(24);
        double high = slope(32) * slope(32);
        assertEquals(low + (high - low) * 0.375D, value(files, "t:f", 1, 27, 2), 1.0E-6D);
    }
}
