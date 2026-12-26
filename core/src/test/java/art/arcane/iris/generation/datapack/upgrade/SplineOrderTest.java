package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.density.DensityCompiler;
import art.arcane.iris.generation.datapack.density.DensityEvaluator;
import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.noise.WorldNoise;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.pack.PackFormat;
import art.arcane.iris.generation.datapack.pack.PackStack;
import org.junit.Test;

import java.util.List;
import java.util.SplittableRandom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public final class SplineOrderTest {
    private static final PackFormat BEFORE = PackFormat.of(121);

    private static Json spline(String coordinate, String... points) {
        return Json.parse("{\"type\": \"spline\", \"spline\": {\"coordinate\": " + coordinate + ", \"points\": [" + String.join(",", points) + "]}}");
    }

    private static String point(double location, String value, double derivative) {
        return "{\"location\": " + location + ", \"value\": " + value + ", \"derivative\": " + derivative + "}";
    }

    private static String alongX() {
        return "{\"type\": \"gradient\", \"axis\": \"x\", \"from_coordinate\": -2000, \"to_coordinate\": 2000, \"from_value\": -2, \"to_value\": 2}";
    }

    private static Json upgrade(Json file) {
        return FormatSteps.upgrade(BEFORE, "worldgen/density_function", "test:spline", file, note -> fail(note));
    }

    private static float[] sample(Json function) {
        PackStack files = new PackStack(List.of());
        DensityCompiler compiler = new DensityCompiler(files, new WorldNoise(files, 0L, false), new Heights(0, 16, 0));
        int step = compiler.compile(compiler.parse(function));
        DensityEvaluator evaluator = new DensityEvaluator(compiler.finish(), false);
        float[] values = new float[4001];
        for (int i = 0; i < values.length; i++) {
            values[i] = evaluator.value(step, i - 2000, 0, 0);
        }
        return values;
    }

    /** The spline as games before 26.4 read it: they looked for the points with a binary search. */
    private static double before(double[][] points, double at) {
        int from = 0;
        int size = points.length;
        while (size > 0) {
            int half = size / 2;
            if (at < points[from + half][0]) {
                size = half;
            } else {
                from += half + 1;
                size -= half + 1;
            }
        }
        int left = from - 1;
        if (left < 0 || left == points.length - 1) {
            double[] end = points[Math.max(left, 0)];
            return end[1] + end[2] * (at - end[0]);
        }
        double width = points[left + 1][0] - points[left][0];
        double rise = points[left + 1][1] - points[left][1];
        double part = (at - points[left][0]) / width;
        double bendLeft = points[left][2] * width - rise;
        double bendRight = -points[left + 1][2] * width + rise;
        return points[left][1] + part * rise + part * (1D - part) * (bendLeft + part * (bendRight - bendLeft));
    }

    @Test
    public void pointsOutOfOrderKeepTheirOldMeaning() {
        SplittableRandom random = new SplittableRandom(9L);
        int moved = 0;
        for (int round = 0; round < 60; round++) {
            double[][] points = new double[2 + random.nextInt(7)][];
            String[] texts = new String[points.length];
            for (int i = 0; i < points.length; i++) {
                points[i] = new double[]{random.nextInt(-7, 8) / 4D, random.nextInt(-8, 9) / 8D, random.nextInt(3) == 0 ? 0D : random.nextInt(-8, 9) / 4D};
                texts[i] = point(points[i][0], String.valueOf(points[i][1]), points[i][2]);
            }
            Json file = spline(alongX(), texts);
            Json upgraded = upgrade(file);
            moved += upgraded.equals(file) ? 0 : 1;
            float[] values = sample(upgraded);
            for (int i = 0; i < values.length; i++) {
                // The value of a jump itself belongs to the piece after it.
                if ((i - 2000) % 250 != 0) {
                    assertEquals(file + " at " + (i - 2000), before(points, (i - 2000) / 1000D), values[i], 2.0E-5D);
                }
            }
        }
        assertTrue("only " + moved + " splines were out of order", moved > 30);
    }

    @Test
    public void pointsInOrderStayAsTheyAre() {
        Json file = spline(alongX(), point(-1D, "0.5", 0D), point(0D, "1", 2D), point(0D, "3", 1D), point(1.5D, "2", 0D));
        assertEquals(file, upgrade(file));
    }

    @Test
    public void nestedSplinesAreSortedToo() {
        String inner = spline(alongX(), point(0.5D, "1", 0D), point(-0.5D, "2", 0D), point(0.75D, "4", 0D)).get("spline").toString();
        Json upgraded = upgrade(spline(alongX(), point(-1D, inner, 0D), point(1D, "0", 0D)));
        Json points = upgraded.need("spline").need("points").elements().getFirst().need("value").need("points");
        float last = Float.NEGATIVE_INFINITY;
        for (Json point : points.elements()) {
            assertTrue(point.need("location").asFloat() >= last);
            last = point.need("location").asFloat();
        }
    }

    @Test
    public void aCurveThatCannotBeCutIsRefused() {
        String inner = spline(alongX(), point(-1D, "1", 0D), point(1D, "2", 0D)).get("spline").toString();
        Json file = spline(alongX(), point(-1D, inner, 0D), point(1D, "0", 0D), point(0D, "3", 0D), point(1.5D, "0", 0D));
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> upgrade(file));
        assertTrue(refused.getMessage(), refused.getMessage().contains("out of order"));
    }
}
