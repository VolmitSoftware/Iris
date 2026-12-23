package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.testsupport.KeyedBlockState;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CaveCellsTest {
    private static final HydrologyCaveCell SPRING = new HydrologyCaveCell(HydrologyCaveAction.SPRING_SOURCE, "water");
    private static final HydrologyCaveCell GUARD = new HydrologyCaveCell(HydrologyCaveAction.SEAL_GUARD, "water");
    private static final HydrologyCaveCell RIM = new HydrologyCaveCell(HydrologyCaveAction.POOL_RIM, "water", new KeyedBlockState("minecraft:ice"));

    @Test
    public void positionsSurviveThePackingOnBothSidesOfTheOrigin() {
        for (int x : new int[]{-30_000_000, -17, -1, 0, 1, 29_999_999}) {
            for (int z : new int[]{-29_999_999, -1, 0, 15, 30_000_000}) {
                for (int y : new int[]{0, 1, 511, 4095}) {
                    long cell = CavePos.pack(x, y, z);
                    assertEquals(x, CavePos.x(cell));
                    assertEquals(y, CavePos.y(cell));
                    assertEquals(z, CavePos.z(cell));
                }
            }
        }
    }

    @Test
    public void aSealTurnsASpringAndItsFlowOffInEitherOrder() {
        for (List<HydrologyCaveCell> order : List.of(List.of(SPRING, GUARD), List.of(GUARD, SPRING))) {
            RecordedCells written = new RecordedCells();
            for (HydrologyCaveCell cell : order) {
                CaveCells cells = new CaveCells();
                cells.add(20, 40, -3, cell);
                cells.flush(written.writer);
            }
            assertEquals(GUARD, written.at(20, 40, -3));
            assertFalse(written.updating(20, 40, -3));
        }
    }

    @Test
    public void aSpringFlowsThroughAPoolRimInEitherOrder() {
        for (List<HydrologyCaveCell> order : List.of(List.of(SPRING, RIM), List.of(RIM, SPRING))) {
            RecordedCells written = new RecordedCells();
            for (HydrologyCaveCell cell : order) {
                CaveCells cells = new CaveCells();
                cells.add(-1, 40, 16, cell);
                cells.flush(written.writer);
            }
            assertEquals(SPRING, written.at(-1, 40, 16));
            assertTrue(written.updating(-1, 40, 16));
        }
    }

    @Test
    public void aBatchReachesEveryChunkItTouches() {
        RecordedCells written = new RecordedCells();
        CaveCells cells = new CaveCells();
        for (int x = -17; x <= 32; x++) {
            cells.add(x, 30, x, GUARD);
        }
        cells.flush(written.writer);
        assertEquals(50, written.cells.size());
        new CaveCells().flush(written.writer);
        assertEquals(50, written.cells.size());
    }
}
