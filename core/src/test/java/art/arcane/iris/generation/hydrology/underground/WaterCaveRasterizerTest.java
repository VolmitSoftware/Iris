package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.matter.slices.UpdateMatter;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class WaterCaveRasterizerTest {
    private static final int SEA = TestWaterCaves.SEA;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final WaterCaveRasterizer.Exclusion NOWHERE = WaterCaveRasterizer.Exclusion.NOWHERE;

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
        assertEquals(0L, world.count(WaterCaveRasterizer.FALL));
    }

    @Test
    public void waterIsWalledAcrossChunkLines() {
        for (long id = 12L; id < 16L; id++) {
            new CutCaves(List.of(TestWaterCaves.winding(id, 0.6f)), NOWHERE).assertWalled();
            new CutCaves(List.of(TestWaterCaves.forked(id, 1f)), NOWHERE).assertWalled();
            new CutCaves(List.of(TestWaterCaves.sinking(id, 0.6f, 9)), NOWHERE).assertWalled();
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
        CutCaves world = new CutCaves(List.of(cave), at -> (x, y, z) -> x >= wallX);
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
        assertNull(WaterCaveRasterizer.cells(List.of(TestWaterCaves.winding(15L, 0.6f)), 1000, 1000, NOWHERE));
    }

    @Test
    public void highWaterFallsUntilItLands() {
        WaterCave cave = TestWaterCaves.sinking(16L, 0.6f, 9);
        CutCaves world = new CutCaves(List.of(cave), NOWHERE);
        int[] level = cave.main().level();
        int pool = level[level.length - 1];
        boolean[] tall = new boolean[1];
        world.forEach((x, y, z, kind) -> {
            if (kind != WaterCaveRasterizer.FALL) {
                return;
            }
            byte below = world.at(x, y - 1, z);
            assertTrue("falling water at " + x + "," + y + "," + z + " stops above " + below,
                    below != WaterCaveRasterizer.DRY);
            byte above = world.at(x, y + 1, z);
            boolean fed = above == WaterCaveRasterizer.FALL;
            for (int[] side : SIDES) {
                fed |= world.at(x + side[0], y, z + side[1]) == WaterCaveRasterizer.WET;
            }
            assertTrue("falling water from nowhere at " + x + "," + y + "," + z, fed);
            tall[0] |= y == pool + 1 && world.at(x, pool, z) == WaterCaveRasterizer.WET && world.at(x, pool + 8, z) == WaterCaveRasterizer.FALL;
        });
        assertTrue("no water falls into the pool", tall[0]);
    }

    @Test
    public void fallingWaterReachesTheWorld() {
        WaterCave cave = TestWaterCaves.sinking(21L, 0.6f, 9);
        NativeBlockState falling = mock(NativeBlockState.class);
        RecordedCells recorder = new RecordedCells();
        long falls = 0L;
        for (int chunkX = cave.bounds()[0] >> 4; chunkX <= cave.bounds()[2] >> 4; chunkX++) {
            for (int chunkZ = cave.bounds()[1] >> 4; chunkZ <= cave.bounds()[3] >> 4; chunkZ++) {
                new WaterCaveRasterizer().write(List.of(cave), chunkX, chunkZ, recorder.writer, NOWHERE, (fluid, x, z) -> falling);
                WaterCaveRasterizer.Cells cells = WaterCaveRasterizer.cells(List.of(cave), chunkX, chunkZ, NOWHERE);
                for (int cell = 0; cells != null && cell < cells.kinds().length; cell++) {
                    falls += cells.kinds()[cell] == WaterCaveRasterizer.FALL ? 1L : 0L;
                }
            }
        }
        assertTrue("falls " + falls, falls > 20L);
        assertEquals(falls, recorder.blocks.size());
        for (long at : recorder.blocks.keySet()) {
            assertSame(UpdateMatter.ON, recorder.updates.get(at));
            assertEquals(HydrologyCaveAction.DRY_AIR, recorder.cells.get(at).action());
        }
    }

    @Test
    public void fallsNeverRestWhereTheGameWouldTurnThemStill() {
        long falls = 0L;
        for (long id = 30L; id < 70L; id++) {
            CutCaves world = new CutCaves(List.of(TestWaterCaves.sinking(id, 1f, 2 + (int) (id % 8L), id * 0.37D)), NOWHERE);
            world.forEach((x, y, z, kind) -> {
                byte below = world.at(x, y - 1, z);
                if (kind != WaterCaveRasterizer.FALL || below == WaterCaveRasterizer.FALL) {
                    return;
                }
                int still = 0;
                for (int[] side : SIDES) {
                    still += world.at(x + side[0], y, z + side[1]) == WaterCaveRasterizer.WET ? 1 : 0;
                }
                assertTrue("falling water at " + x + "," + y + "," + z + " has " + still + " still blocks beside it", still < 2);
            });
            falls += world.count(WaterCaveRasterizer.FALL);
            world.assertWalled();
        }
        assertTrue("falling cells " + falls, falls > 500L);
    }

    @Test
    public void everyFallOpensUpToTheWaterAboveIt() {
        for (long id = 50L; id < 56L; id++) {
            WaterCave cave = TestWaterCaves.underLowRoof(id, 12);
            CutCaves world = new CutCaves(List.of(cave), NOWHERE);
            WaterCave.Arm arm = cave.main();
            Set<List<Integer>> reached = new HashSet<>();
            ArrayDeque<List<Integer>> frontier = new ArrayDeque<>();
            frontier.add(List.of(Math.round(arm.xs()[2]), arm.level()[0], Math.round(arm.zs()[2])));
            while (!frontier.isEmpty()) {
                List<Integer> at = frontier.poll();
                byte kind = world.at(at.get(0), at.get(1), at.get(2));
                if ((kind == WaterCaveRasterizer.WET || kind == WaterCaveRasterizer.FALL) && reached.add(at)) {
                    for (int[] side : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}}) {
                        frontier.add(List.of(at.get(0) + side[0], at.get(1) + side[1], at.get(2) + side[2]));
                    }
                }
            }
            int lake = arm.last() - 4;
            assertTrue("water of cave " + id + " never reaches its lake", reached.contains(List.of(Math.round(arm.xs()[lake]), arm.level()[lake], Math.round(arm.zs()[lake]))));
        }
    }

    @Test
    public void fallCannotReachPastItsColumn() {
        CutCaves world = new CutCaves(List.of(TestWaterCaves.sinking(17L, 0.3f, 12)), NOWHERE);
        long falls = world.count(WaterCaveRasterizer.FALL);
        assertTrue("falling cells " + falls, falls > 40L && falls < 900L);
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
        List<WaterCave> caves = List.of(TestWaterCaves.straight(21L, 0f, 0f, SEA), TestWaterCaves.straight(22L, 30f, 5f, SEA - 6), TestWaterCaves.sinking(23L, 0.6f, 9));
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
        List<WaterCave> caves = new ArrayList<>(List.of(TestWaterCaves.straight(21L, 0f, 0f, SEA), TestWaterCaves.straight(22L, 30f, 5f, SEA - 6), TestWaterCaves.sinking(23L, 0.6f, 9)));
        List<WaterCave> reversed = new ArrayList<>(caves);
        Collections.reverse(reversed);
        for (int chunkX = 0; chunkX < 6; chunkX++) {
            WaterCaveRasterizer.Cells forward = WaterCaveRasterizer.cells(caves, chunkX, 0, NOWHERE);
            WaterCaveRasterizer.Cells backward = WaterCaveRasterizer.cells(reversed, chunkX, 0, NOWHERE);
            assertNotNull(forward);
            assertNotNull(backward);
            assertArrayEquals(forward.kinds(), backward.kinds());
            assertArrayEquals(forward.owners(), backward.owners());
        }
    }
}
