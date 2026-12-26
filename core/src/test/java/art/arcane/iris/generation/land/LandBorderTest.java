package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The ground on both sides of a border over made-up heights: hills with cliffs, a sea, and lakes of every size above the
 * sea, many of them right at the border.
 */
public class LandBorderTest {
    private static final int SEA = 62;
    private static final int TOP = 320;
    private static final int FROM = -170;
    private static final int SIZE = 340;
    private static final int EMPTY = -64;
    private static final Map<Case, Ground> GROUNDS = new HashMap<>();
    private static final Map<Long, LandHeights> HEIGHTS = new ConcurrentHashMap<>();
    private static final LandDimension HILLS = LandDimension.load(new SampleHills(), SampleHills.DIMENSION, LandDimension.NORMAL, 1L);

    @Test
    public void neighboursInTheLandMoveAlmostTheSame() {
        for (Case setting : cases()) {
            Ground ground = GROUNDS.computeIfAbsent(setting, Ground::new);
            ground.eachPair((x, z, otherX, otherZ) -> {
                if (ground.isLand(x, z) && ground.isLand(otherX, otherZ) && !ground.isEmpty(x, z) && !ground.isEmpty(otherX, otherZ)) {
                    assertTrue(setting + " at " + x + " " + z + ": " + ground.shift(x, z) + " beside " + ground.shift(otherX, otherZ),
                            Math.abs(ground.shift(x, z) - ground.shift(otherX, otherZ)) <= 1);
                }
            });
        }
    }

    @Test
    public void noStepIsLeftAtTheBorder() {
        for (Case setting : cases()) {
            Ground ground = GROUNDS.computeIfAbsent(setting, Ground::new);
            int[] met = new int[1];
            ground.eachPair((x, z, otherX, otherZ) -> {
                if (ground.isLand(x, z) == ground.isLand(otherX, otherZ)) {
                    return;
                }
                int landX = ground.isLand(x, z) ? x : otherX;
                int landZ = ground.isLand(x, z) ? z : otherZ;
                if (ground.isEmpty(landX, landZ) || nearWater(landX, landZ)) {
                    return;
                }
                met[0]++;
                int step = Math.abs(ground.of(x, z) - ground.of(otherX, otherZ));
                int cliff = cliff(ground, ground.isLand(x, z) ? otherX : x, ground.isLand(x, z) ? otherZ : z);
                assertTrue(setting + " at " + landX + " " + landZ + ": " + step, step <= Math.max(2, cliff));
            });
            assertTrue(met[0] > 300);
        }
    }

    /** The columns right at the border follow the land. Those behind them end in a wall only where the land has a cliff too. */
    @Test
    public void noWallStandsBehindTheBorder() {
        for (Case setting : cases()) {
            Ground ground = GROUNDS.computeIfAbsent(setting, Ground::new);
            int[] met = new int[1];
            ground.eachPair((x, z, otherX, otherZ) -> {
                if (ground.isLand(x, z) || ground.isLand(otherX, otherZ) || ground.touchesLand(x, z) == ground.touchesLand(otherX, otherZ)
                        || nearWater(x, z) || nearWater(otherX, otherZ)) {
                    return;
                }
                met[0]++;
                double own = Math.abs(iris(setting.above, x, z) - iris(setting.above, otherX, otherZ));
                int step = Math.abs(ground.of(x, z) - ground.of(otherX, otherZ));
                assertTrue(setting + " at " + x + " " + z + ": " + step, step <= Math.max(own + 4D, ground.cliffNear(x, z)));
            });
            assertTrue(met[0] > 300);
        }
    }

    @Test
    public void everyLakeKeepsItsShore() {
        for (Case setting : cases()) {
            Ground ground = GROUNDS.computeIfAbsent(setting, Ground::new);
            int[] atBorder = new int[1];
            ground.eachPair((x, z, otherX, otherZ) -> {
                holds(setting, ground, x, z, otherX, otherZ, atBorder);
                holds(setting, ground, otherX, otherZ, x, z, atBorder);
            });
            assertTrue(atBorder[0] > 20);
        }
    }

