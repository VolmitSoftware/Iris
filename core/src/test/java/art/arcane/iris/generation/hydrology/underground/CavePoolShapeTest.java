package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.config.IrisCavePoolPolicy;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class CavePoolShapeTest {
    private static final long SEED = 1337L;
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}};
    private static final int[][] TOUCHING = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}, {0, 1, 0}};
    private static final Map<String, NativeBlockState> BLOCKS = new HashMap<>();
    private static final CaveBlocks FIRST = (palette, x, y, z) -> BLOCKS.computeIfAbsent(palette.getPalette().getFirst().getBlock(), CavePoolShapeTest::solid);

    @Test
    public void aBiomeOverridesHowManyPoolsStandInIt() {
        TestCave cave = bowls();
        CavePolicies policies = policies(new IrisCavePoolPolicy().setDensity(4D));
        IrisBiome rich = biome;
        cave.policies((x, y, z) -> x >= 0 ? policies.at(rich, null) : null);
        RecordedCells written = fill(cave, policies, 0D, -3, 3);
        assertTrue("the biome's own density places pools", count(written, x -> x >= 16) > 200);
        assertEquals("the dimension asked for none", 0, count(written, x -> x < -16));
    }

    @Test
    public void otherBiomesKeepTheirSitesWhenABusyBiomeIsAdded() {
        CavePolicies busy = policies(new IrisCavePoolPolicy().setDensity(8D));
        TestCave plain = bowls();
        RecordedCells before = fill(plain, CavePolicies.none(settings(0.7D)), 0.7D, -2, 2);
        RecordedCells after = fill(plain, busy, 0.7D, -2, 2);
        assertFalse(before.cells.isEmpty());
        assertEquals(before.cells, after.cells);
    }

    @Test
    public void aBiomeKeepsItsPoolsWhereOtherCavesLieAboveAndBelow() {
        CavePolicies policies = policies(new IrisCavePoolPolicy().setDensity(3D));
        CavePolicy own = policies.at(biome, null);
        TestCave.PolicyMap room = (x, y, z) -> y > 40 && y <= 60 ? own : null;
        RecordedCells alone = fill(bowls().policies(room), policies, 0D, -1, 1);
        RecordedCells stacked = fill(bowls().between(10, 20, 30, 70, 80, 90, 100).policies(room), policies, 0D, -1, 1);
        assertTrue("the room holds pools", count(alone, x -> true) > 100);
        assertEquals(alone.cells, stacked.cells);
    }

    @Test
    public void aPoolSpreadsFortyFiveBlocksAcrossAndNeverLeavesTheThreeChunks() {
        TestCave cave = new TestCave((x, z) -> x >= -14 && x <= 30 && z >= -14 && z <= 30 ? 49 : 60, (x, z) -> 58);
        CavePolicies policies = policies(new IrisCavePoolPolicy().setDensity(8D).setRadius(new KList<>(22, 22)).setMaxArea(2025).setMaxDepth(3));
        cave.policy(policies.at(biome, null));
        RecordedCells written = fill(cave, policies, 1D, 0, 0);
        assertEquals("the hollow is 45 blocks wide", 45 * 45, columns(written));
        for (long cell : written.cells.keySet()) {
            assertTrue(CavePos.x(cell) >= -16 && CavePos.x(cell) <= 31 && CavePos.z(cell) >= -16 && CavePos.z(cell) <= 31);
        }

        CavePolicies narrow = policies(new IrisCavePoolPolicy().setDensity(8D).setRadius(new KList<>(15, 15)).setMaxArea(2025).setMaxDepth(3));
        cave.policy(narrow.at(biome, null));
        assertTrue("a pool of radius 15 cannot hold it", fill(cave, narrow, 1D, 0, 0).cells.isEmpty());
    }

    @Test
    public void bedAndRimTakeThePacksBlocksAndCrustCapsTheTopLayer() {
        TestCave cave = bowls();
        CavePolicies policies = policies(new IrisCavePoolPolicy().setDensity(4D).setBed(palette("bed")).setRim(palette("rim")).setRimWidth(2)
                .setCrust(palette("crust")));
        cave.policy(policies.at(biome, null));
        RecordedCells written = fill(cave, policies, 1D, -1, 1);
        Set<Long> crust = written.of(HydrologyCaveAction.POOL_CRUST);
        assertFalse(crust.isEmpty());
        for (long cell : crust) {
            int x = CavePos.x(cell);
            int y = CavePos.y(cell);
            int z = CavePos.z(cell);
            assertEquals("crust", written.at(x, y, z).block().key());
            HydrologyCaveCell under = written.at(x, y - 1, z);
            assertTrue("fluid or bed right under the crust", under.isWet() || under.action() == HydrologyCaveAction.POOL_LINING);
            assertNotEquals("nothing above the crust is wet", HydrologyCaveAction.POOL_SOURCE, written.action(x, y + 1, z));
        }
        for (long cell : written.of(HydrologyCaveAction.POOL_SOURCE)) {
            assertTrue("the crust covers every top cell", crustedOrWet(written.at(CavePos.x(cell), CavePos.y(cell) + 1, CavePos.z(cell))));
            HydrologyCaveCell under = written.at(CavePos.x(cell), CavePos.y(cell) - 1, CavePos.z(cell));
            assertTrue(under.isWet() || "bed".equals(under.block().key()));
        }
        Set<Long> rim = new TreeSet<>(written.of(HydrologyCaveAction.POOL_RIM));
        for (long cell : written.of(HydrologyCaveAction.POOL_LINING)) {
            if ("rim".equals(written.cells.get(cell).block().key())) {
                rim.add(cell);
            }
        }
        assertFalse(rim.isEmpty());
        for (long cell : rim) {
            assertEquals("rim lies on the floor", CaveVoxel.SOLID, cave.voxel(CavePos.x(cell), CavePos.y(cell), CavePos.z(cell)));
            assertEquals(CaveVoxel.AIR, cave.voxel(CavePos.x(cell), CavePos.y(cell) + 1, CavePos.z(cell)));
        }
        assertSealed(cave, written);
    }

    @Test
    public void aPartialCrustLeavesRoundedPatchesNotSpeckles() {
        TestCave cave = lakeBed();
        for (double cover : new double[]{0.35D, 0.7D}) {
            CavePolicies policies = policies(lake().setCrust(palette("crust")).setCrustCover(cover));
            cave.policy(policies.at(biome, null));
            RecordedCells written = fill(cave, policies, 1D, 0, 0);
            int crust = 0;
            int open = 0;
            int lonely = 0;
            for (Map.Entry<Long, HydrologyCaveCell> entry : written.cells.entrySet()) {
                int x = CavePos.x(entry.getKey());
                int y = CavePos.y(entry.getKey());
                int z = CavePos.z(entry.getKey());
                if (!crustedOrWet(entry.getValue()) || crustedOrWet(written.at(x, y + 1, z))) {
                    continue;
                }
                HydrologyCaveAction own = entry.getValue().action();
                if (own == HydrologyCaveAction.POOL_CRUST) {
                    crust++;
                } else {
                    open++;
                }
                int same = 0;
                for (int side = 0; side < 4; side++) {
                    HydrologyCaveAction other = written.action(x + SIDES[side][0], y, z + SIDES[side][2]);
                    same += other == own || other != HydrologyCaveAction.POOL_CRUST && other != HydrologyCaveAction.POOL_SOURCE ? 1 : 0;
                }
                lonely += same == 0 ? 1 : 0;
            }
            int area = crust + open;
            assertTrue("a lake of " + area, area > 500);
            assertEquals("cover " + cover, cover, (double) crust / area, 0.2D);
            assertTrue(lonely + " cells differ from all four neighbours", lonely * 50 < area);
        }
    }

    @Test
    public void aCutLakeSpreadsOverUnevenFloorAndStaysSealed() {
        TestCave cave = lakeBed();
        CavePolicies natural = policies(lake().setCut(0).setMinArea(1));
        cave.policy(natural.at(biome, null));
        int dips = columns(fill(cave, natural, 1D, 0, 0));
        CavePolicies cut = policies(lake());
        cave.policy(cut.at(biome, null));
        RecordedCells written = fill(cave, cut, 1D, 0, 0);
        assertTrue("dips alone " + dips + ", cut " + columns(written), columns(written) > 500 && columns(written) > 2 * dips);
        assertTrue("a lake of radius 20 is " + widest(written) + " blocks across", widest(written) >= 32D);
        assertSealed(cave, written);
        assertFalse("banks above the water were cleared", written.of(HydrologyCaveAction.POOL_AIR).isEmpty());
        for (long cell : written.of(HydrologyCaveAction.POOL_AIR)) {
            HydrologyCaveAction under = written.action(CavePos.x(cell), CavePos.y(cell) - 1, CavePos.z(cell));
            assertTrue("only rock over the water is cleared, under it " + under,
                    under == HydrologyCaveAction.POOL_AIR || under == HydrologyCaveAction.POOL_SOURCE);
        }
        int straight = longestStraightShore(written);
        assertTrue("a shore runs straight for " + straight + " blocks", straight <= 12);
    }

    @Test
    public void aCutPoolAsksOnceForTheFluidOfABlock() {
        TestCave cave = lakeBed();
        int floor = 60;
        while (cave.voxel(8, floor, 8) != CaveVoxel.SOLID) {
            floor--;
        }
        Map<Long, Integer> asked = new HashMap<>();
        List<CavePool> flight = new CavePoolCutter(cave, policies(lake()).at(biome, null).pools(), (terrain, x, y, z) -> {
            asked.merge(CavePos.pack(x, y, z), 1, Integer::sum);
            return "water";
        }, "water", 8, 8, 14, SEED).cut(null, floor);

        assertFalse(flight.isEmpty());
        assertTrue(asked.size() > 200);
        assertEquals(Set.of(1), new TreeSet<>(asked.values()));
    }

    @Test
    public void aCutPoolNeverOpensToTheSky() {
        TestCave cave = new TestCave((x, z) -> 50, (x, z) -> shaft(x, z) ? TestCave.SURFACE : 64);
        CavePolicies policies = policies(lake().setDensity(4D));
        cave.policy(policies.at(biome, null));
        RecordedCells written = fill(cave, policies, 1D, 0, 0);
        assertTrue(columns(written) > 100);
        for (long cell : written.of(HydrologyCaveAction.POOL_SOURCE)) {
            assertFalse("water under the shaft at " + CavePos.x(cell) + "," + CavePos.z(cell), shaft(CavePos.x(cell), CavePos.z(cell)));
        }
        assertSealed(cave, written);
    }

    private static boolean shaft(int x, int z) {
        return x >= 5 && x <= 9 && z >= 4 && z <= 8;
    }

    @Test
    public void cutPoolsStandOnLevelLedgesAsWellAsOnTheLowestFloor() {
        TestCave cave = new TestCave((x, z) -> Math.floorMod(x, 26) < 13 ? 60 : 50, (x, z) -> 90);
        CavePolicies policies = policies(lake().setDensity(6D).setRadius(new KList<>(14, 14)).setMinArea(30).setMaxArea(300).setCut(2));
        cave.policy(policies.at(biome, null));
        RecordedCells written = fill(cave, policies, 1D, -1, 2);
        int ledge = 0;
        int below = 0;
        for (long cell : written.of(HydrologyCaveAction.POOL_SOURCE)) {
            if (CavePos.y(cell) == 60) {
                ledge++;
            } else if (CavePos.y(cell) == 50) {
                below++;
            }
        }
        assertTrue(ledge + " wet blocks on the ledge, " + below + " on the floor", ledge > 200 && below > 200);
        assertSealed(cave, written);
    }

    @Test
    public void unevenFloorLeavesNoPuddlesBesideACutPool() {
        TestCave cave = new TestCave((x, z) -> 50 + (int) Math.round(1.6D * CaveNoise.at(5L, x, z, 5D) + (x + z) / 24D), (x, z) -> 70);
        CavePolicies lakes = policies(lake().setDensity(0.1D).setMinArea(40).setCut(2));
        cave.policy(lakes.at(biome, null));
        List<Integer> bodies = bodies(fill(cave, lakes, 1D, -6, 6));
        assertTrue("lake surfaces " + bodies, bodies.size() > 3 && bodies.getFirst() >= 40);

        CavePolicies flights = policies(new IrisCavePoolPolicy().setDensity(2D).setRadius(new KList<>(5, 9)).setMinArea(12).setMaxArea(160)
                .setMaxDepth(3).setFreeboard(new KList<>(0, 0)).setCut(1).setSteps(4));
        cave.policy(flights.at(biome, null));
        bodies = bodies(fill(cave, flights, 1D, -2, 3));
        assertTrue("surfaces of the flights " + bodies, bodies.size() > 10 && bodies.getFirst() >= 8);
    }

    @Test
    public void aFlightOfStepsClimbsTheSlopeWithALipBetweenPools() {
        TestCave cave = new TestCave((x, z) -> 40 + Math.floorDiv(x + 16, 5), (x, z) -> 90);
        CavePolicies policies = policies(new IrisCavePoolPolicy().setDensity(8D).setRadius(new KList<>(20, 20)).setMaxArea(400).setMinArea(20)
                .setMaxDepth(2).setFreeboard(new KList<>(0, 0)).setCut(1).setSteps(4));
        cave.policy(policies.at(biome, null));
        RecordedCells written = fill(cave, policies, 1D, 0, 0);
        assertSealed(cave, written);
        Map<Integer, Integer> surfaces = new HashMap<>();
        for (long cell : written.of(HydrologyCaveAction.POOL_SOURCE)) {
            if (written.action(CavePos.x(cell), CavePos.y(cell) + 1, CavePos.z(cell)) != HydrologyCaveAction.POOL_SOURCE) {
                surfaces.merge(CavePos.y(cell), 1, Integer::sum);
            }
        }
        assertTrue("levels " + surfaces, surfaces.size() >= 4);
        for (long cell : written.of(HydrologyCaveAction.POOL_SOURCE)) {
            HydrologyCaveAction west = written.action(CavePos.x(cell) - 1, CavePos.y(cell), CavePos.z(cell));
            assertTrue("a lip holds the upper pool, found " + west, west == HydrologyCaveAction.POOL_SOURCE || west == HydrologyCaveAction.SEAL_GUARD);
        }
    }

    @Test
    public void chunkOrderNeverChangesDressedOrCutPools() {
        TestCave cave = lakeBed();
        CavePolicies policies = policies(new IrisCavePoolPolicy().setDensity(3D).setRadius(new KList<>(5, 20)).setMaxArea(900).setMinArea(8)
                .setMaxDepth(4).setCut(3).setSteps(3).setBed(palette("bed")).setRim(palette("rim")).setRimWidth(3)
                .setCrust(palette("crust")).setCrustCover(0.6D));
        cave.policies((x, y, z) -> x + z > 90 ? null : policies.at(biome, null));
        List<int[]> chunks = new ArrayList<>();
        for (int x = -2; x <= 3; x++) {
            for (int z = -2; z <= 3; z++) {
                chunks.add(new int[]{x, z});
            }
        }
        RecordedCells first = fill(cave, policies, 1D, chunks);
        assertTrue(first.cells.size() > 3000);
        assertSealed(cave, first);
        for (int round = 0; round < 3; round++) {
            Collections.shuffle(chunks, new Random(round));
            RecordedCells shuffled = fill(cave, policies, 1D, chunks);
            assertEquals(first.cells, shuffled.cells);
        }
    }

    @Test
    public void cutPoolsStayOutOfTheWayOfOtherCavesAndStructures() {
        TestCave cave = lakeBed();
        CavePolicies policies = policies(lake());
        cave.policy(policies.at(biome, null));
        for (int x = -16; x < 32; x++) {
            for (int y = 40; y <= 46; y++) {
                cave.open(x, y, 12);
            }
            cave.foreign(x, 48, 4);
        }
        RecordedCells written = fill(cave, policies, 1D, 0, 0);
        assertFalse(written.cells.isEmpty());
        assertSealed(cave, written);
        cave.structures = true;
        assertTrue("a cut pool needs ground no structure wants", fill(cave, policies, 1D, 0, 0).cells.isEmpty());
    }

    private static boolean crustedOrWet(HydrologyCaveCell cell) {
        return cell != null && (cell.action() == HydrologyCaveAction.POOL_SOURCE || cell.action() == HydrologyCaveAction.POOL_CRUST);
    }

    /** Fluid and crust touch only fluid, crust or solid cells at their sides and below. */
    private static void assertSealed(CarvedTerrain cave, RecordedCells written) {
        for (Map.Entry<Long, HydrologyCaveCell> entry : written.cells.entrySet()) {
            if (!crustedOrWet(entry.getValue())) {
                continue;
            }
            for (int[] side : SIDES) {
                int x = CavePos.x(entry.getKey()) + side[0];
                int y = CavePos.y(entry.getKey()) + side[1];
                int z = CavePos.z(entry.getKey()) + side[2];
                HydrologyCaveCell beside = written.at(x, y, z);
                boolean solid = beside == null ? cave.voxel(x, y, z) == CaveVoxel.SOLID : !beside.carves() || beside.isWet();
                assertTrue(entry.getValue() + " at " + CavePos.x(entry.getKey()) + "," + CavePos.y(entry.getKey()) + "," + CavePos.z(entry.getKey())
                        + " leaks to " + beside + " at " + x + "," + y + "," + z, solid);
            }
        }
    }

    private static int longestStraightShore(RecordedCells written) {
        Set<Long> top = new TreeSet<>();
        for (long cell : written.of(HydrologyCaveAction.POOL_SOURCE)) {
            if (written.action(CavePos.x(cell), CavePos.y(cell) + 1, CavePos.z(cell)) != HydrologyCaveAction.POOL_SOURCE) {
                top.add(CavePos.pack(CavePos.x(cell), 0, CavePos.z(cell)));
            }
        }
        int longest = 0;
        for (long cell : top) {
            for (int side = 0; side < 4; side++) {
                int run = 0;
                int x = CavePos.x(cell);
                int z = CavePos.z(cell);
                while (top.contains(CavePos.pack(x, 0, z)) && !top.contains(CavePos.pack(x + SIDES[side][0], 0, z + SIDES[side][2]))) {
                    run++;
                    x += SIDES[side][2] == 0 ? 0 : 1;
                    z += SIDES[side][0] == 0 ? 0 : 1;
                }
                longest = Math.max(longest, run);
            }
        }
        return longest;
    }

    private static double widest(RecordedCells written) {
        long[] wet = written.of(HydrologyCaveAction.POOL_SOURCE).stream().mapToLong(Long::longValue).toArray();
        double widest = 0D;
        for (long from : wet) {
            for (long to : wet) {
                widest = Math.max(widest, Math.hypot(CavePos.x(to) - CavePos.x(from), CavePos.z(to) - CavePos.z(from)));
            }
        }
        return widest;
    }

    /** Surface in blocks of every separate body of water, smallest first. */
    private static List<Integer> bodies(RecordedCells written) {
        Set<Long> open = new TreeSet<>(written.of(HydrologyCaveAction.POOL_SOURCE));
        List<Integer> bodies = new ArrayList<>();
        while (!open.isEmpty()) {
            List<Long> body = new ArrayList<>(List.of(open.iterator().next()));
            open.remove(body.getFirst());
            Set<Long> columns = new TreeSet<>();
            for (int index = 0; index < body.size(); index++) {
                long cell = body.get(index);
                columns.add(CavePos.pack(CavePos.x(cell), 0, CavePos.z(cell)));
                for (int[] side : TOUCHING) {
                    long next = CavePos.pack(CavePos.x(cell) + side[0], CavePos.y(cell) + side[1], CavePos.z(cell) + side[2]);
                    if (open.remove(next)) {
                        body.add(next);
                    }
                }
            }
            bodies.add(columns.size());
        }
        Collections.sort(bodies);
        return bodies;
    }

    private static int columns(RecordedCells written) {
        Set<Long> columns = new TreeSet<>();
        for (long cell : written.of(Set.of(HydrologyCaveAction.POOL_SOURCE, HydrologyCaveAction.POOL_CRUST))) {
            columns.add(CavePos.pack(CavePos.x(cell), 0, CavePos.z(cell)));
        }
        return columns.size();
    }

    private static long count(RecordedCells written, java.util.function.IntPredicate column) {
        return written.of(HydrologyCaveAction.POOL_SOURCE).stream().filter(cell -> column.test(CavePos.x(cell))).count();
    }

    /** A flat cave floor with a round bowl in every 12 by 12 blocks. */
    private static TestCave bowls() {
        return new TestCave((x, z) -> {
            double dx = Math.floorMod(x, 12) - 5.5D;
            double dz = Math.floorMod(z, 12) - 5.5D;
            return 50 - (int) Math.max(0D, 3.4D - Math.sqrt(dx * dx + dz * dz) * 0.8D);
        }, (x, z) -> 60);
    }

    /** A rolling cave floor that rises and falls by a few blocks. */
    private static TestCave lakeBed() {
        return new TestCave((x, z) -> 50 + (int) Math.round(1.3D * CaveNoise.at(5L, x, z, 14D)), (x, z) -> 64);
    }

    private static IrisCavePoolPolicy lake() {
        return new IrisCavePoolPolicy().setDensity(1D).setRadius(new KList<>(20, 20)).setMinArea(100).setMaxArea(1600).setMaxDepth(5)
                .setFreeboard(new KList<>(0, 0)).setCut(3);
    }

    private final IrisBiome biome = new IrisBiome();

    private CavePolicies policies(IrisCavePoolPolicy pools) {
        biome.setHydrologyPolicy(new IrisHydrologyPolicy().setCavePools(pools));
        IrisDimension dimension = new IrisDimension();
        dimension.setHydrology(new IrisHydrology().setEnabled(true));
        return CavePolicies.compile(settings(0D), dimension, List.of(), List.of(biome), null);
    }

    private static RecordedCells fill(TestCave cave, CavePolicies policies, double density, int from, int to) {
        List<int[]> chunks = new ArrayList<>();
        for (int x = from; x <= to; x++) {
            for (int z = from; z <= to; z++) {
                chunks.add(new int[]{x, z});
            }
        }
        return fill(cave, policies, density, chunks);
    }

    private static RecordedCells fill(TestCave cave, CavePolicies policies, double density, List<int[]> chunks) {
        RecordedCells written = new RecordedCells();
        CavePoolFiller filler = new CavePoolFiller(settings(density), policies, FIRST, 0);
        for (int[] chunk : chunks) {
            filler.fill(chunk[0], chunk[1], () -> cave, written.writer, SEED);
        }
        return written;
    }

    private static HydrologySettings settings(double density) {
        IrisHydrology config = new IrisHydrology().setEnabled(true);
        config.getUnderground().getCavePools().setDensity(density).setFreeboard(new KList<>(0, 0));
        return HydrologySettings.compile(config, SEED, 63, 0, 384);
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
