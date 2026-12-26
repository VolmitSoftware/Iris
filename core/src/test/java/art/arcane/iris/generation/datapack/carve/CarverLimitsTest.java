package art.arcane.iris.generation.datapack.carve;

import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.random.LegacyRandom;
import org.junit.Test;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Numbers that would keep the making of a chunk busy for hours, or break it, are refused while the files are read. */
public final class CarverLimitsTest {
    private static final Heights HEIGHTS = new Heights(-64, 384, 63);
    private static final String CAVE = """
            {"type": "minecraft:cave", "probability": 1, "y": {"absolute": 20}, "count": %s, "thickness": 1, "room_vertical_radius_multiplier": 1,
             "horizontal_radius_multiplier": 1, "vertical_radius_multiplier": 1, "floor_level": 0}""";
    private static final String CANYON = """
            {"type": "minecraft:canyon", "probability": 1, "y": {"absolute": 20}, "vertical_rotation": 0, "shape": {"distance_factor": %s,
             "thickness": 1, "width_smoothness": 3, "horizontal_radius_factor": 1, "vertical_radius_default_factor": 1,
             "vertical_radius_center_factor": 0, "y_scale": 1}}""";

    @Test
    public void aChunkBeginsAtMostAThousandCaves() {
        for (String count : new String[]{"0", "1000", range("very_biased_to_bottom", 0, 14), range("uniform", 5, 1000)}) {
            Carver.read(Json.parse(CAVE.formatted(count)), HEIGHTS);
        }
        refuse(CAVE.formatted(1001), "minecraft:cave: ", "count", "1001");
        refuse(CAVE.formatted(range("uniform", 0, 2000000000)), "count", "2000000000");
        refuse(CAVE.formatted(range("uniform", -3, 5)), "count", "-3");
    }

    @Test
    public void aCanyonHasAnEnd() {
        for (String factor : new String[]{"-1", "7", "100"}) {
            Carver.read(Json.parse(CANYON.formatted(factor)), HEIGHTS);
        }
        refuse(CANYON.formatted("100000000"), "minecraft:canyon: ", "distance_factor", "1.0E8");
        refuse(CANYON.formatted("1e999"), "distance_factor", "Infinity");
    }

    @Test
    public void rangesThatNoRandomCanDrawAreRefused() {
        for (String type : new String[]{"uniform", "biased_to_bottom", "very_biased_to_bottom"}) {
            refuseNumbers(range(type, -2000000000, 2000000000), "-2000000000 to 2000000000");
            refuseNumbers(range(type, 0, Integer.MAX_VALUE), "0 to 2147483647");
            refuseNumbers(range(type, 5, 4), "5 to 4");
            IntSource.read(Json.parse(range(type, 1, Integer.MAX_VALUE))).next(new LegacyRandom(1L));
        }
        refuseNumbers(trapezoid(-2000000000, 2000000000, 0), "-2000000000 to 2000000000");
        refuseNumbers(trapezoid(0, 4, 5), "0 to 4");
        refuseNumbers(trapezoid(0, 4, -10), "0 to 4");
        for (int plateau = -4; plateau <= 4; plateau++) {
            IntSource source = IntSource.read(Json.parse(trapezoid(0, 4, plateau)));
            LegacyRandom random = new LegacyRandom(plateau);
            for (int i = 0; i < 50; i++) {
                source.next(random);
            }
        }
    }

    private static String range(String type, int min, int max) {
        return "{\"type\": \"%s\", \"min_inclusive\": %d, \"max_inclusive\": %d}".formatted(type, min, max);
    }

    private static String trapezoid(int min, int max, int plateau) {
        return "{\"type\": \"trapezoid\", \"min\": %d, \"max\": %d, \"plateau\": %d}".formatted(min, max, plateau);
    }

    private static void refuseNumbers(String source, String named) {
        String message = assertThrows(source, IllegalArgumentException.class, () -> IntSource.read(Json.parse(source))).getMessage();
        assertTrue(message, message.contains(named));
    }

    private static void refuse(String carver, String... named) {
        String message = assertThrows(carver, IllegalArgumentException.class, () -> Carver.read(Json.parse(carver), HEIGHTS)).getMessage();
        for (String part : named) {
            assertTrue(message, message.contains(part));
        }
    }
}
