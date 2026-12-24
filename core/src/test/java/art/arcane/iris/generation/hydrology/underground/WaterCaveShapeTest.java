package art.arcane.iris.generation.hydrology.underground;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WaterCaveShapeTest {
    private static final int SEA = TestWaterCaves.SEA;

    private static int[][] section(WaterCaveShape shape, WaterCave cave, int point) {
        int x = (int) cave.main().xs()[point];
        int[][] spans = new int[121][];
        for (int z = -60; z <= 60; z++) {
            int low = Integer.MAX_VALUE;
            int high = Integer.MIN_VALUE;
            for (int y = shape.minY(); y <= shape.maxY(); y++) {
                if (shape.inside(x, y, z + (int) cave.main().zs()[point])) {
                    low = Math.min(low, y);
                    high = Math.max(high, y);
                }
            }
            spans[z + 60] = low == Integer.MAX_VALUE ? null : new int[]{low, high};
        }
        return spans;
    }

    @Test
    public void shapeDependsOnlyOnThePlan() {
        WaterCave a = TestWaterCaves.winding(77L, 0.6f);
        WaterCave b = TestWaterCaves.winding(77L, 0.6f);
        WaterCaveShape first = new WaterCaveShape(a);
        WaterCaveShape second = new WaterCaveShape(b);
        WaterCaveShape scoped = new WaterCaveShape(a).scoped(0, -40, 80, 40);
        for (int x = 8; x < 72; x += 3) {
            for (int z = -30; z < 30; z += 3) {
                for (int y = first.minY(); y <= first.maxY(); y += 2) {
                    assertEquals(first.inside(x, y, z), second.inside(x, y, z));
                    assertEquals(first.inside(x, y, z), scoped.inside(x, y, z));
                }
            }
        }
    }

    @Test
    public void differentCavesGetDifferentRock() {
        WaterCaveShape first = new WaterCaveShape(TestWaterCaves.winding(1L, 0.6f));
        WaterCaveShape second = new WaterCaveShape(TestWaterCaves.winding(2L, 0.6f));
        int differ = 0;
        for (int x = 8; x < 180; x += 2) {
            for (int z = -40; z < 40; z += 2) {
                for (int y = SEA - 8; y <= SEA + 16; y += 2) {
                    differ += first.inside(x, y, z) != second.inside(x, y, z) ? 1 : 0;
                }
            }
        }
        assertTrue("differ " + differ, differ > 200);
    }

    @Test
    public void waterSliceRunsFromMouthToHeadInEveryRoughness() {
        for (float roughness : new float[]{0f, 0.3f, 0.6f, 1f}) {
            for (long id = 1L; id <= 8L; id++) {
                WaterCave cave = TestWaterCaves.winding(id, roughness);
                WaterCaveShape shape = new WaterCaveShape(cave);
                int startX = (int) cave.main().xs()[0];
                int startZ = (int) cave.main().zs()[0];
                assertTrue(shape.inside(startX, SEA, startZ));
                Set<Long> seen = new HashSet<>();
                ArrayDeque<int[]> frontier = new ArrayDeque<>();
                frontier.add(new int[]{startX, startZ});
                seen.add(key(startX, startZ));
                while (!frontier.isEmpty()) {
                    int[] cell = frontier.poll();
                    for (int[] side : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        int nx = cell[0] + side[0];
                        int nz = cell[1] + side[1];
                        if (shape.inside(nx, SEA, nz) && seen.add(key(nx, nz))) {
                            frontier.add(new int[]{nx, nz});
                        }
                    }
                }
                int last = cave.main().xs().length - 1;
                assertTrue("roughness " + roughness + " id " + id, seen.contains(key((int) cave.main().xs()[last], (int) cave.main().zs()[last])) || nearReached(seen, cave, last));
            }
        }
    }

    private static boolean nearReached(Set<Long> seen, WaterCave cave, int point) {
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                if (seen.contains(key((int) cave.main().xs()[point] + dx, (int) cave.main().zs()[point] + dz))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    @Test
    public void sectionsAreNotBoxes() {
        int flatRuns = 0;
        int sections = 0;
        int widest = 0;
        WaterCave cave = TestWaterCaves.winding(5L, 0.6f);
        WaterCaveShape shape = new WaterCaveShape(cave);
        for (int point = 8; point < 44; point += 3) {
            int[][] spans = section(shape, cave, point);
            int longest = 0;
            int run = 0;
            int width = 0;
            Integer last = null;
            for (int[] span : spans) {
                if (span == null) {
                    continue;
                }
                width++;
                run = last != null && last == span[1] ? run + 1 : 1;
                longest = Math.max(longest, run);
                last = span[1];
            }
            flatRuns += longest * 2 > width ? 1 : 0;
            sections++;
            widest = Math.max(widest, width);
        }
        assertTrue("sections with a flat roof over half their width " + flatRuns + " of " + sections, flatRuns * 5 <= sections);
        assertTrue("widest " + widest, widest >= 14);
    }

    @Test
    public void someColumnsHoldOverhangs() {
        WaterCave cave = TestWaterCaves.winding(9L, 0.8f);
        WaterCaveShape shape = new WaterCaveShape(cave);
        int columns = 0;
        int overhangs = 0;
        for (int x = 8; x < 190; x++) {
            for (int z = -50; z < 50; z++) {
                boolean carved = false;
                boolean over = false;
                for (int y = SEA + 1; y <= shape.maxY() - 3; y++) {
                    if (!shape.inside(x, y, z)) {
                        continue;
                    }
                    carved = true;
                    for (int up = 1; up <= 3 && !over; up++) {
                        over = !shape.inside(x, y + up, z) && (shape.inside(x + 1, y + up, z) || shape.inside(x - 1, y + up, z)
                                || shape.inside(x, y + up, z + 1) || shape.inside(x, y + up, z - 1));
                    }
                }
                columns += carved ? 1 : 0;
                overhangs += over ? 1 : 0;
            }
        }
        assertTrue("overhangs " + overhangs + " of " + columns, overhangs * 4 > columns);
    }

    @Test
    public void pluggedCellsAreRock() {
        WaterCave plain = TestWaterCaves.winding(5L, 0.6f);
        int x = (int) plain.main().xs()[20];
        int z = (int) plain.main().zs()[20];
        assertTrue(new WaterCaveShape(plain).inside(x, SEA, z));
        WaterCave plugged = plain.plugged(new long[]{WaterCave.plug(x, SEA, z)});
        assertFalse(new WaterCaveShape(plugged).inside(x, SEA, z));
    }

    @Test
    public void skylightOpensAboveTheRoofOnly() {
        WaterCave plain = TestWaterCaves.winding(5L, 0.3f);
        float x = plain.main().xs()[20];
        float z = plain.main().zs()[20];
        WaterCave holed = TestWaterCaves.with(plain, List.of(new WaterCave.Hole(x, z, 2.5f, SEA + 30)));
        WaterCaveShape shape = new WaterCaveShape(holed);
        assertTrue(shape.maxY() >= SEA + 30);
        assertTrue(shape.inside((int) x, SEA + 25, (int) z));
        assertFalse(shape.inside((int) x, SEA + 40, (int) z));
        assertFalse(new WaterCaveShape(plain).inside((int) x, SEA + 25, (int) z));
    }

    @Test
    public void levelGrottosHoldTheSeaInEveryColumn() {
        WaterCaveShape shape = new WaterCaveShape(TestWaterCaves.forked(6L, 0.6f));
        for (int x = 0; x < 190; x += 3) {
            for (int z = -40; z < 70; z += 3) {
                if (shape.near(x, z)) {
                    assertEquals(SEA, shape.head(x, z));
                }
            }
        }
    }

    @Test
    public void forkedPassagesAreOneSpace() {
        WaterCave cave = TestWaterCaves.forked(6L, 0.6f);
        WaterCaveShape whole = new WaterCaveShape(cave);
        WaterCave.Arm side = cave.arms().get(1);
        for (int point = 0; point < side.xs().length; point++) {
            assertTrue("side station " + point, whole.inside(Math.round(side.xs()[point]), SEA, Math.round(side.zs()[point])));
        }
        assertFalse(new WaterCaveShape(TestWaterCaves.winding(6L, 0.6f)).inside(Math.round(side.xs()[13]), SEA, Math.round(side.zs()[13])));
    }

    @Test
    public void waterOfASinkingRiverOnlyFalls() {
        WaterCave cave = TestWaterCaves.sinking(8L, 0.6f, 9);
        WaterCaveShape shape = new WaterCaveShape(cave);
        WaterCaveShape scoped = shape.scoped(90, -12, 125, 12);
        int[] level = cave.main().level();
        int before = level[0];
        for (int x = 2; x < 154; x++) {
            int z = Math.round((float) (6D * Math.sin(x / 24D)));
            int head = shape.head(x, z);
            assertTrue("column " + x + " rises from " + before + " to " + head, head <= before + 1);
            assertTrue(head <= level[0] && head >= level[level.length - 1]);
            before = Math.min(before, head);
        }
        assertEquals(level[level.length - 1], before);
        for (int x = 90; x <= 125; x++) {
            for (int z = -12; z <= 12; z++) {
                if (shape.near(x, z)) {
                    assertEquals(x + "," + z, shape.head(x, z), scoped.head(x, z));
                }
            }
        }
    }

    @Test
    public void rangeHoldsEveryOpenBlock() {
        for (WaterCave cave : List.of(TestWaterCaves.forked(3L, 1f), TestWaterCaves.sinking(4L, 1f, 12))) {
            WaterCaveShape shape = new WaterCaveShape(cave);
            for (int x = -10; x < 200; x += 2) {
                for (int z = -40; z < 80; z += 2) {
                    int[] range = shape.range(x, z);
                    for (int y = shape.minY(); y <= shape.maxY(); y++) {
                        if (shape.inside(x, y, z)) {
                            assertTrue(x + "," + y + "," + z, range != null && y >= range[0] && y <= range[1]);
                        }
                    }
                }
            }
        }
    }

    @Test
    public void cavePoolsKeepClearOfTheDryWayOn() {
        WaterCave cave = TestWaterCaves.leadingOn(5L, 1f);
        int[] bounds = cave.bounds();
        WaterCaveShape shape = new WaterCaveShape(cave);
        WaterCaveSpace space = WaterCaveSpace.of(List.of(cave), bounds[0], bounds[1], Math.max(bounds[2] - bounds[0], bounds[3] - bounds[1]) + 1);
        int open = 0;
        for (int x = bounds[0]; x <= bounds[2]; x++) {
            for (int z = bounds[1]; z <= bounds[3]; z++) {
                int[] range = shape.tunnelRange(x, z);
                for (int y = shape.minY(); y <= shape.maxY(); y++) {
                    if (shape.inTunnel(x, y, z)) {
                        open++;
                        assertTrue(x + "," + y + "," + z, range != null && y >= range[0] && y <= range[1]);
                        assertTrue(space.contains(x, y - WaterCaveRasterizer.SHELL, z));
                        assertTrue(space.contains(x, y + WaterCaveRasterizer.SHELL, z));
                    }
                }
            }
        }
        assertTrue(open > 100);
    }

    @Test
    public void tunnelIsWalkableFromEndToEnd() {
        WaterCave cave = TestWaterCaves.leadingOn(5L, 0.6f);
        WaterCaveShape shape = new WaterCaveShape(cave);
        WaterCave.Tunnel way = cave.tunnel();
        int before = Math.round(way.floor()[0]);
        for (int segment = 0; segment < way.xs().length - 1; segment++) {
            for (int step = 0; step <= 20; step++) {
                float share = step / 20f;
                int x = Math.round(way.xs()[segment] + share * (way.xs()[segment + 1] - way.xs()[segment]));
                int z = Math.round(way.zs()[segment] + share * (way.zs()[segment + 1] - way.zs()[segment]));
                int floor = Integer.MAX_VALUE;
                int open = 0;
                for (int y = shape.minY(); y <= shape.maxY(); y++) {
                    if (shape.inTunnel(x, y, z)) {
                        floor = Math.min(floor, y);
                        open++;
                    }
                }
                assertTrue("headroom " + open + " at " + x + "," + z, open >= 3);
                assertTrue("step from " + before + " to " + floor, Math.abs(floor - before) <= 1);
                before = floor;
            }
        }
    }
}
