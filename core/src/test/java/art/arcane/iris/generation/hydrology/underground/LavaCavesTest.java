package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LavaCavesTest {
    private static final int BOTTOM = -256;
    private static final int CHUNKS = 27;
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

    private static HydrologySettings.LavaCaves config() {
        IrisHydrology config = new IrisHydrology().setEnabled(true);
        config.getUnderground().getLavaCaves().setSpacing(144).setArea(new KList<>(60, 1500)).setStreams(new KList<>(2, 3)).setFalls(new KList<>(2, 3));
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