    private static void holds(Case setting, Ground ground, int x, int z, int otherX, int otherZ, int[] atBorder) {
        if (!ground.isLand(x, z) || lake(x, z) == 0) {
            return;
        }
        assertEquals(0, ground.shift(x, z));
        int water = floor(x, z) + lake(x, z) - 1;
        boolean isSameLake = ground.isLand(otherX, otherZ) && lake(otherX, otherZ) > 0;
        assertTrue(setting + " at " + x + " " + z + ": water at " + water + " beside " + ground.of(otherX, otherZ),
                isSameLake || ground.of(otherX, otherZ) >= water);
        atBorder[0] += ground.isLand(otherX, otherZ) ? 0 : 1;
    }

    @Test
    public void dryGroundStaysAboveTheSeaAndBelowTheTopOfTheWorld() {
        for (Case setting : cases()) {
            Ground ground = GROUNDS.computeIfAbsent(setting, Ground::new);
            for (int x = FROM; x < FROM + SIZE; x++) {
                for (int z = FROM; z < FROM + SIZE; z++) {
                    if (ground.isLand(x, z) && !ground.isEmpty(x, z)) {
                        int before = floor(x, z) - 1;
                        assertTrue(before <= SEA ? ground.of(x, z) >= before : ground.of(x, z) > SEA);
                        assertTrue(ground.of(x, z) < TOP);
                    }
                }
            }
        }
    }

    /** The two ends of the setting: all of the way on one side. */
    @Test
    public void bendSharesTheWay() {
        Ground none = GROUNDS.computeIfAbsent(new Case(0D, 64, 30), Ground::new);
        Ground all = new Ground(new Case(1D, 64, 30));
        double irisMoves = 0D;
        double landMoves = 0D;
        for (int x = FROM; x < FROM + SIZE; x++) {
            for (int z = FROM; z < FROM + SIZE; z++) {
                assertEquals(0, none.shift(x, z));
                if (all.isLand(x, z)) {
                    landMoves += Math.abs(all.shift(x, z));
                } else {
                    irisMoves += Math.abs(none.of(x, z) - iris(30, x, z)) - Math.abs(all.of(x, z) - iris(30, x, z));
                }
            }
        }
        assertTrue(landMoves > 10_000D);
        assertTrue(irisMoves > 10_000D);
    }

    /** Between two lands each goes its own part of the way, and half of it where the setting gives neither one. */
    @Test
    public void twoLandsMeetEachOther() {
        assertMeet(0.5D, 0.5D, 20);
        assertMeet(0D, 0D, 20);
        assertMeet(1D, 0D, 40);
    }

    private static void assertMeet(double low, double high, int lowRises) {
        MemoryBudget budget = new MemoryBudget(() -> Long.MAX_VALUE);
        List<IrisRegion> withLand = List.of(land("low", low, 64), land("high", high, 64));
        ProceduralStream<IrisRegion> picked = ProceduralStream.of((x, z) -> withLand.get(x < 0D ? 0 : 1), Interpolated.of(region -> 0D, value -> withLand.getFirst()));
        LandRegions regions = new LandRegions(new LandRegions.Options(null, null, null, picked, withLand, LandRegions.BareRegion.create(), budget));
        LandHeights[] flat = {flat(100), flat(140)};
        RegionPlan plan = new RegionPlan(regions, new int[]{0, 1}, new LandGrounds(List.of(new Land(0, "low", HILLS, 0), new Land(1, "high", HILLS, 0)),
                regions, (number, chunkX, chunkZ) -> flat[number], (x, z) -> 0D, SEA, TOP), budget);
        assertEquals(lowRises, plan.shift(-1, 5));
        assertEquals(lowRises - 40, plan.shift(0, 5));
        assertEquals(0, plan.shift(-70, 5));
        assertEquals(0, plan.shift(70, 5));
    }

    private static LandHeights flat(int floor) {
        short[] floors = new short[256];
        Arrays.fill(floors, (short) floor);
        return new LandHeights(floors, floors);
    }

    @Test
    public void nothingMovesBeyondTheBorder() {
        Case setting = new Case(0.5D, 24, 40);
        Ground ground = GROUNDS.computeIfAbsent(setting, Ground::new);
        for (int x = FROM; x < FROM + SIZE; x++) {
            for (int z = FROM; z < FROM + SIZE; z++) {
                if (ground.plan.distance(x, z) > 24) {
                    assertEquals(0, ground.shift(x, z));
                    double natural = iris(40, x, z);
                    assertEquals(natural, ground.plan.irisHeight(x, z, natural), 0D);
                }
            }
        }
    }

