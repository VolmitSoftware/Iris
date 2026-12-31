package art.arcane.iris.generation.mantle;

import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class LooseRockTest {
    private static final int HEIGHT = 96;
    private static final int SURFACE = 80;
    private static final MatterCavern AIR = new MatterCavern(true, "", (byte) 0);
    private static final MatterCavern WATER = new MatterCavern(true, "", (byte) 1);

    @Test
    public void rockWithCaveOnEverySideIsOpened() {
        World world = new World().hollow(2, 20, 2, 13, 40, 13).rock(5, 28, 5, 7, 30, 8);

        world.sweep(0, 0);

        assertEquals(36, world.removed.size());
        assertTrue(world.isOpen(6, 29, 6));
    }

    @Test
    public void reusedColumnsReadAllRunsOfEachSweep() {
        for (int count : new int[]{12, 1, 0, 5}) {
            World world = new World().hollow(2, 20, 2, 13, 60, 13);
            for (int i = 0; i < count; i++) {
                int y = 22 + 3 * i;
                world.rock(5, y, 5, 5, y, 5);
            }
            world.sweep(0, 0);
            assertEquals(count, world.removed.size());
        }
    }

    @Test
    public void rockTouchingAnyWallStays() {
        assertKept(new World().hollow(2, 20, 2, 13, 40, 13).rock(5, 20, 5, 7, 30, 8));
        assertKept(new World().hollow(2, 20, 2, 13, 40, 13).rock(5, 30, 5, 7, 40, 8));
        assertKept(new World().hollow(2, 20, 2, 13, 40, 13).rock(5, 28, 5, 7, 30, 13));
        assertKept(new World().hollow(2, 20, 2, 13, 40, 13).rock(5, 28, 5, 6, 30, 6).rock(7, 30, 6, 7, 40, 6));
    }

    @Test
    public void rockTouchingOnlyAtAnEdgeIsLoose() {
        World world = new World().hollow(2, 20, 2, 13, 40, 13).rock(5, 20, 5, 6, 24, 6).rock(7, 25, 6, 8, 26, 7);

        world.sweep(0, 0);

        assertEquals("only the piece that shares no face with the pillar goes", 8, world.removed.size());
    }

    @Test
    public void rockAcrossAChunkBorderIsOpenedFromBothSides() {
        World world = new World().hollow(2, 20, 2, 30, 40, 30).rock(10, 28, 11, 22, 31, 19);

        world.sweep(0, 0);
        assertEquals(6 * 4 * 5, world.removed.size());
        world.sweep(1, 0);
        world.sweep(0, 1);
        world.sweep(1, 1);

        assertEquals(13 * 4 * 9, world.removed.size());
    }

    @Test
    public void rockWiderThanAChunkStaysWhole() {
        World widest = new World().hollow(2, 20, 2, 30, 40, 30).rock(8, 28, 5, 23, 30, 8);
        widest.sweep(0, 0);
        widest.sweep(1, 0);
        assertEquals(16 * 3 * 4, widest.removed.size());

        World wider = new World().hollow(2, 20, 2, 30, 40, 30).rock(8, 28, 5, 24, 30, 8);
        wider.sweep(0, 0);
        wider.sweep(1, 0);
        assertTrue(wider.removed.isEmpty());
    }

    @Test
    public void rockTheSkyOrWaterReachesStays() {
        World surface = new World().hollow(2, 60, 2, 13, SURFACE, 13).rock(5, 70, 5, 7, SURFACE, 7);
        assertKept(surface);
        World bank = new World().hollow(2, 60, 2, 13, SURFACE, 13).rock(5, 70, 5, 7, 74, 7);
        bank.tops.put(World.column(8, 6), 72);
        assertKept(bank);
    }

    @Test
    public void rockAnAuthoredRoomOwnsStays() {
        World world = new World().hollow(2, 20, 2, 13, 40, 13).rock(5, 28, 5, 7, 30, 8);
        world.owned.add(World.cell(6, 29, 6));

        assertKept(world);
    }

    @Test
    public void openedRockBelongsToTheCaveUnderIt() {
        MatterCavern ice = new MatterCavern(true, "carving/ice", (byte) 0);
        MatterCavern moss = new MatterCavern(true, "carving/moss", (byte) 0);
        World world = new World().fill(2, 20, 2, 13, 29, 13, ice).fill(2, 30, 2, 13, 40, 13, moss).rock(5, 28, 5, 7, 31, 7);

        world.sweep(0, 0);

        assertEquals(ice, world.at(6, 28, 6));
        assertEquals(ice, world.at(6, 31, 6));
    }

    @Test
    public void rockInAPoolStays() {
        for (byte fluid : new byte[]{1, 2, NamedCaveFluid.WATER}) {
            MatterCavern pool = new MatterCavern(true, "", fluid);
            assertKept(new World().hollow(2, 20, 2, 13, 40, 13).fill(2, 20, 2, 13, 28, 13, pool).rock(5, 28, 5, 7, 31, 7));
            assertKept(new World().hollow(2, 20, 2, 13, 40, 13).fill(2, 20, 2, 13, 27, 13, pool).rock(5, 28, 5, 7, 31, 7));
        }
    }

    @Test
    public void everyChunkOrderLeavesTheSameCave() {
        for (int seed = 0; seed < 12; seed++) {
            World first = World.noise(seed);
            World second = World.noise(seed);
            for (int chunk = 0; chunk < 9; chunk++) {
                first.sweep(chunk % 3, chunk / 3);
            }
            for (int chunk : new int[]{4, 8, 0, 5, 3, 7, 1, 6, 2}) {
                second.sweep(chunk % 3, chunk / 3);
            }

            assertTrue("noise caves leave loose rock", first.removed.size() > 20);
            assertEquals(first.removed, second.removed);
            assertEquals(first.cells, second.cells);
        }
    }

    private static void assertKept(World world) {
        world.sweep(0, 0);
        assertTrue(world.removed.isEmpty());
    }

    private static final class World implements LooseRock.Terrain {
        private final Map<Integer, MatterCavern> cells = new HashMap<>();
        private final Map<Integer, Integer> tops = new HashMap<>();
        private final Set<Integer> owned = new HashSet<>();
        private final Set<Integer> removed = new HashSet<>();

        private static World noise(int seed) {
            World world = new World();
            Random random = new Random(seed);
            for (int x = -16; x < 64; x++) {
                for (int z = -16; z < 64; z++) {
                    for (int y = 20; y < 50; y++) {
                        if (random.nextInt(100) < 72) {
                            world.cells.put(cell(x, y, z), random.nextInt(400) == 0 ? WATER : AIR);
                        }
                    }
                }
            }
            return world;
        }

        private static int column(int x, int z) {
            return (x + 64) * 256 + z + 64;
        }

        private static int cell(int x, int y, int z) {
            return y << 16 | column(x, z);
        }

        private World hollow(int x0, int y0, int z0, int x1, int y1, int z1) {
            return fill(x0, y0, z0, x1, y1, z1, AIR);
        }

        private World rock(int x0, int y0, int z0, int x1, int y1, int z1) {
            return fill(x0, y0, z0, x1, y1, z1, null);
        }

        private World fill(int x0, int y0, int z0, int x1, int y1, int z1, MatterCavern value) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    for (int y = y0; y <= y1; y++) {
                        if (value == null) {
                            cells.remove(cell(x, y, z));
                        } else {
                            cells.put(cell(x, y, z), value);
                        }
                    }
                }
            }
            return this;
        }

        private MatterCavern at(int x, int y, int z) {
            return cells.get(cell(x, y, z));
        }

        private void sweep(int chunkX, int chunkZ) {
            new LooseRock(HEIGHT, chunkX << 4, chunkZ << 4, this).sweep((int x, int y, int z, MatterCavern cavern) -> {
                assertTrue("a sweep writes only its own chunk", x >> 4 == chunkX && z >> 4 == chunkZ);
                removed.add(cell(x, y, z));
                cells.put(cell(x, y, z), cavern);
            });
        }

        private boolean isOpen(int x, int y, int z) {
            return at(x, y, z) != null;
        }

        @Override
        public int top(int x, int z) {
            return tops.getOrDefault(column(x, z), SURFACE);
        }

        @Override
        public MatterCavern cavern(int x, int y, int z) {
            return at(x, y, z);
        }

        @Override
        public int carvedFrom(int x, int y, int z) {
            int found = y;
            while (found < HEIGHT && at(x, found, z) == null) {
                found++;
            }
            return found;
        }

        @Override
        public int rockFrom(int x, int y, int z) {
            int found = y;
            while (found < HEIGHT && at(x, found, z) != null) {
                found++;
            }
            return found;
        }

        @Override
        public boolean owned(int x, int y, int z) {
            return owned.contains(cell(x, y, z));
        }
    }
}
