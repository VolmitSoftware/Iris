package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.water.PondMask;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;

public class MaskEdgesTest {
    @Test
    public void clippedSampleGridMatchesIndividualRunDistances() {
        Random random = new Random(123);
        for (int step : new int[]{1, 2, 5, 8}) {
            int minX = -1001;
            int minZ = -47;
            MaskEdges edges = new MaskEdges(MaskEdges.Kind.WATER);
            for (int slot = 0; slot < 5; slot++) {
                PondMask mask = new PondMask(minX + 7, minZ + 4, step, 15, 13,
                        new long[]{random.nextLong(), random.nextLong(), random.nextLong(), random.nextLong()});
                edges.collect(mask, minX, minZ, minX + 100, minZ + 100);
                int[] squared = edges.distances(slot, minX, minZ, 47, 50, 2, 6);
                for (int i = 0; i < squared.length; i++) {
                    long exact = edges.squared(slot, minX + 2 * (i % 47), minZ + 2 * (i / 47));
                    assertEquals(Math.min(exact, 37), squared[i]);
                }
            }
        }
    }
}
