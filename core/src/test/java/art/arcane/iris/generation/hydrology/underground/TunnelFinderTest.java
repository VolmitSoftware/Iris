package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CavePassages;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TunnelFinderTest {
    private static final int SEA = TestWaterCaves.SEA;
    private static final int WORLD = 384;

    /** A passage five blocks wide and high that runs along z at {@code x}. */
    private static CavePassages gallery(int x, int floor) {
        return (chunkX, chunkZ, surface, opened) -> {
            for (int lx = 0; lx < 16; lx++) {
                if (Math.abs((chunkX << 4) + lx - x) > 2) {
                    continue;
                }
                for (int lz = 0; lz < 16; lz++) {
                    for (int y = floor; y < floor + 5; y++) {
                        opened.open(lx, y, lz);
                    }
                }
            }
        };
    }

    private static TunnelFinder finder(CavePassages passages, float ground) {
        DemGrid dem = new DemGrid(-512, -512, 8, 192, 192);
        Arrays.fill(dem.values(), ground);
        return new TunnelFinder(passages, new RockCover(dem, List.of(), List.of(), 0L), WORLD);
    }

    /** The winding cave with a landing at its end. */
    private static WaterCave landing() {
        WaterCave cave = TestWaterCaves.winding(5L, 0.6f);
        WaterCave.Arm arm = cave.main();
        float[] centre = arm.centre().clone();
        for (int point = 46; point <= arm.last(); point++) {
            centre[point] += 1.5f * (point - 45);
        }
        WaterCave.Arm dry = new WaterCave.Arm(arm.mouth(), arm.xs(), arm.zs(), arm.level(), centre, arm.halfWidth(), arm.roof(), arm.floor());
        return new WaterCave(cave.id(), cave.kind(), 0L, cave.fluid(), "", cave.roughness(), List.of(dry), List.of(), null, new long[0]);
    }

    @Test
    public void tunnelRunsFromTheLandingIntoThePassage() {
        WaterCave cave = landing();
        for (int floor : new int[]{SEA - 8, SEA + 3, SEA + 12}) {
            WaterCave.Tunnel tunnel = finder(gallery(240, floor), SEA + 90f).find(cave, List.of(cave), 1);
            assertNotNull("floor " + floor, tunnel);
            assertEquals(cave.main().xs()[cave.main().last()], tunnel.xs()[0], 0f);
            int last = tunnel.xs().length - 1;
            assertEquals(floor, tunnel.floor()[last], 0f);
            assertTrue("ends at " + tunnel.xs()[last], Math.abs(tunnel.xs()[last] - 240f) <= 5f);
            for (int point = 1; point <= last; point++) {
                double run = Math.hypot(tunnel.xs()[point] - tunnel.xs()[point - 1], tunnel.zs()[point] - tunnel.zs()[point - 1]);
                assertTrue("too steep", Math.abs(tunnel.floor()[point] - tunnel.floor()[point - 1]) <= 0.7D * run);
            }
            new CutCaves(List.of(cave.leadingOn(tunnel)), WaterCaveRasterizer.Exclusion.NOWHERE).assertWalled();
        }
    }

    @Test
    public void tunnelMayPassBesideItsOwnHallAboveTheWater() {
        WaterCave cave = landing();
        for (int point = 40; point <= 47; point++) {
            cave.main().halfWidth()[point] = 17f;
        }
        WaterCave.Tunnel tunnel = finder(gallery(240, SEA + 3), SEA + 90f).find(cave, List.of(cave), 1);
        assertNotNull(tunnel);
        new CutCaves(List.of(cave.leadingOn(tunnel)), WaterCaveRasterizer.Exclusion.NOWHERE).assertWalled();
    }

    /** A straight cave along x with a landing at its end, so that everything behind the landing is water. */
    private static WaterCave landingPastALake() {
        WaterCave.Arm arm = TestWaterCaves.straight(5L, 100f, 0f, SEA).main();
        float[] centre = arm.centre().clone();
        centre[arm.last()] = SEA + 5f;
        float[] half = arm.halfWidth().clone();
        half[arm.last() - 1] = 14f;
        WaterCave.Arm dry = new WaterCave.Arm(0, arm.xs(), arm.zs(), arm.level(), centre, half, arm.roof(), arm.floor());
        return new WaterCave(5L, WaterCave.Kind.SINKING_RIVER, 7L, "lava", "", 0f, List.of(dry), List.of(), null, new long[0]);
    }

    @Test
    public void tunnelDoesNotStartAcrossTheLake() {
        WaterCave cave = landingPastALake();
        float landing = cave.main().xs()[cave.main().last()];
        assertNotNull("away from the lake", finder(gallery((int) landing + 35, SEA + 3), SEA + 90f).find(cave, List.of(cave), 1));
        WaterCaveShape shape = new WaterCaveShape(cave);
        WaterCave.Tunnel back = finder(gallery((int) landing - 45, SEA + 3), SEA + 90f).find(cave, List.of(cave), 1);
        for (int point = 1; back != null && point < back.xs().length; point++) {
            int x = (int) Math.floor(back.xs()[point]);
            int z = (int) Math.floor(back.zs()[point]);
            assertFalse("over the lake at " + x + ", " + z, shape.inside(x, SEA, z) && shape.head(x, z) == SEA);
        }
    }

    @Test
    public void landingWithoutPassagesLeadsNowhere() {
        WaterCave cave = landing();
        assertNull(finder(CavePassages.NONE, SEA + 90f).find(cave, List.of(cave), 1));
        assertNull("too far", finder(gallery(320, SEA), SEA + 90f).find(cave, List.of(cave), 1));
        assertNull("too deep", finder(gallery(240, SEA - 70), SEA + 90f).find(cave, List.of(cave), 1));
    }

    @Test
    public void tunnelPassesBySmallPockets() {
        WaterCave cave = landing();
        int endZ = Math.round(cave.main().zs()[cave.main().last()]);
        CavePassages pocket = (chunkX, chunkZ, surface, opened) -> gallery(222, SEA + 3).open(chunkX, chunkZ, surface, (lx, y, lz) -> {
            if (Math.abs((chunkZ << 4) + lz - endZ) <= 5) {
                opened.open(lx, y, lz);
            }
        });
        assertNull("only a pocket", finder(pocket, SEA + 90f).find(cave, List.of(cave), 1));
        CavePassages both = (chunkX, chunkZ, surface, opened) -> {
            pocket.open(chunkX, chunkZ, surface, opened);
            gallery(240, SEA + 3).open(chunkX, chunkZ, surface, opened);
        };
        WaterCave.Tunnel tunnel = finder(both, SEA + 90f).find(cave, List.of(cave), 1);
        assertNotNull(tunnel);
        assertEquals("ends in the gallery", 240f, tunnel.xs()[tunnel.xs().length - 1], 5f);
    }

    @Test
    public void passageClosedAroundWaterIsAPocket() {
        WaterCave cave = landing();
        float endZ = cave.main().zs()[cave.main().last()];
        TunnelFinder finder = finder(gallery(240, SEA - 8), SEA + 90f);
        WaterCave north = TestWaterCaves.straight(9L, 210f, endZ - 22f, SEA);
        WaterCave south = TestWaterCaves.straight(10L, 210f, endZ + 22f, SEA);
        assertNotNull("open to the south", finder.find(cave, List.of(cave, north), 1));
        assertNull("closed on both sides", finder.find(cave, List.of(cave, north, south), 1));
    }

    /** A chamber from x = 232 whose only way on is a shaft near its far end, down to a gallery too deep for a tunnel. */
    private static CavePassages chamber(int endZ, int shaft) {
        return (chunkX, chunkZ, surface, opened) -> {
            for (int column = 0; column < 256; column++) {
                int x = (chunkX << 4) + (column >> 4);
                int away = Math.abs((chunkZ << 4) + (column & 15) - endZ);
                for (int y = SEA - 28; y < SEA + 8; y++) {
                    boolean room = x >= 232 && x <= shaft + 3 && away <= 3 && y >= SEA + 3;
                    boolean down = (x == shaft || x == shaft + 1) && away <= 1;
                    boolean below = Math.abs(x - shaft) <= 2 && away <= 30 && y < SEA - 23;
                    if (room || down || below) {
                        opened.open(column >> 4, y, column & 15);
                    }
                }
            }
        };
    }

    @Test
    public void tunnelDoesNotCloseThePassageItReaches() {
        WaterCave cave = landing();
        int endZ = Math.round(cave.main().zs()[cave.main().last()]);
        assertNotNull("shaft past the end", finder(chamber(endZ, 250), SEA + 90f).find(cave, List.of(cave), 1));
        assertNull("shaft under the end", finder(chamber(endZ, 235), SEA + 90f).find(cave, List.of(cave), 1));
    }

    @Test
    public void tunnelStopsAtTheLowestHeight() {
        WaterCave cave = landing();
        TunnelFinder finder = finder(gallery(240, SEA - 8), SEA + 90f);
        assertNotNull(finder.find(cave, List.of(cave), SEA - 8));
        assertNull(finder.find(cave, List.of(cave), SEA - 7));
    }

    @Test
    public void tunnelNeedsRockOverIt() {
        WaterCave cave = landing();
        assertNull(finder(gallery(240, SEA + 3), SEA + 6f).find(cave, List.of(cave), 1));
    }

    @Test
    public void tunnelKeepsClearOfOtherWater() {
        WaterCave cave = landing();
        WaterCave between = TestWaterCaves.straight(9L, 190f, 90f, SEA);
        WaterCave.Tunnel open = finder(gallery(240, SEA + 3), SEA + 90f).find(cave, List.of(cave), 1);
        assertEquals(open, finder(gallery(240, SEA + 3), SEA + 90f).find(cave, List.of(cave, between), 1));
        float endZ = cave.main().zs()[cave.main().last()];
        WaterCave across = wall(endZ);
        assertNull(finder(gallery(240, SEA + 3), SEA + 90f).find(cave, List.of(cave, across), 1));
    }

    private static WaterCave wall(float z) {
        int points = 61;
        float[] xs = new float[points];
        float[] zs = new float[points];
        int[] level = new int[points];
        float[] centre = new float[points];
        float[] half = new float[points];
        float[] high = new float[points];
        Arrays.fill(xs, 222f);
        Arrays.fill(level, SEA);
        Arrays.fill(centre, SEA);
        Arrays.fill(half, 3f);
        Arrays.fill(high, 12f);
        for (int point = 0; point < points; point++) {
            zs[point] = z - 90f + 3f * point;
        }
        WaterCave.Arm arm = new WaterCave.Arm(0, xs, zs, level, centre, half, high, high);
        return new WaterCave(10L, WaterCave.Kind.GROTTO, 0L, "water", "", 0f, List.of(arm), List.of(), null, new long[0]);
    }
}
