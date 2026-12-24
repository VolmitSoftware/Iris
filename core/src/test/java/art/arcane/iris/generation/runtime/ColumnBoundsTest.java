package art.arcane.iris.generation.runtime;

import art.arcane.volmlib.util.interpolation.NoiseBounds;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.Assert.assertEquals;

public class ColumnBoundsTest {
    @Test
    public void everyGeneratorIsInterpolatedBetweenTheFourCorners() {
        SplittableRandom random = new SplittableRandom(0xC01L);
        ColumnBounds column = new ColumnBounds();
        for (int sample = 0; sample < 4000; sample++) {
            GeneratorBounds northWest = corner(random);
            GeneratorBounds northEast = corner(random);
            GeneratorBounds southWest = corner(random);
            GeneratorBounds southEast = corner(random);
            double eastward = random.nextInt(4) * 0.25D;
            double southward = random.nextInt(4) * 0.25D;

            column.blend(northWest, northEast, southWest, southEast, eastward, southward);

            int position = 0;
            for (int generator = 0; generator < 20; generator++) {
                if (!has(northWest, generator) && !has(northEast, generator) && !has(southWest, generator) && !has(southEast, generator)) {
                    continue;
                }
                assertEquals(generator, column.generator(position));
                assertBits(bilinear(northWest.of(generator).min(), northEast.of(generator).min(), southWest.of(generator).min(),
                        southEast.of(generator).min(), eastward, southward), column.low(position));
                assertBits(bilinear(northWest.of(generator).max(), northEast.of(generator).max(), southWest.of(generator).max(),
                        southEast.of(generator).max(), eastward, southward), column.high(position));
                position++;
            }
            assertEquals(position, column.size());
        }
    }

    @Test
    public void fourEqualCornersKeepTheirExactRanges() {
        NoiseBounds range = new NoiseBounds(0.1D, 0.7D);
        ColumnBounds column = new ColumnBounds();
        GeneratorBounds shared = new GeneratorBounds(new int[]{3}, new NoiseBounds[]{range});
        GeneratorBounds copy = new GeneratorBounds(new int[]{3}, new NoiseBounds[]{range});
        for (GeneratorBounds other : List.of(shared, copy)) {
            column.blend(shared, other, shared, other, 0.3D, 0.9D);
            assertEquals(1, column.size());
            assertBits(0.1D, column.low(0));
            assertBits(0.7D, column.high(0));
        }
    }

    private static GeneratorBounds corner(SplittableRandom random) {
        List<Integer> generators = new ArrayList<>();
        List<NoiseBounds> bounds = new ArrayList<>();
        for (int generator = 0; generator < 20; generator++) {
            if (random.nextInt(3) == 0) {
                generators.add(generator);
                bounds.add(new NoiseBounds(random.nextDouble(-40D, 90D), random.nextDouble(-40D, 90D)));
            }
        }
        return new GeneratorBounds(generators.stream().mapToInt(Integer::intValue).toArray(), bounds.toArray(new NoiseBounds[0]));
    }

    private static boolean has(GeneratorBounds bounds, int generator) {
        return bounds.of(generator) != GeneratorBounds.FLAT;
    }

    private static double bilinear(double northWest, double northEast, double southWest, double southEast, double eastward, double southward) {
        double north = northWest + (northEast - northWest) * eastward;
        double south = southWest + (southEast - southWest) * eastward;
        return north + (south - north) * southward;
    }

    private static void assertBits(double expected, double actual) {
        assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual));
    }
}
