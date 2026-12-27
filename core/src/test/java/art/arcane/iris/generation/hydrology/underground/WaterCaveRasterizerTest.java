package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class WaterCaveRasterizerTest {
    private static final int SEA = TestWaterCaves.SEA;
    private static final WaterCaveRasterizer.Blocked NOWHERE = WaterCaveRasterizer.Blocked.NOWHERE;

    @Test
    public void cellsMatchTheShapeInEveryChunk() {
        WaterCave cave = TestWaterCaves.forked(11L, 0.6f);
        WaterCaveShape shape = new WaterCaveShape(cave);
        CutCaves world = new CutCaves(List.of(cave), NOWHERE);
        world.forEach((x, y, z, kind) -> {
            String where = x + "," + y + "," + z;
            if (shape.inside(x, y, z)) {
                assertEquals(where, y <= SEA ? WaterCaveRasterizer.WET : WaterCaveRasterizer.DRY, kind);
            } else {
                assertTrue(where + " kind " + kind, kind == WaterCaveRasterizer.NONE || kind == WaterCaveRasterizer.GUARD);
            }
        });
        assertTrue(world.count(WaterCaveRasterizer.WET) > 2000L);
        assertTrue(world.count(WaterCaveRasterizer.DRY) > 2000L);
    }

    @Test
    public void waterIsWalledAcrossChunkLines() {
        for (long id = 12L; id < 16L; id++) {
            new CutCaves(List.of(TestWaterCaves.winding(id, 0.6f)), NOWHERE).assertWalled();
            new CutCaves(List.of(TestWaterCaves.forked(id, 1f)), NOWHERE).assertWalled();
            new CutCaves(List.of(TestWaterCaves.leadingOn(id, 0.6f)), NOWHERE).assertWalled();
        }
    }

    @Test
    public void guardStaysAtOrBelowTheWaterSoItCannotFillOpenAir() {
        CutCaves world = new CutCaves(List.of(TestWaterCaves.winding(13L, 0.6f)), NOWHERE);
        world.forEach((x, y, z, kind) -> assertTrue("guard at " + y, kind != WaterCaveRasterizer.GUARD || y <= SEA));
        assertTrue(world.count(WaterCaveRasterizer.GUARD) > 0L);
    }

    @Test
    public void excludedCellsStayRockAndNextWaterIsGuarded() {
        WaterCave cave = TestWaterCaves.winding(14L, 0.6f);
        int wallX = (int) cave.main().xs()[24];
        WaterCaveShape shape = new WaterCaveShape(cave);
        CutCaves world = new CutCaves(List.of(cave), (x, y, z) -> x >= wallX);
        long[] guarded = new long[1];
        world.forEach((x, y, z, kind) -> {
            if (x >= wallX) {
                assertFalse(kind == WaterCaveRasterizer.WET || kind == WaterCaveRasterizer.DRY);
                guarded[0] += kind == WaterCaveRasterizer.GUARD && shape.inside(x, y, z) ? 1L : 0L;
            }
        });
        assertTrue(guarded[0] > 0L);
        world.assertWalled();
    }

    @Test
    public void chunksFarFromTheCaveHoldNothing() {
        assertNull(WaterCaveRasterizer.cells(List.of(TestWaterCaves.winding(15L, 0.6f)), 1000, 1000, () -> {
            throw new AssertionError("asked what is blocked where no cave reaches");
        }));
    }

    @Test
    public void everyCellReachesTheWorld() {
        WaterCave cave = TestWaterCaves.winding(21L, 0.6f);
        RecordedCells recorder = new RecordedCells();
        long[] counts = new long[4];
        for (int chunkX = cave.bounds()[0] >> 4; chunkX <= cave.bounds()[2] >> 4; chunkX++) {
            for (int chunkZ = cave.bounds()[1] >> 4; chunkZ <= cave.bounds()[3] >> 4; chunkZ++) {
                new WaterCaveRasterizer().write(List.of(cave), chunkX, chunkZ, recorder.writer, () -> NOWHERE);
                WaterCaveRasterizer.Cells cells = WaterCaveRasterizer.cells(List.of(cave), chunkX, chunkZ, () -> NOWHERE);
                for (int cell = 0; cells != null && cell < cells.kinds().length; cell++) {
                    counts[cells.kinds()[cell]]++;
                }
            }
        }
        assertEquals(counts[WaterCaveRasterizer.WET], written(recorder, HydrologyCaveAction.WET_SOURCE));
        assertEquals(counts[WaterCaveRasterizer.DRY], written(recorder, HydrologyCaveAction.DRY_AIR));
        assertEquals(counts[WaterCaveRasterizer.GUARD], written(recorder, HydrologyCaveAction.SEAL_GUARD));
        assertTrue(counts[WaterCaveRasterizer.WET] > 2000L);
    }

    private static long written(RecordedCells recorder, HydrologyCaveAction action) {
        return recorder.cells.values().stream().filter(cell -> cell.equals(new HydrologyCaveCell(action, HydrologyCaveCell.SEA_FLUID))).count();
    }

    @Test
    public void tunnelOpensOutsideTheWaterWalls() {
        WaterCave cave = TestWaterCaves.leadingOn(18L, 0.6f);
        CutCaves world = new CutCaves(List.of(cave), NOWHERE);
        WaterCave.Tunnel way = cave.tunnel();
        assertEquals(WaterCaveRasterizer.DRY, world.at(Math.round(way.xs()[1]), SEA + 2, Math.round(way.zs()[1])));
        assertEquals(WaterCaveRasterizer.DRY, world.at(Math.round(way.xs()[2]) - 1, SEA - 9, Math.round(way.zs()[2])));
        world.assertWalled();
    }

    @Test
    public void crossingCavesKeepTheirWaterApart() {
        List<WaterCave> caves = List.of(TestWaterCaves.straight(21L, 0f, 0f, SEA), TestWaterCaves.straight(22L, 30f, 5f, SEA - 6), TestWaterCaves.winding(23L, 0.6f));
        CutCaves world = new CutCaves(caves, NOWHERE);
        world.assertWalled();
        world.forEach((x, y, z, kind) -> {
            if (kind != WaterCaveRasterizer.WET) {
                return;
            }
            WaterCave owner = world.owner(x, y, z);
            for (int dx = -WaterCaveRasterizer.SHELL; dx <= WaterCaveRasterizer.SHELL; dx++) {
                for (int dy = -WaterCaveRasterizer.SHELL; dy <= WaterCaveRasterizer.SHELL; dy++) {
                    assertTrue(world.at(x + dx, y + dy, z) != WaterCaveRasterizer.WET || world.owner(x + dx, y + dy, z).equals(owner));
                }
            }
        });
    }

    @Test
    public void orderOfTheCavesMakesNoDifference() {
        List<WaterCave> caves = new ArrayList<>(List.of(TestWaterCaves.straight(21L, 0f, 0f, SEA), TestWaterCaves.straight(22L, 30f, 5f, SEA - 6), TestWaterCaves.winding(23L, 0.6f)));
        List<WaterCave> reversed = new ArrayList<>(caves);
        Collections.reverse(reversed);
        for (int chunkX = 0; chunkX < 6; chunkX++) {
            WaterCaveRasterizer.Cells forward = WaterCaveRasterizer.cells(caves, chunkX, 0, () -> NOWHERE);
            WaterCaveRasterizer.Cells backward = WaterCaveRasterizer.cells(reversed, chunkX, 0, () -> NOWHERE);
            assertNotNull(forward);
            assertNotNull(backward);
            assertArrayEquals(forward.kinds(), backward.kinds());
            assertArrayEquals(forward.owners(), backward.owners());
        }
    }
}