    @Test
    public void theOrderDoesNotMatter() {
        Case setting = new Case(0.5D, 96, 60);
        int[] expected = GROUNDS.computeIfAbsent(setting, Ground::new).all();
        RegionPlan plan = plan(setting);
        int[] found = new int[expected.length];
        int[] places = IntStream.range(0, expected.length).toArray();
        Random random = new Random(2L);
        for (int place = places.length - 1; place > 0; place--) {
            int other = random.nextInt(place + 1);
            int kept = places[place];
            places[place] = places[other];
            places[other] = kept;
        }
        Arrays.stream(places).parallel().forEach(place -> found[place] = value(plan, setting, FROM + place / SIZE, FROM + place % SIZE));
        assertArrayEquals(expected, found);
    }

    /** Both sides at about the same height, Iris far above and far below, with narrow and wide borders. */
    private static List<Case> cases() {
        return List.of(new Case(0.5D, 96, 0), new Case(0.5D, 96, 60), new Case(1D, 40, 60), new Case(0.5D, 16, -50), new Case(0D, 64, 30),
                new Case(1D, 96, -50));
    }

    private static double iris(int above, int x, int z) {
        return 90 + above + 14 * Math.sin(x / 31D) + 11 * Math.cos((x + z) / 23D);
    }

    /** The first free Y above the ground: hills, terraces with cliffs of up to 9 blocks, a sea in the south and a hole into the void. */
    private static int floor(int x, int z) {
        if (x > 100 && z > 100) {
            return EMPTY;
        }
        int lake = lakeAt(x, z);
        if (lake != 0) {
            return 95 - Math.min(lake, 6);
        }
        double hills = 96 + 24 * Math.sin(x / 41D) * Math.cos(z / 33D) - Math.max(0, z - 60) * 0.8D;
        double terraces = hills > 100 ? Math.floor(hills / 9D) * 9D : hills;
        return (int) Math.round(isBesideLake(x, z) ? Math.max(terraces, 95) : terraces);
    }

    /** How deep the water of a lake above the sea is, or 0. */
    private static int lake(int x, int z) {
        return Math.min(lakeAt(x, z), 6);
    }

    /** Lakes of 1 to 13 blocks every 24 blocks north of the sea, with their water at 94. */
    private static int lakeAt(int x, int z) {
        if (z > 40 || x > 100) {
            return 0;
        }
        int size = Math.floorMod(Math.floorDiv(x, 24) * 5 + Math.floorDiv(z, 24) * 3, 7);
        double apart = Math.hypot(Math.floorMod(x, 24) - 12, Math.floorMod(z, 24) - 12);
        return apart > size ? 0 : (int) (size - apart) + 1;
    }

    private static boolean isBesideLake(int x, int z) {
        return lakeAt(x - 1, z) + lakeAt(x + 1, z) + lakeAt(x, z - 1) + lakeAt(x, z + 1) > 0;
    }

