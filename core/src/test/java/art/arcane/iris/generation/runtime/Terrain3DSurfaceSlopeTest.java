package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.generation.terrain.Terrain3DColumnFixtures;
import org.junit.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.DoubleBinaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class Terrain3DSurfaceSlopeTest {
    @Test
    public void flatLowerLedgeIgnoresTheVaryingUpperCap() {
        FakeSurfaces surfaces = new FakeSurfaces();
        surfaces.columns.put(key(0, 0), column(60, 100, 120));
        surfaces.columns.put(key(3, 0), column(60, 150, 200));
        surfaces.columns.put(key(0, 3), column(60, 90, 100));

        assertEquals(0D, TerrainSlopes.terrain3DSurfaceSlope(surfaces, 0, 60, 0), 0D);
    }

    @Test
    public void lowerLedgeUsesTheExistingThreeBlockSlopeMetric() {
        FakeSurfaces surfaces = new FakeSurfaces();
        surfaces.columns.put(key(0, 0), column(60, 100, 120));
        surfaces.columns.put(key(3, 0), column(63, 100, 120));
        surfaces.columns.put(key(0, 3), column(64, 100, 120));

        assertEquals(5D, TerrainSlopes.terrain3DSurfaceSlope(surfaces, 0, 60, 0), 0D);
    }

    @Test
    public void neighboringContinuousRiverTerrainUsesItsPlacementHeight() {
        FakeSurfaces surfaces = new FakeSurfaces();
        surfaces.columns.put(key(0, 0), column(60, 100, 120));
        surfaces.heights = (x, z) -> x == 3D ? 63D : 64D;

        assertEquals(5D, TerrainSlopes.terrain3DSurfaceSlope(surfaces, 0, 60, 0), 0D);
    }

    @Test
    public void topSurfaceAndCaveInteriorsKeepTheExistingSlope() {
        FakeSurfaces surfaces = new FakeSurfaces();
        surfaces.columns.put(key(0, 0), column(60, 100, 120));
        surfaces.slope = 7.25D;

        assertEquals(7.25D, TerrainSlopes.terrain3DSurfaceSlope(surfaces, 0, 120, 0), 0D);
        assertEquals(7.25D, TerrainSlopes.terrain3DSurfaceSlope(surfaces, 0, 50, 0), 0D);
        assertFalse(surfaces.read.contains(key(3, 0)));
        assertFalse(surfaces.read.contains(key(0, 3)));
    }

    @Test
    public void unshapedTerrainKeepsTheExistingSlope() {
        FakeSurfaces surfaces = new FakeSurfaces();
        surfaces.slope = 3.5D;

        assertEquals(3.5D, TerrainSlopes.terrain3DSurfaceSlope(surfaces, 0, 60, 0), 0D);
        assertFalse(surfaces.read.contains(key(3, 0)));
        assertFalse(surfaces.read.contains(key(0, 3)));
    }

    @Test
    public void nearestSurfaceUsesTheLowerFloorOnAnEqualDistance() {
        Terrain3DColumn column = column(60, 80, 100);

        assertEquals(60, column.nearestSurfaceY(80));
        assertEquals(100, column.nearestSurfaceY(81));
        assertEquals(60, column.nearestSurfaceY(Integer.MIN_VALUE));
        assertEquals(100, column.nearestSurfaceY(Integer.MAX_VALUE));
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    private static Terrain3DColumn column(int floor, int ceiling, int top) {
        return Terrain3DColumnFixtures.spansFrom(floor, floor, 0, floor, ceiling, top);
    }

    private static final class FakeSurfaces implements TerrainSlopes.Surfaces {
        private final Map<Long, Terrain3DColumn> columns = new HashMap<>();
        private final Set<Long> read = new HashSet<>();
        private DoubleBinaryOperator heights = (x, z) -> 0D;
        private double slope;

        @Override
        public Terrain3DColumn column(int x, int z) {
            read.add(key(x, z));
            return columns.get(key(x, z));
        }

        @Override
        public double height(int x, int z) {
            return heights.applyAsDouble(x, z);
        }

        @Override
        public double slope(int x, int z) {
            return slope;
        }
    }
}
