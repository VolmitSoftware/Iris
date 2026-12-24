package art.arcane.iris.generation.hydrology.underground;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static art.arcane.iris.testsupport.TestWaterCaves.FLOOR;
import static art.arcane.iris.testsupport.TestWaterCaves.HALF_WIDTH;
import static art.arcane.iris.testsupport.TestWaterCaves.cave;
import static art.arcane.iris.testsupport.TestWaterCaves.straight;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class WaterCaveCorridorTest {
    private static final int LEVEL = 60;
    /** Top of the noise over the water: level + 1 + 1.5. */
    private static final int CLEAR_ABOVE = LEVEL + 3;

    /** A straight passage along X at z = 8, one station every 4 blocks. */
    private static WaterCave passage(long id, int fromX, int stations, float roughness, int... levels) {
        return cave(id, roughness, straight(fromX, 8f, stations, levels));
    }

    private final Map<List<WaterCave>, Map<Long, WaterCaveCorridor>> corridors = new IdentityHashMap<>();

    private double at(List<WaterCave> caves, int x, int y, int z) {
        long chunk = (long) (x >> 4) << 32 | (z >> 4) & 0xffffffffL;
        return corridors.computeIfAbsent(caves, key -> new HashMap<>())
                .computeIfAbsent(chunk, key -> WaterCaveCorridor.of(caves, x >> 4, z >> 4)).openness(x & 15, y, z & 15);
    }

    @Test
    public void staysClosedInsideBesideAndBelowTheWater() {
        List<WaterCave> caves = List.of(passage(1L, -40, 24, 0f, LEVEL));
        double wall = HALF_WIDTH + 0.5D * WaterCaveShape.warp(0D);
        int underside = LEVEL - (int) FLOOR;
        for (int x = 0; x < 16; x++) {
            for (int y = underside; y <= LEVEL + 1; y++) {
                assertEquals("in the water", 0D, at(caves, x, y, 8), 0D);
                assertEquals("three blocks beside the wall", 0D, at(caves, x, y, 8 + (int) Math.floor(wall + 3D)), 0D);
                assertEquals("three blocks beside the other wall", 0D, at(caves, x, y, 8 - (int) Math.floor(wall + 3D)), 0D);
            }
            assertEquals("three blocks below the floor", 0D, at(caves, x, underside - 3, 8), 0D);
        }
    }

    @Test
    public void easesOpenOverEightBlocksBesideAndBelow() {
        List<WaterCave> caves = List.of(passage(1L, -40, 24, 0f, LEVEL));
        int underside = LEVEL - (int) FLOOR;
        double last = 0D;
        for (int below = 4; below <= 11; below++) {
            double share = (below - 3D) / 8D;
            double open = at(caves, 5, underside - below, 8);
            assertEquals(share * share * (3D - 2D * share), open, 1.0E-6D);
            assertTrue(open > last);
            last = open;
        }
        assertEquals(1D, last, 0D);
        last = -1D;
        for (int z = 8; z <= 30; z++) {
            double open = at(caves, 5, LEVEL - 2, z);
            assertTrue("closes again " + z, open >= last);
            last = open;
        }
        assertEquals(1D, last, 0D);
        assertEquals(1D, at(caves, 5, underside - 30, 8), 0D);
    }

    @Test
    public void leavesTheSpaceOverTheWaterOpen() {
        List<WaterCave> caves = List.of(passage(1L, -40, 24, 1f, LEVEL));
        boolean raised = false;
        for (int x = 0; x < 16; x++) {
            for (int z = -16; z < 32; z++) {
                for (int y = CLEAR_ABOVE; y < CLEAR_ABOVE + 30; y++) {
                    assertEquals(1D, at(caves, x, y, z), 0D);
                }
                raised |= at(caves, x, LEVEL + 2, z) < 1D;
            }
        }
        assertTrue("the rock over the water is level", raised);
    }

    @Test
    public void roughWallsAndFloorsKeepMoreRock() {
        List<WaterCave> smooth = List.of(passage(1L, -40, 24, 0f, LEVEL));
        List<WaterCave> rough = List.of(passage(1L, -40, 24, 1f, LEVEL));
        int underside = (int) Math.floor(LEVEL - FLOOR * 1.6D);
        double wall = HALF_WIDTH * 1.9D + 0.5D * WaterCaveShape.warp(1D);
        assertEquals(0D, at(rough, 5, underside - 2, 8), 0D);
        assertTrue(at(smooth, 5, underside - 2, 8) > 0D);
        assertEquals(0D, at(rough, 5, LEVEL, 8 + (int) Math.floor(wall + 3D)), 0D);
        assertEquals(1D, at(rough, 5, LEVEL, 8 + (int) Math.ceil(wall + 11D)), 0D);
    }

    @Test
    public void fallKeepsRockUpToItsUpperLevel() {
        int lower = LEVEL - 12;
        // The water drops at x = 8, between the stations at 4 and 8.
        List<WaterCave> caves = List.of(passage(1L, -12, 16, 0f, LEVEL, LEVEL, LEVEL, LEVEL, LEVEL, lower));
        for (int y = lower + 3; y <= LEVEL + 1; y++) {
            for (int x = 8; x <= 12; x++) {
                assertEquals("beside the fall at " + x + ", " + y, 0D, at(caves, x, y, 8 + 9), 0D);
            }
        }
        assertEquals("over the lower water", 1D, at(caves, 40, lower + 3, 8), 0D);
        assertEquals(0D, at(caves, 40, lower + 1, 8), 0D);
        assertEquals("over the upper water", 1D, at(caves, 0, CLEAR_ABOVE, 8), 0D);
    }

    @Test
    public void neighbouringChunksContinueOneAnother() {
        WaterCave.Arm along = straight(-30, 14.3f, 20, LEVEL);
        WaterCave.Arm across = new WaterCave.Arm(0, new float[]{3.2f, 14.9f, 25.1f}, new float[]{-6.4f, 9.7f, 33.6f},
                new int[]{LEVEL, LEVEL, LEVEL - 9}, new float[]{LEVEL, LEVEL + 1.5f, LEVEL - 9}, new float[]{4f, 9f, 3.5f},
                new float[]{5f, 9f, 4f}, new float[]{4f, 8f, 3f});
        List<WaterCave> caves = List.of(cave(7L, 0.6f, along, across));
        // Openness changes by at most 1.5 / 8 per block of distance, a little more where the walls widen. A seam would be a larger step.
        double steepest = 1.4D * 1.5D / 8D;
        for (int z = -40; z < 56; z++) {
            for (int y = 30; y <= LEVEL - 9; y++) {
                for (int border = -16; border <= 32; border += 16) {
                    assertEquals(at(caves, border - 1, y, z), at(caves, border, y, z), steepest);
                    assertEquals(at(caves, z, y, border - 1), at(caves, z, y, border), steepest);
                }
            }
        }
    }

    @Test
    public void everyChunkInReachSeesTheCave() {
        WaterCave cave = cave(7L, 0.6f, straight(3, 14.3f, 5, LEVEL, LEVEL, LEVEL, LEVEL - 9));
        int[] bounds = cave.bounds();
        int reach = WaterCaveCorridor.REACH;
        for (int chunkX = -4; chunkX <= 5; chunkX++) {
            for (int chunkZ = -4; chunkZ <= 5; chunkZ++) {
                boolean near = cave.touches((chunkX << 4) - reach, (chunkZ << 4) - reach, (chunkX << 4) + 15 + reach, (chunkZ << 4) + 15 + reach);
                WaterCaveCorridor corridor = WaterCaveCorridor.of(List.of(cave), chunkX, chunkZ);
                assertTrue("chunk " + chunkX + ", " + chunkZ + " closes rock outside " + Arrays.toString(bounds), near || corridor.empty());
            }
        }
    }

    @Test
    public void orderOfTheCavesDoesNotMatter() {
        List<WaterCave> caves = new ArrayList<>(List.of(
                passage(1L, -40, 24, 0.3f, LEVEL),
                cave(2L, 0.8f, straight(-20, 20f, 16, LEVEL + 6, LEVEL + 6, LEVEL + 1), straight(-8, 1f, 8, LEVEL - 14)),
                cave(3L, 0f, straight(-60, 5f, 30, LEVEL - 20))));
        float[] expected = field(caves);
        Random random = new Random(11L);
        for (int round = 0; round < 4; round++) {
            Collections.shuffle(caves, random);
            assertTrue(Arrays.equals(expected, field(caves)));
        }
    }

    private static float[] field(List<WaterCave> caves) {
        WaterCaveCorridor corridor = WaterCaveCorridor.of(caves, 0, 0);
        float[] field = new float[100 << 8];
        for (int y = 0; y < 100; y++) {
            for (int column = 0; column < 256; column++) {
                field[(y << 8) | column] = (float) corridor.openness(column >> 4, y, column & 15);
            }
        }
        return field;
    }

    /** A cave whose water is far away and whose dry tunnel runs along z = 8. */
    private static WaterCave tunnelled(WaterCave.Tunnel tunnel) {
        return new WaterCave(1L, WaterCave.Kind.SINKING_RIVER, 5L, "river", "", 0.5f, List.of(straight(200, 8f, 6, LEVEL)),
                List.of(new WaterCave.Hole(8f, 8f, 3f, 90)), tunnel, new long[0]);
    }

    @Test
    public void roofHolesDoNotCount() {
        assertTrue(WaterCaveCorridor.of(List.of(tunnelled(null)), 0, 0).empty());
    }

    @Test
    public void dryTunnelKeepsTheRockItRunsOn() {
        WaterCave cave = tunnelled(new WaterCave.Tunnel(new float[]{-20f, 10f, 40f, 43f}, new float[]{8f, 8f, 8f, 8f}, new float[]{40f, 40f, 25f, 25f}, 2.4f, 4f));
        List<WaterCave> caves = List.of(cave);
        WaterCaveShape shape = new WaterCaveShape(cave);
        for (int x = -16; x <= 40; x++) {
            for (int z = 0; z <= 16; z++) {
                int floor = 0;
                for (int y = 20; y < 50 && floor == 0; y++) {
                    floor = shape.inTunnel(x, y, z) ? y : 0;
                }
                for (int below = 1; floor > 0 && below <= 2; below++) {
                    assertEquals(below + " under the floor at " + x + ", " + z, 0D, at(caves, x, floor - below, z), 0D);
                }
                for (int y = 41; y < 50; y++) {
                    assertEquals("over the floor", 1D, at(caves, x, y, z), 0D);
                }
            }
        }
        assertEquals("beside the tunnel", 1D, at(caves, 0, 40, 12), 0D);
        assertEquals("four blocks below it", 1D, at(caves, 0, 36, 8), 0D);
        assertEquals("beside the rock it runs on", 1D, at(caves, 0, 39, 14), 0D);
    }

    @Test
    public void cavesAtTheEndOfADryTunnelStayAsTheyAre() {
        List<WaterCave> caves = List.of(tunnelled(new WaterCave.Tunnel(new float[]{-20f, 10f, 13f}, new float[]{8f, 8f, 8f}, new float[]{40f, 40f, 40f}, 2f, 4f)));
        for (int y = 25; y < 50; y++) {
            for (int z = 0; z < 16; z++) {
                assertEquals(1D, at(caves, 15, y, z), 0D);
            }
        }
    }

    @Test
    public void emptyWithoutWaterCavesInReach() {
        assertSame(WaterCaveCorridor.NONE, WaterCaveCorridor.of(List.of(), 0, 0));
        assertSame(WaterCaveCorridor.NONE, WaterCaveCorridor.of(List.of(passage(1L, 200, 6, 1f, LEVEL)), 0, 0));
        assertTrue(WaterCaveCorridor.NONE.empty());
        assertFalse(WaterCaveCorridor.NONE.closesAt(LEVEL));
        assertEquals(1D, WaterCaveCorridor.NONE.openness(3, LEVEL, 3), 0D);
        WaterCaveCorridor corridor = WaterCaveCorridor.of(List.of(passage(1L, -40, 24, 1f, LEVEL)), 0, 0);
        assertFalse(corridor.empty());
        for (int y = -5; y < 200; y++) {
            for (int column = 0; column < 256; column++) {
                assertTrue(corridor.closesAt(y) || corridor.openness(column >> 4, y, column & 15) == 1D);
            }
        }
    }

    @Test
    public void corridorAtTheBottomOfTheWorldStaysInIt() {
        List<WaterCave> caves = List.of(passage(1L, -40, 24, 1f, 6));
        assertEquals(0D, at(caves, 5, 0, 8), 0D);
        assertEquals(1D, at(caves, 5, -1, 8), 0D);
    }
}
