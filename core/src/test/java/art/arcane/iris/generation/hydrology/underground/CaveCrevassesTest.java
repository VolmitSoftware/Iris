package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.config.IrisCavePoolPolicy;
import art.arcane.iris.generation.hydrology.config.IrisCrevasseBottom;
import art.arcane.iris.generation.hydrology.config.IrisCrevasses;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class CaveCrevassesTest {
    private static final int FLOOR = 60;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final Set<HydrologyCaveAction> OPENED = Set.of(HydrologyCaveAction.CREVASSE_AIR, HydrologyCaveAction.CREVASSE_SOURCE,
            HydrologyCaveAction.CREVASSE_LID);
    private static final Map<String, NativeBlockState> BLOCKS = new HashMap<>();
    private static final CaveBlocks FIRST = (palette, x, y, z) -> BLOCKS.computeIfAbsent(palette.getPalette().getFirst().getBlock(), CaveCrevassesTest::solid);

    private final IrisBiome biome = new IrisBiome();

    @Test
    public void nothingCracksWithoutAPolicyOrAChance() {
        TestCave cave = flat();
        RecordedCells written = new RecordedCells();
        new CaveCrevasses(CavePolicies.none(settings()), FIRST).open(0, 0, () -> cave, written.writer, 1L);
        CavePolicies never = policies(new IrisCrevasses().setChance(0D));
        cave.policy(never.at(biome, null));
        new CaveCrevasses(never, FIRST).open(0, 0, () -> cave, written.writer, 1L);
        assertTrue(written.cells.isEmpty());
    }

    @Test
    public void aBiomeCracksAsOftenWhereOtherCavesLieAboveAndBelow() {
        CavePolicies policies = policies(always());
        CavePolicy own = policies.at(biome, null);
        TestCave.PolicyMap room = (x, y, z) -> y > 40 && y <= 75 ? own : null;
        TestCave alone = flat().policies(room);
        TestCave stacked = flat().between(8, 16, 24, 85, 95, 105, 115).policies(room);
        for (long seed = 0L; seed < 24L; seed++) {
            RecordedCells expected = crack(alone, policies, seed);
            assertFalse("seed " + seed, expected.cells.isEmpty());
            assertEquals("seed " + seed, expected.cells, crack(stacked, policies, seed).cells);
        }
    }

    @Test
    public void aCrackIsLongNarrowTaperedAndCrossesChunkBorders() {
        TestCave cave = flat();
        CavePolicies policies = policies(always());
        cave.policy(policies.at(biome, null));
        int crossing = 0;
        int wandering = 0;
        for (long seed = 0; seed < 24; seed++) {
            Set<Long> opened = columns(crack(cave, policies, seed), OPENED);
            assertFalse("seed " + seed + " found no room on a flat floor", opened.isEmpty());
            assertEquals("seed " + seed + " broke in pieces", 1, pieces(opened));
            double[] tips = tips(opened);
            double length = Math.hypot(tips[2] - tips[0], tips[3] - tips[1]);
            assertTrue("seed " + seed + " is " + length + " long", length >= 14D && length <= 38D);
            double angleX = (tips[2] - tips[0]) / length;
            double angleZ = (tips[3] - tips[1]) / length;
            int slices = (int) length + 1;
            int[] across = new int[slices];
            double bend = 0D;
            for (long column : opened) {
                double dx = CavePos.x(column) - tips[0];
                double dz = CavePos.z(column) - tips[1];
                across[Math.clamp((int) (dx * angleX + dz * angleZ), 0, slices - 1)]++;
                bend = Math.max(bend, Math.abs(dz * angleX - dx * angleZ));
            }
            int middle = 0;
            for (int slice = slices / 3; slice < slices * 2 / 3; slice++) {
                middle = Math.max(middle, across[slice]);
            }
            assertTrue("seed " + seed + " middle is " + middle + " wide", middle >= 2 && middle <= 8);
            assertTrue("the tips are narrow", across[1] <= 3 && across[slices - 2] <= 3);
            wandering += bend > 2D ? 1 : 0;
            crossing += opened.stream().map(column -> (CavePos.x(column) >> 4) + ":" + (CavePos.z(column) >> 4)).distinct().count() > 1 ? 1 : 0;
        }
        assertTrue(crossing + " of 24 leave their chunk", crossing >= 20);
        assertTrue(wandering + " of 24 bend", wandering >= 18);
    }

    @Test
    public void depthStaysInRangeAndOneEndSlopesOut() {
        TestCave cave = flat();
        CavePolicies policies = policies(always().setForkChance(0D).setLength(new KList<>(26, 34)));
        cave.policy(policies.at(biome, null));
        for (long seed = 0; seed < 24; seed++) {
            Map<Long, Integer> bottoms = bottoms(crack(cave, policies, seed));
            int depth = FLOOR + 1 - Collections.min(bottoms.values());
            assertTrue("seed " + seed + " is " + depth + " deep", depth >= 7 && depth <= 11);
            assertTrue("seed " + seed + " can only be left by breaking blocks", climbable(bottoms, FLOOR));
        }
    }

    @Test
    public void anotherCaveBelowIsNeverOpened() {
        TestCave cave = new TestCave((x, z) -> FLOOR, (x, z) -> 75);
        for (int x = -24; x < 40; x++) {
            for (int z = -24; z < 40; z++) {
                int roof = 50 + (int) Math.round(4D * CaveNoise.at(9L, x, z, 12D));
                for (int y = roof - 4; y <= roof; y++) {
                    cave.open(x, y, z);
                }
            }
        }
        CavePolicies policies = policies(always().setBottom(new IrisCrevasseBottom().setFluid("water")));
        cave.policy(policies.at(biome, null));
        int cracks = 0;
        for (long seed = 0; seed < 24; seed++) {
            RecordedCells written = crack(cave, policies, seed);
            cracks += written.cells.isEmpty() ? 0 : 1;
            assertClosed(cave, written);
        }
        assertTrue(cracks + " of 24 found room above the lower cave", cracks >= 8);
    }

    @Test
    public void theBottomHoldsLevelWaterThatCannotGetOut() {
        TestCave cave = new TestCave((x, z) -> FLOOR + (int) Math.round(1.4D * CaveNoise.at(3L, x, z, 15D)), (x, z) -> 80);
        CavePolicies policies = policies(always().setWidth(new KList<>(4, 6)).setWalls(palette("walls"))
                .setBottom(new IrisCrevasseBottom().setFluid("water").setDepth(new KList<>(2, 3)).setFloor(palette("floor"))));
        cave.policy(policies.at(biome, null));
        int wet = 0;
        for (long seed = 0; seed < 24; seed++) {
            RecordedCells written = crack(cave, policies, seed);
            assertClosed(cave, written);
            Set<Long> water = written.of(HydrologyCaveAction.CREVASSE_SOURCE);
            wet += water.isEmpty() ? 0 : 1;
            int level = water.stream().mapToInt(CavePos::y).max().orElse(0);
            for (long cell : water) {
                HydrologyCaveCell above = written.at(CavePos.x(cell), CavePos.y(cell) + 1, CavePos.z(cell));
                assertTrue("the water lies level", CavePos.y(cell) == level || above.action() == HydrologyCaveAction.CREVASSE_SOURCE);
                HydrologyCaveCell under = written.at(CavePos.x(cell), CavePos.y(cell) - 1, CavePos.z(cell));
                assertTrue("water, floor or fallen lid under the water, found " + under, under.isWet() || "floor".equals(under.block().key())
                        || "walls".equals(under.block().key()) || "lid".equals(under.block().key()));
                assertNotNull("open space above the water", written.at(CavePos.x(cell), level + 1, CavePos.z(cell)));
            }
        }
        assertTrue(wet + " of 24 hold water", wet >= 20);
    }

    @Test
    public void theLidLiesFlushRestsOnTheEdgeAndHasFallenInPlaces() {
        TestCave cave = flat();
        CavePolicies policies = policies(always().setWidth(new KList<>(4, 6)).setLength(new KList<>(30, 34)).setLidCover(0.7D));
        cave.policy(policies.at(biome, null));
        int lids = 0;
        int holes = 0;
        int rubble = 0;
        for (long seed = 0; seed < 24; seed++) {
            RecordedCells written = crack(cave, policies, seed);
            Set<Long> opened = columns(written, OPENED);
            Set<Long> lid = columns(written, Set.of(HydrologyCaveAction.CREVASSE_LID));
            for (long cell : written.of(HydrologyCaveAction.CREVASSE_LID)) {
                assertEquals("flush with the cave floor", FLOOR, CavePos.y(cell));
                assertEquals("lid", written.cells.get(cell).block().key());
            }
            Set<Long> held = new TreeSet<>();
            Deque<Long> queue = new ArrayDeque<>();
            for (long column : lid) {
                if (neighbours(column).stream().anyMatch(beside -> !opened.contains(beside)) && held.add(column)) {
                    queue.add(column);
                }
            }
            while (!queue.isEmpty()) {
                for (long beside : neighbours(queue.removeFirst())) {
                    if (lid.contains(beside) && held.add(beside)) {
                        queue.add(beside);
                    }
                }
            }
            assertEquals("every piece of lid reaches the edge", lid, held);
            lids += lid.size();
            holes += opened.size() - lid.size();
            for (long cell : written.of(HydrologyCaveAction.CREVASSE_BLOCK)) {
                rubble += "lid".equals(written.cells.get(cell).block().key()) ? 1 : 0;
            }
        }
        assertEquals("share of lid", 0.7D, (double) lids / (lids + holes), 0.12D);
        assertTrue(rubble + " pieces lie on the bottom", rubble > 20);
    }

    @Test
    public void aFillCoversTheBottomAndLeavesRoomAbove() {
        TestCave cave = flat();
        CavePolicies policies = policies(always().setLidCover(1D).setDepth(new KList<>(4, 6))
                .setBottom(new IrisCrevasseBottom().setFill(palette("fill")).setDepth(new KList<>(1, 2))));
        cave.policy(policies.at(biome, null));
        for (long seed = 0; seed < 12; seed++) {
            RecordedCells written = crack(cave, policies, seed);
            int filled = 0;
            for (long cell : written.of(HydrologyCaveAction.CREVASSE_BLOCK)) {
                if ("fill".equals(written.cells.get(cell).block().key())) {
                    filled++;
                    assertTrue(CavePos.y(cell) <= FLOOR - CaveCrevasses.OPEN_ABOVE_FILL);
                }
            }
            assertTrue("seed " + seed + " filled " + filled, filled > 6);
            assertTrue(written.of(HydrologyCaveAction.CREVASSE_SOURCE).isEmpty());
        }
    }

    @Test
    public void aSideCrackSplitsOff() {
        TestCave cave = flat();
        CavePolicies single = policies(always().setForkChance(0D).setLength(new KList<>(30, 34)));
        cave.policy(single.at(biome, null));
        int[] plain = new int[24];
        for (int seed = 0; seed < 24; seed++) {
            plain[seed] = columns(crack(cave, single, seed), OPENED).size();
        }
        CavePolicies forked = policies(always().setForkChance(1D).setLength(new KList<>(30, 34)));
        cave.policy(forked.at(biome, null));
        int grown = 0;
        for (int seed = 0; seed < 24; seed++) {
            Set<Long> opened = columns(crack(cave, forked, seed), OPENED);
            assertEquals(1, pieces(opened));
            grown += opened.size() > plain[seed] + 8 ? 1 : 0;
        }
        assertTrue(grown + " of 24 have a side crack", grown >= 16);
    }

    @Test
    public void crackedGroundIsRefusedWhereItIsNotCaveRock() {
        CavePolicies policies = policies(always());
        CavePolicy policy = policies.at(biome, null);
        TestCave low = new TestCave((x, z) -> 6, (x, z) -> 20).policy(policy);
        TestCave shallow = new TestCave((x, z) -> TestCave.SURFACE - 4, (x, z) -> TestCave.SURFACE - 1).policy(policy);
        TestCave small = new TestCave((x, z) -> x >= 0 && x < 9 && z >= 0 && z < 9 ? FLOOR : 80, (x, z) -> 75).policy(policy);
        TestCave claimed = flat().policy(policy);
        claimed.structures = true;
        for (long seed = 0; seed < 24; seed++) {
            assertTrue("bedrock", crack(low, policies, seed).cells.isEmpty());
            assertTrue("under the surface", crack(shallow, policies, seed).cells.isEmpty());
            assertTrue("a small room", crack(small, policies, seed).cells.isEmpty());
            assertTrue("a structure", crack(claimed, policies, seed).cells.isEmpty());
        }
        TestCave lava = flat().policy(policy);
        for (int z = -20; z < 36; z++) {
            for (int y = 40; y <= FLOOR; y++) {
                lava.foreign(8, y, z);
            }
        }
        for (long seed = 0; seed < 24; seed++) {
            RecordedCells written = crack(lava, policies, seed);
            for (long column : columns(written, OPENED)) {
                assertTrue("lava next to an opened column", CavePos.x(column) < 7 || CavePos.x(column) > 9);
            }
        }
    }

    @Test
    public void aCrackStopsWhereItsBiomeStops() {
        CavePolicies policies = policies(always());
        TestCave cave = flat().policies((x, y, z) -> x + z < 16 ? policies.at(biome, null) : null);
        int cracks = 0;
        for (long seed = 0; seed < 24; seed++) {
            Set<Long> opened = columns(crack(cave, policies, seed), OPENED);
            cracks += opened.isEmpty() ? 0 : 1;
            for (long column : opened) {
                assertTrue(CavePos.x(column) + CavePos.z(column) < 16);
            }
        }
        assertTrue(cracks > 6);
    }

    @Test
    public void chunkOrderNeverChangesACrackAndPoolsStaySealedAcrossThem() {
        TestCave cave = new TestCave((x, z) -> FLOOR + (int) Math.round(1.6D * CaveNoise.at(5L, x, z, 14D)), (x, z) -> 80);
        biome.setHydrologyPolicy(new IrisHydrologyPolicy()
                .setCavePools(new IrisCavePoolPolicy().setDensity(1D).setRadius(new KList<>(6, 14)).setMaxArea(300).setMaxDepth(4).setCut(2)
                        .setBed(palette("bed")).setCrust(palette("crust")).setCrustCover(0.5D))
                .setCrevasses(always().setWalls(palette("walls")).setWidth(new KList<>(3, 6))
                        .setBottom(new IrisCrevasseBottom().setFluid("water").setDepth(new KList<>(2, 3)))));
        CavePolicies policies = compile();
        cave.policy(policies.at(biome, null));
        List<int[]> chunks = new ArrayList<>();
        for (int x = -2; x <= 3; x++) {
            for (int z = -2; z <= 3; z++) {
                chunks.add(new int[]{x, z});
            }
        }
        RecordedCells first = generate(cave, policies, chunks, false);
        assertTrue(first.of(HydrologyCaveAction.CREVASSE_AIR).size() > 500);
        assertTrue(first.of(HydrologyCaveAction.POOL_SOURCE).size() > 500);
        assertClosed(cave, first);
        for (int round = 0; round < 3; round++) {
            Collections.shuffle(chunks, new Random(round));
            assertEquals(first.cells, generate(cave, policies, chunks, round % 2 == 0).cells);
        }
    }

    private RecordedCells generate(TestCave cave, CavePolicies policies, List<int[]> chunks, boolean cracksFirst) {
        RecordedCells written = new RecordedCells();
        CavePoolFiller pools = new CavePoolFiller(settings(), policies, FIRST, 0);
        CaveCrevasses cracks = new CaveCrevasses(policies, FIRST);
        for (int[] chunk : chunks) {
            if (cracksFirst) {
                cracks.open(chunk[0], chunk[1], () -> cave, written.writer, 7L);
            }
            pools.fill(chunk[0], chunk[1], () -> cave, written.writer, 7L);
            if (!cracksFirst) {
                cracks.open(chunk[0], chunk[1], () -> cave, written.writer, 7L);
            }
        }
        return written;
    }

    /** Fluid and crust touch only fluid or solid cells, and an opened cell never lies against air the cave had before. */
    private static void assertClosed(CarvedTerrain cave, RecordedCells written) {
        for (Map.Entry<Long, HydrologyCaveCell> entry : written.cells.entrySet()) {
            int x = CavePos.x(entry.getKey());
            int y = CavePos.y(entry.getKey());
            int z = CavePos.z(entry.getKey());
            HydrologyCaveCell cell = entry.getValue();
            boolean holdsFluid = cell.isWet() || cell.action() == HydrologyCaveAction.POOL_CRUST;
            boolean opened = cell.action() == HydrologyCaveAction.CREVASSE_AIR || cell.action() == HydrologyCaveAction.CREVASSE_SOURCE;
            if (!holdsFluid && !opened) {
                continue;
            }
            for (int[] side : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}}) {
                HydrologyCaveCell beside = written.at(x + side[0], y + side[1], z + side[2]);
                CaveVoxel rock = cave.voxel(x + side[0], y + side[1], z + side[2]);
                String where = cell + " at " + x + "," + y + "," + z + " meets " + beside + " over " + rock;
                if (holdsFluid) {
                    assertTrue(where, beside == null ? rock == CaveVoxel.SOLID : !beside.carves() || beside.isWet());
                }
                if (opened && beside == null) {
                    assertTrue(where, rock == CaveVoxel.SOLID || side[1] == 0 && rock == CaveVoxel.AIR
                            && cave.voxel(x, y + 2, z) == CaveVoxel.AIR);
                }
            }
        }
    }

    private static Map<Long, Integer> bottoms(RecordedCells written) {
        Map<Long, Integer> bottoms = new HashMap<>();
        for (long cell : written.of(OPENED)) {
            bottoms.merge(CavePos.pack(CavePos.x(cell), 0, CavePos.z(cell)), CavePos.y(cell), Math::min);
        }
        return bottoms;
    }

    /** Whether steps of one block lead from the deepest column to one that is a single block below the cave floor. */
    private static boolean climbable(Map<Long, Integer> bottoms, int floor) {
        long deepest = Collections.min(bottoms.entrySet(), Map.Entry.comparingByValue()).getKey();
        Set<Long> seen = new TreeSet<>(List.of(deepest));
        Deque<Long> queue = new ArrayDeque<>(seen);
        while (!queue.isEmpty()) {
            long column = queue.removeFirst();
            if (bottoms.get(column) == floor) {
                return true;
            }
            for (long beside : neighbours(column)) {
                if (bottoms.containsKey(beside) && bottoms.get(beside) <= bottoms.get(column) + 1 && seen.add(beside)) {
                    queue.add(beside);
                }
            }
        }
        return false;
    }

    private static Set<Long> columns(RecordedCells written, Set<HydrologyCaveAction> actions) {
        Set<Long> columns = new TreeSet<>();
        for (long cell : written.of(actions)) {
            columns.add(CavePos.pack(CavePos.x(cell), 0, CavePos.z(cell)));
        }
        return columns;
    }

    private static List<Long> neighbours(long column) {
        List<Long> beside = new ArrayList<>();
        for (int[] side : SIDES) {
            beside.add(CavePos.pack(CavePos.x(column) + side[0], 0, CavePos.z(column) + side[1]));
        }
        return beside;
    }

    /** Groups of columns that touch at a side or a corner. */
    private static int pieces(Set<Long> columns) {
        Set<Long> open = new TreeSet<>(columns);
        int pieces = 0;
        while (!open.isEmpty()) {
            pieces++;
            Deque<Long> queue = new ArrayDeque<>(List.of(open.iterator().next()));
            open.remove(queue.getFirst());
            while (!queue.isEmpty()) {
                long column = queue.removeFirst();
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long beside = CavePos.pack(CavePos.x(column) + dx, 0, CavePos.z(column) + dz);
                        if (open.remove(beside)) {
                            queue.add(beside);
                        }
                    }
                }
            }
        }
        return pieces;
    }

    /** The two columns that lie furthest apart. */
    private static double[] tips(Set<Long> columns) {
        double[] tips = new double[4];
        double furthest = -1D;
        for (long first : columns) {
            for (long second : columns) {
                double distance = Math.hypot(CavePos.x(first) - CavePos.x(second), CavePos.z(first) - CavePos.z(second));
                if (distance > furthest) {
                    furthest = distance;
                    tips = new double[]{CavePos.x(first), CavePos.z(first), CavePos.x(second), CavePos.z(second)};
                }
            }
        }
        return tips;
    }

    private static TestCave flat() {
        return new TestCave((x, z) -> FLOOR, (x, z) -> 75);
    }

    private static IrisCrevasses always() {
        return new IrisCrevasses().setChance(1D).setLid(palette("lid"));
    }

    private static RecordedCells crack(TestCave cave, CavePolicies policies, long seed) {
        RecordedCells written = new RecordedCells();
        new CaveCrevasses(policies, FIRST).open(0, 0, () -> cave, written.writer, seed);
        for (long cell : written.cells.keySet()) {
            assertTrue(CavePos.x(cell) >= -16 && CavePos.x(cell) <= 31 && CavePos.z(cell) >= -16 && CavePos.z(cell) <= 31);
        }
        return written;
    }

    private CavePolicies policies(IrisCrevasses crevasses) {
        biome.setHydrologyPolicy(new IrisHydrologyPolicy().setCrevasses(crevasses));
        return compile();
    }

    private CavePolicies compile() {
        IrisDimension dimension = new IrisDimension();
        dimension.setHydrology(new IrisHydrology().setEnabled(true));
        return CavePolicies.compile(settings(), dimension, List.of(), List.of(biome), null);
    }

    private static HydrologySettings settings() {
        return HydrologySettings.compile(new IrisHydrology().setEnabled(true), 7L, 63, 0, 384);
    }

    private static IrisMaterialPalette palette(String block) {
        return new IrisMaterialPalette().qclear().qadd(block);
    }

    private static NativeBlockState solid(String key) {
        NativeBlockState state = mock(NativeBlockState.class, withSettings().stubOnly());
        when(state.key()).thenReturn(key);
        when(state.isSolid()).thenReturn(true);
        return state;
    }
}