    private static boolean nearWater(int x, int z) {
        for (int apartX = -4; apartX <= 4; apartX++) {
            for (int apartZ = -4; apartZ <= 4; apartZ++) {
                if (surface(x + apartX, z + apartZ) > floor(x + apartX, z + apartZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int surface(int x, int z) {
        int floor = floor(x, z);
        return floor == EMPTY ? floor : Math.max(floor + lake(x, z), SEA + 1);
    }

    /** How far the land columns around an Iris column lie apart. */
    private static int cliff(Ground ground, int x, int z) {
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int side = 0; side < 4; side++) {
            int otherX = x + (side < 2 ? side * 2 - 1 : 0);
            int otherZ = z + (side < 2 ? 0 : side * 2 - 5);
            if (ground.isLand(otherX, otherZ) && !ground.isEmpty(otherX, otherZ)) {
                lowest = Math.min(lowest, ground.of(otherX, otherZ));
                highest = Math.max(highest, ground.of(otherX, otherZ));
            }
        }
        return highest - lowest;
    }

    private static boolean landAt(int blockX, int blockZ) {
        int cellX = Math.floorDiv(blockX, 4) * 4 + 2;
        int cellZ = Math.floorDiv(blockZ, 4) * 4 + 2;
        return Math.hypot(cellX, cellZ) < 110 + 14 * Math.sin(Math.atan2(cellZ, cellX) * 5D);
    }

    private static RegionPlan plan(Case setting) {
        IrisRegion own = new IrisRegion();
        IrisRegion land = land("land", setting.bend, setting.border);
        MemoryBudget budget = new MemoryBudget(() -> Long.MAX_VALUE);
        ProceduralStream<IrisRegion> picked = ProceduralStream.of((x, z) -> landAt((int) Math.floor(x), (int) Math.floor(z)) ? land : own,
                Interpolated.of(region -> 0D, value -> own));
        LandRegions regions = new LandRegions(new LandRegions.Options(null, null, null, picked, List.of(land), LandRegions.BareRegion.create(), budget));
        return new RegionPlan(regions, new int[]{0}, new LandGrounds(List.of(new Land(0, SampleHills.DIMENSION, HILLS, 0)), regions,
                (number, chunkX, chunkZ) -> HEIGHTS.computeIfAbsent((long) chunkX << 32 | chunkZ & 0xFFFFFFFFL, key -> heights(chunkX, chunkZ)), (x, z) -> iris(setting.above, (int) x, (int) z), SEA, TOP), budget);
    }

    private static IrisRegion land(String key, double bend, int border) {
        IrisRegion region = new IrisRegion();
        region.setLoadKey(key);
        return region.setLand(new IrisRegionLand().setDimension(SampleHills.DIMENSION).setBend(bend).setBorder(border));
    }

    private static LandHeights heights(int chunkX, int chunkZ) {
        short[] floors = new short[256];
        short[] surfaces = new short[256];
        for (int column = 0; column < 256; column++) {
            floors[column] = (short) floor(chunkX * 16 + column / 16, chunkZ * 16 + column % 16);
            surfaces[column] = (short) surface(chunkX * 16 + column / 16, chunkZ * 16 + column % 16);
        }
        return new LandHeights(floors, surfaces);
    }

    /** The shift of a land column, or the ground of an Iris column. */
    private static int value(RegionPlan plan, Case setting, int x, int z) {
        return plan.owner(x, z) == LandPlan.IRIS ? (int) Math.round(plan.irisHeight(x, z, iris(setting.above, x, z))) : plan.shift(x, z);
    }

    /** @param above how much higher Iris lies than the land, about */
    private record Case(double bend, int border, int above) {
    }

    private static final class Ground {
        private final RegionPlan plan;
        private final int[] values = new int[SIZE * SIZE];

        private Ground(Case setting) {
            plan = plan(setting);
            for (int place = 0; place < values.length; place++) {
                values[place] = value(plan, setting, FROM + place / SIZE, FROM + place % SIZE);
            }
        }

        private int[] all() {
            return values;
        }

        private boolean isLand(int x, int z) {
            return landAt(x, z);
        }

        private boolean isEmpty(int x, int z) {
            return isLand(x, z) && floor(x, z) == EMPTY;
        }

        private boolean touchesLand(int x, int z) {
            return !isLand(x, z) && (isLand(x - 1, z) || isLand(x + 1, z) || isLand(x, z - 1) || isLand(x, z + 1));
        }

        /** The highest step between land columns that are up to four blocks away. */
        private int cliffNear(int x, int z) {
            int highest = 0;
            for (int landX = x - 4; landX <= x + 4; landX++) {
                for (int landZ = z - 4; landZ <= z + 4; landZ++) {
                    if (isLand(landX, landZ) && isLand(landX + 1, landZ)) {
                        highest = Math.max(highest, Math.abs(of(landX, landZ) - of(landX + 1, landZ)));
                    }
                    if (isLand(landX, landZ) && isLand(landX, landZ + 1)) {
                        highest = Math.max(highest, Math.abs(of(landX, landZ) - of(landX, landZ + 1)));
                    }
                }
            }
            return highest;
        }

        private int shift(int x, int z) {
            return isLand(x, z) ? values[(x - FROM) * SIZE + z - FROM] : 0;
        }

        /** The Y of the highest solid block. */
        private int of(int x, int z) {
            int value = values[(x - FROM) * SIZE + z - FROM];
            return isLand(x, z) ? floor(x, z) - 1 + value : value;
        }

        private void eachPair(Pair pair) {
            for (int x = FROM; x < FROM + SIZE - 1; x++) {
                for (int z = FROM; z < FROM + SIZE - 1; z++) {
                    pair.of(x, z, x + 1, z);
                    pair.of(x, z, x, z + 1);
                }
            }
        }
    }

    @FunctionalInterface
    private interface Pair {
        void of(int x, int z, int otherX, int otherZ);
    }
}
