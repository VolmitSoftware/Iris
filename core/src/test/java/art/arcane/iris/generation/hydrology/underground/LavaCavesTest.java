package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class LavaCavesTest {
    private static final int BOTTOM = -256;
    private static final int CHUNKS = 27;
    private static final long SEED = 77L;
    private static final Set<HydrologyCaveAction> LAVA = Set.of(HydrologyCaveAction.POOL_SOURCE, HydrologyCaveAction.POOL_FALL, HydrologyCaveAction.POOL_LIP);
    private static final Set<HydrologyCaveAction> SOLID = Set.of(HydrologyCaveAction.POOL_LINING, HydrologyCaveAction.POOL_CRUST, HydrologyCaveAction.SEAL_GUARD);

    /** Rooms with an uneven floor that lies higher towards the walls, and drains here and there. */
    private static class Rooms implements DeepCarving {
        boolean takesLava = true;
        boolean structures;

        CaveVoxel voxel(int x, int y, int z) {
            double room = CaveNoise.at(11L, x, z, 41D);
            double floor = 34D - 26D * room + 5D * CaveNoise.at(12L, x, z, 9D);
            double roof = 46D + 30D * room + 4D * CaveNoise.at(13L, x, z, 11D);
            boolean open = y > floor && y < roof || CaveNoise.at(14L, x, z, 15D) > 0.86D && y < 40 && y > 3;
            return !open ? CaveVoxel.SOLID : y <= 8 ? CaveVoxel.FOREIGN : CaveVoxel.AIR;
        }

        @Override
        public byte[] chunk(int chunkX, int chunkZ, int height) {
            byte[] marks = new byte[256 * height];
            for (int index = 0; index < marks.length; index++) {
                marks[index] = (byte) voxel((chunkX << 4) + (index & 15), index >> 8, (chunkZ << 4) + (index >> 4 & 15)).ordinal();
            }
            return marks;
        }

        @Override
        public boolean takesLava(int x, int y, int z) {
            return takesLava;
        }

        @Override
        public boolean structureBelow(int chunkX, int chunkZ, int y) {
            return structures;
        }
    }

    /** Keeps the chunks of the rooms, which the squares of a place read again where they overlap. */
    private static final class KeptRooms extends Rooms {
        private final Map<List<Integer>, byte[]> kept = new HashMap<>();

        @Override
        public byte[] chunk(int chunkX, int chunkZ, int height) {
            return kept.computeIfAbsent(List.of(chunkX, chunkZ, height), key -> super.chunk(chunkX, chunkZ, height));
        }
    }

    /** Rock without a cave, so every square of a place is searched. Keeps the order in which the chunks are read. */
    private static final class Rock implements DeepCarving {
        private final List<List<Integer>> read = new ArrayList<>();
        private byte[] marks = new byte[0];

        @Override
        public byte[] chunk(int chunkX, int chunkZ, int height) {
            read.add(List.of(chunkX, chunkZ));
            if (marks.length != 256 * height) {
                marks = new byte[256 * height];
            }
            return marks;
        }

        @Override
        public boolean takesLava(int x, int y, int z) {
            return true;
        }

        @Override
        public boolean structureBelow(int chunkX, int chunkZ, int y) {
            return false;
        }
    }

    /** @param corners first chunks of the squares in the order they are searched, as x and z in turn */
    private record Squares(long id, boolean flooded, int chunks, int[] corners) {
        static Squares of(LavaCavePlanner planner, int spacing, int cellX, int cellZ) {
            long id = CellHash.mix(SEED, 0x4c53495445L, cellX, cellZ);
            boolean flooded = planner.floods(id);
            int chunks = flooded ? 8 : 6;
            long corner = CellHash.mix(id, 0x4c434f524e4552L, 0, 0);
            int room = spacing - chunks + 1;
            int apart = Math.min(chunks, room / 2);
            int x = (int) ((corner >>> 40) % room);
            int z = (int) ((corner >>> 8 & 0xffffffL) % room);
            int firstX = cellX * spacing;
            int firstZ = cellZ * spacing;
            return new Squares(id, flooded, chunks, new int[]{firstX + x, firstZ + z, firstX + (x + apart) % room, firstZ + z,
                    firstX + x, firstZ + (z + apart) % room});
        }

        boolean hold(int x, int z) {
            for (int square = 0; square < corners.length; square += 2) {
                if (x >= corners[square] && x < corners[square] + chunks && z >= corners[square + 1] && z < corners[square + 1] + chunks) {
                    return true;
                }
            }
            return false;
        }

        List<List<Integer>> inOrder() {
            List<List<Integer>> order = new ArrayList<>();
            for (int square = 0; square < corners.length; square += 2) {
                for (int z = 0; z < chunks; z++) {
                    for (int x = 0; x < chunks; x++) {
                        order.add(List.of(corners[square] + x, corners[square + 1] + z));
                    }
                }
            }
            return order;
        }

        LavaCave best(LavaCavePlanner planner) {
            LavaCave best = LavaCave.DRY;
            for (int square = 0; square < corners.length && (flooded || best == LavaCave.DRY); square += 2) {
                LavaCave cave = planner.plan(id, corners[square], corners[square + 1], chunks);
                if (cave.surface() > best.surface()) {
                    best = cave;
                }
            }
            return best;
        }
    }

    private static HydrologySettings.LavaCaves config() {
        return config(144, 0.2D);
    }

    private static HydrologySettings.LavaCaves config(int spacing, double floodChance) {
        IrisHydrology config = new IrisHydrology().setEnabled(true);
        config.getUnderground().getLavaCaves().setSpacing(spacing).setFloodChance(floodChance).setArea(new KList<>(60, 1500)).setStreams(new KList<>(2, 3)).setFalls(new KList<>(2, 3));
        return HydrologySettings.compile(config, 5L, 63, 0, 384).underground().lavaCaves();
    }

    private static RecordedCells written(DeepCarving carving, List<int[]> order) {
        RecordedCells cells = new RecordedCells();
        LavaCaves caves = new LavaCaves(config(), carving, CaveBlocks.NONE, 77L, BOTTOM);
        for (int[] chunk : order) {
            caves.at(chunk[0], chunk[1]).write(chunk[0], chunk[1], cells.writer);
        }
        return cells;
    }

    private static List<int[]> chunks() {
        List<int[]> chunks = new ArrayList<>();
        for (int z = 0; z < CHUNKS; z++) {
            for (int x = 0; x < CHUNKS; x++) {
                chunks.add(new int[]{x, z});
            }
        }
        return chunks;
    }

    @Test
    public void negativeRegionLookAheadMatchesOrdinaryPlanningAndReusesSites() {
        LavaCaves planned = new LavaCaves(config(), new Rooms(), CaveBlocks.NONE, 77L, BOTTOM);
        List<Runnable> pending = new ArrayList<>();
        planned.prepare(-9, -9, 8, 8, pending::add);
        assertEquals(4, pending.size());
        Collections.reverse(pending);
        pending.forEach(Runnable::run);
        pending.clear();
        planned.prepare(-9, -9, 8, 8, pending::add);
        assertTrue(pending.isEmpty());
        List<int[]> order = new ArrayList<>();
        RecordedCells cells = new RecordedCells();
        for (int z = -9; z < 9; z++) {
            for (int x = -9; x < 9; x++) {
                order.add(new int[]{x, z});
                planned.at(x, z).write(x, z, cells.writer);
            }
        }
        assertEquals(written(new Rooms(), order).cells, cells.cells);
    }

    @Test
    public void aPlaceIsPlannedInOrderAndOnlyForChunksOfItsThreeSquares() {
        for (int spacing : new int[]{8, 9, 13, 18}) {
            for (double floodChance : new double[]{0D, 0.5D, 1D}) {
                Rock rock = new Rock();
                HydrologySettings.LavaCaves config = config(spacing * 16, floodChance);
                LavaCavePlanner planner = new LavaCavePlanner(config, rock, CaveBlocks.NONE, BOTTOM);
                LavaCaves caves = new LavaCaves(config, rock, CaveBlocks.NONE, SEED, BOTTOM);
                for (int cellZ = -2; cellZ < 1; cellZ++) {
                    for (int cellX = -1; cellX < 2; cellX++) {
                        assertPlace(caves, rock, Squares.of(planner, spacing, cellX, cellZ), spacing, cellX, cellZ);
                    }
                }
            }
        }
    }

    private static void assertPlace(LavaCaves caves, Rock rock, Squares squares, int spacing, int cellX, int cellZ) {
        String place = "spacing " + spacing + ", cell " + cellX + "," + cellZ;
        rock.read.clear();
        for (int z = cellZ * spacing; z < (cellZ + 1) * spacing; z++) {
            for (int x = cellX * spacing; x < (cellX + 1) * spacing; x++) {
                List<Runnable> pending = new ArrayList<>();
                caves.prepare(x, z, x, z, pending::add);
                assertEquals(place, squares.hold(x, z) ? 1 : 0, pending.size());
                if (!squares.hold(x, z)) {
                    assertSame(place, LavaCave.DRY, caves.at(x, z));
                }
            }
        }
        assertTrue(place, rock.read.isEmpty());
        for (List<Integer> chunk : squares.inOrder()) {
            assertSame(place, LavaCave.DRY, caves.at(chunk.get(0), chunk.get(1)));
        }
        assertEquals(place, squares.inOrder(), rock.read);
    }

    /** Stops every plan at its first chunk, so no place becomes known and each chunk is asked for anew. */
    private static final class Planned extends RuntimeException {
    }

    private static final class Unread implements DeepCarving {
        @Override
        public byte[] chunk(int chunkX, int chunkZ, int height) {
            throw new Planned();
        }

        @Override
        public boolean takesLava(int x, int y, int z) {
            return true;
        }

        @Override
        public boolean structureBelow(int chunkX, int chunkZ, int y) {
            return false;
        }
    }

    @Test
    public void theSquaresKeepTheirEdgesWhereChunkNumbersRunOut() {
        for (int spacing : new int[]{8, 9}) {
            for (double floodChance : new double[]{0D, 1D}) {
                HydrologySettings.LavaCaves config = config(spacing * 16, floodChance);
                LavaCavePlanner planner = new LavaCavePlanner(config, new Unread(), CaveBlocks.NONE, BOTTOM);
                LavaCaves caves = new LavaCaves(config, new Unread(), CaveBlocks.NONE, SEED, BOTTOM);
                int lowest = Math.floorDiv(Integer.MIN_VALUE, spacing);
                int highest = Math.floorDiv(Integer.MAX_VALUE, spacing);
                for (int edge : new int[]{lowest, lowest + 1, highest - 1, highest}) {
                    assertSquares(caves, planner, spacing, edge, 0);
                    assertSquares(caves, planner, spacing, 0, edge);
                    assertSquares(caves, planner, spacing, edge, edge);
                }
            }
        }
        LavaCavePlanner flooding = new LavaCavePlanner(config(128, 1D), new Unread(), CaveBlocks.NONE, BOTTOM);
        assertFalse(Squares.of(flooding, 8, Math.floorDiv(Integer.MAX_VALUE, 8), 0).hold(Integer.MAX_VALUE, 0));
    }

    private static void assertSquares(LavaCaves caves, LavaCavePlanner planner, int spacing, int cellX, int cellZ) {
        Squares squares = Squares.of(planner, spacing, cellX, cellZ);
        for (long z = (long) cellZ * spacing; z < (cellZ + 1L) * spacing; z++) {
            for (long x = (long) cellX * spacing; x < (cellX + 1L) * spacing; x++) {
                if (x == (int) x && z == (int) z) {
                    assertEquals("spacing " + spacing + ", chunk " + x + "," + z,
                            squares.hold((int) x, (int) z), plans(caves, (int) x, (int) z));
                }
            }
        }
    }

    private static boolean plans(LavaCaves caves, int chunkX, int chunkZ) {
        try {
            assertSame(LavaCave.DRY, caves.at(chunkX, chunkZ));
            return false;
        } catch (Planned planned) {
            return true;
        }
    }

    @Test
    public void aKnownCaveIsSeenFromItsSquaresAlone() {
        KeptRooms rooms = new KeptRooms();
        for (double floodChance : new double[]{0.2D, 1D}) {
            HydrologySettings.LavaCaves config = config(144, floodChance);
            LavaCavePlanner planner = new LavaCavePlanner(config, rooms, CaveBlocks.NONE, BOTTOM);
            LavaCaves caves = new LavaCaves(config, rooms, CaveBlocks.NONE, SEED, BOTTOM);
            int wet = 0;
            for (int cellZ = -1; cellZ < 3; cellZ++) {
                for (int cellX = -1; cellX < 3; cellX++) {
                    Squares squares = Squares.of(planner, 9, cellX, cellZ);
                    LavaCave known = caves.at(squares.corners()[0], squares.corners()[1]);
                    LavaCave expected = squares.best(planner);
                    assertEquals(expected == LavaCave.DRY, known == LavaCave.DRY);
                    assertEquals(expected.surface(), known.surface());
                    RecordedCells expectedCells = new RecordedCells();
                    RecordedCells knownCells = new RecordedCells();
                    for (int z = cellZ * 9; z < (cellZ + 1) * 9; z++) {
                        for (int x = cellX * 9; x < (cellX + 1) * 9; x++) {
                            assertSame("chunk " + x + "," + z, squares.hold(x, z) ? known : LavaCave.DRY, caves.at(x, z));
                            expected.write(x, z, expectedCells.writer);
                            known.write(x, z, knownCells.writer);
                        }
                    }
                    assertEquals(expectedCells.cells, knownCells.cells);
                    wet += known == LavaCave.DRY ? 0 : 1;
                }
            }
            assertTrue("no lava with a flood chance of " + floodChance, wet > 0);
        }
    }

    @Test
    public void knownDryPlacesHoldNothingAndAreNotReadAgain() {
        Rock rock = new Rock();
        LavaCaves caves = new LavaCaves(config(), rock, CaveBlocks.NONE, SEED, BOTTOM);
        assertEquals(0, held(caves));
        assertFalse(rock.read.isEmpty());

        rock.read.clear();
        assertEquals(0, held(caves));
        assertTrue(rock.read.isEmpty());
    }

    /** Asks for one block in every chunk of four places. */
    private static int held(LavaCaves caves) {
        int held = 0;
        for (int z = -9; z < 9; z++) {
            for (int x = -9; x < 9; x++) {
                held += caves.holds(x << 4, 5, z << 4) ? 1 : 0;
            }
        }
        return held;
    }

    @Test
    public void theOrderOfTheChunksDoesNotMatter() {
        List<int[]> shuffled = chunks();
        Collections.shuffle(shuffled, new Random(3L));
        Map<Long, HydrologyCaveCell> forward = written(new Rooms(), chunks()).cells;
        assertTrue("found " + forward.size() + " cells", forward.size() > 2000);
        assertEquals(forward, written(new Rooms(), shuffled).cells);
    }

    @Test
    public void everySourceIsWalledInAndEveryFallHasLavaAboveAndBelow() {
        Rooms rooms = new Rooms();
        RecordedCells cells = written(rooms, chunks());
        assertTrue(cells.of(HydrologyCaveAction.POOL_FALL).size() > 10);
        assertTrue(cells.of(HydrologyCaveAction.POOL_LIP).size() > 10);
        for (long cell : cells.of(HydrologyCaveAction.POOL_SOURCE)) {
            int x = CavePos.x(cell);
            int y = CavePos.y(cell);
            int z = CavePos.z(cell);
            assertTrue("a source hangs in the air at " + x + "," + y + "," + z, holds(rooms, cells, x, y - 1, z));
            for (int side = 0; side < 4; side++) {
                assertTrue("a source runs off at " + x + "," + y + "," + z, holds(rooms, cells, x + DeepCaves.DX[side], y, z + DeepCaves.DZ[side]));
            }
        }
        for (long cell : cells.of(HydrologyCaveAction.POOL_FALL)) {
            assertTrue(LAVA.contains(cells.action(CavePos.x(cell), CavePos.y(cell) + 1, CavePos.z(cell))));
            assertTrue(LAVA.contains(cells.action(CavePos.x(cell), CavePos.y(cell) - 1, CavePos.z(cell))));
        }
        for (long cell : cells.of(HydrologyCaveAction.POOL_LIP)) {
            boolean fed = false;
            for (int side = 0; side < 4; side++) {
                fed |= cells.action(CavePos.x(cell) + DeepCaves.DX[side], CavePos.y(cell), CavePos.z(cell) + DeepCaves.DZ[side]) == HydrologyCaveAction.POOL_SOURCE;
            }
            assertTrue("a fall starts from nothing", fed);
            assertTrue(LAVA.contains(cells.action(CavePos.x(cell), CavePos.y(cell) - 1, CavePos.z(cell))));
        }
    }

    private static boolean holds(Rooms rooms, RecordedCells cells, int x, int y, int z) {
        HydrologyCaveAction action = cells.action(x, y, z);
        return action == null ? rooms.voxel(x, y, z) == CaveVoxel.SOLID : LAVA.contains(action) || SOLID.contains(action);
    }

    @Test
    public void lavaKeepsAwayFromEverythingElse() {
        Rooms rooms = new Rooms();
        RecordedCells cells = written(rooms, chunks());
        LavaCaves caves = new LavaCaves(config(), rooms, CaveBlocks.NONE, 77L, BOTTOM);
        for (long cell : cells.of(LAVA)) {
            int x = CavePos.x(cell);
            int y = CavePos.y(cell);
            int z = CavePos.z(cell);
            for (int side = 0; side < 4; side++) {
                assertFalse(rooms.voxel(x + DeepCaves.DX[side], y, z + DeepCaves.DZ[side]) == CaveVoxel.FOREIGN);
                assertTrue(caves.holds(x + 3 * DeepCaves.DX[side], y - 3, z + 3 * DeepCaves.DZ[side]));
            }
        }
    }

    @Test
    public void cavesOfAnotherFluidAndCavesUnderStructuresStayDry() {
        Rooms wet = new Rooms();
        wet.takesLava = false;
        assertTrue(written(wet, chunks()).cells.isEmpty());
        Rooms built = new Rooms();
        built.structures = true;
        assertTrue(written(built, chunks()).cells.isEmpty());
    }
}
