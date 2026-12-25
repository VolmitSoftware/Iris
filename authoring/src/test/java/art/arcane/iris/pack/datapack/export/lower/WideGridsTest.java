package art.arcane.iris.pack.datapack.export.lower;

import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.ir.FieldEvaluator;
import art.arcane.iris.pack.datapack.export.ir.NoiseDef;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class WideGridsTest {
    private static final Map<String, NoiseDef> NOISES = Map.of("iris_export:base", new NoiseDef("base", -7, List.of(1.0, 1.0)));
    private static final Field NOISE = new Field.Noise("iris_export:base", 1.0, 0.0, null, null, null);
    private static final Field VOLUME = new Field.Noise("iris_export:base", 1.0, 1.0, null, null, null);

    @Test
    public void allowedCellsStayAsTheyAre() {
        Field.Grid grid = new Field.Grid(NOISE, 64, 4);

        assertSame(grid, WideGrids.split(grid));
    }

    @Test
    public void splitGridsInterpolateLikeTheWideCell() {
        for (int cell : List.of(66, 92, 128, 180, 360, 720)) {
            assertSameValues(new Field.Grid(NOISE, cell, 1));
        }
    }

    @Test
    public void splitVolumeGridsKeepTheirVerticalCells() {
        assertSameValues(new Field.Grid(VOLUME, 128, 8));
    }

    @Test
    public void sharedLatticeCodesAreReadAtTheCorners() {
        Field code = new Field.Shared("lattice/128", new Field.Grid(NOISE, 128, 1));
        Field band = new Field.Partition(code, List.of(0.0), List.of(new Field.Const(10.0), new Field.Const(80.0)));

        assertSameValues(new Field.Grid(band, 128, 1));
    }

    @Test
    public void unevenCellsStillSplitIntoWholeParts() {
        Field.Grid split = WideGrids.split(new Field.Grid(NOISE, 91, 1));

        assertEquals(13, split.cellXZ());
        assertSameValues(new Field.Grid(NOISE, 91, 1));
    }

    @Test
    public void snappedCellsSplitIntoTheFewestParts() {
        for (int cell = 1; cell <= 2_000; cell++) {
            int snapped = WideGrids.snap(cell);
            assertTrue(cell + " became " + snapped, Math.abs(snapped - cell) <= Math.ceilDiv(cell, WideGrids.MAX_CELL) / 2);
            assertEquals(0, snapped % Math.ceilDiv(cell, WideGrids.MAX_CELL));
            assertTrue(WideGrids.split(new Field.Grid(NOISE, snapped, 1)).cellXZ() <= WideGrids.MAX_CELL);
        }
    }

    private static void assertSameValues(Field.Grid wide) {
        Field.Grid split = WideGrids.split(wide);
        assertTrue("cell " + split.cellXZ(), split.cellXZ() <= WideGrids.MAX_CELL);
        assertEquals(wide.cellY(), split.cellY());
        Random random = new Random(wide.cellXZ());
        for (int index = 0; index < 400; index++) {
            int x = random.nextInt(-4_000, 4_000);
            int y = random.nextInt(-64, 320);
            int z = random.nextInt(-4_000, 4_000);
            if (index % 4 == 0) {
                x = Math.floorDiv(x, wide.cellXZ()) * wide.cellXZ();
            }
            if (index % 8 == 0) {
                z = Math.floorDiv(z, wide.cellXZ()) * wide.cellXZ();
            }
            assertEquals(wide.cellXZ() + " at " + x + "," + y + "," + z, sample(wide, x, y, z), sample(split, x, y, z), 1.0e-4);
        }
    }

    private static double sample(Field field, int x, int y, int z) {
        return FieldEvaluator.sample(field, NOISES, 1337L, DataVersion.V26_4, x, y, z);
    }
}
