package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntBinaryOperator;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The ground where lands of other dimensions touch each other, over made-up hills. */
public class LandMeetingTest {
    private static final int SEA = 62;
    private static final int TOP = 320;
    private static final int SIZE = 320;
    private static final int FROM = -SIZE / 2;
    private static final int BORDER = 96;
    /** A step that a player walks around. */
    private static final int WALL = 6;
    private static final LandDimension HILLS = LandDimension.load(new SampleHills(), SampleHills.DIMENSION, LandDimension.NORMAL, 1L);

    @Test
    public void twoLandsMeetWithoutWater() {
        assertMeet("60 apart", new Scene(LandMeetingTest::halves, land(LandMeetingTest::hills), land((x, z) -> hills(z, x) + 60)), 0D);
        assertMeet("94 apart", new Scene(LandMeetingTest::halves, land(LandMeetingTest::hills), land((x, z) -> 160)), 0D);
        assertMeet("steep hills", new Scene(LandMeetingTest::halves, land(LandMeetingTest::steep), land((x, z) -> 160)), 0D);
    }

    @Test
    public void theOtherLandGoesTheWholeWayBesideWater() {
        assertMeet("lakes", new Scene(LandMeetingTest::halves, lakes(), land((x, z) -> hills(z, x) + 60)), 0D);
        assertMeet("lakes in the high land", new Scene(LandMeetingTest::halves, land((x, z) -> hills(z, x) - 40), lakes()), 0D);
        assertMeet("a coast", new Scene(LandMeetingTest::halves, coast(), land((x, z) -> 159)), 0D);
    }

    /** Both have water at the border. Away from it nothing is left, and the sea of both is the same. */
    @Test
    public void onlyWaterOnBothSidesLeavesAStep() {
        Scene scene = new Scene(LandMeetingTest::halves, lakes(), land((x, z) -> lakeFloor(x + 12, z) + 40, (x, z) -> lakeSurface(x + 12, z) + 40));
        List<Integer> steps = scene.steps((x, z) -> scene.isNearWater(x, z, 12) ? 0 : 1);
        assertTrue("only " + steps.size(), steps.size() > 100);
        assertTrue(share(steps) + " of " + steps.size(), share(steps) < 0.02D);
    }

    @Test
    public void threeLandsMeetInOnePoint() {
        assertMeet("three", new Scene(LandMeetingTest::thirds, land(LandMeetingTest::hills), land((x, z) -> hills(z, x) + 40), land((x, z) -> hills(x + 90, z) + 80)), 0D);
        assertMeet("three with lakes", new Scene(LandMeetingTest::thirds, lakes(), land((x, z) -> hills(z, x) + 40), land((x, z) -> hills(x + 90, z) + 80)), 0.01D);
    }

    /** Iris follows the final ground, so two lands meet beside it as anywhere else. */
    @Test
    public void twoLandsMeetBesideIris() {
        assertMeet("Iris", new Scene((x, z) -> thirds(x, z) - 1, coast(), land((x, z) -> 159)), 0D);
    }

    @Test
    public void theOrderDoesNotMatter() {
        Heights[] heights = {lakes(), land((x, z) -> hills(z, x) + 40), land((x, z) -> hills(x + 90, z) + 80)};
        Scene expected = new Scene(LandMeetingTest::thirds, heights);
        Scene found = new Scene(LandMeetingTest::thirds, heights);
        List<int[]> places = new ArrayList<>(IntStream.range(0, 4000).mapToObj(place -> new int[]{place % 63 * 5 + FROM, place / 63 * 5 + FROM}).toList());
        Map<int[], Integer> shifts = new HashMap<>();
        places.forEach(place -> shifts.put(place, expected.shift(place[0], place[1])));
        Collections.shuffle(places, new Random(3L));
        places.parallelStream().forEach(place -> assertEquals(place[0] + " " + place[1], (int) shifts.get(place), found.shift(place[0], place[1])));
    }

    /** Any change to this number moves the ground of worlds that exist. */
    @Test
    public void theShiftsStayTheSame() {
        Scene scene = new Scene((x, z) -> thirds(x, z) - 1, coast(), land((x, z) -> hills(z, x) + 60), land((x, z) -> 159));
        int hash = 0;
        for (int x = FROM; x < FROM + SIZE; x++) {
            for (int z = FROM; z < FROM + SIZE; z++) {
                hash = 31 * hash + scene.shift(x, z);
            }
        }
        assertEquals(1812554091, hash);
    }

    @Test
    public void landsThatAreNotThereCostNothing() {
        Heights low = lakes();
        Heights high = land((x, z) -> hills(z, x) + 60);
        assertEquals(new Scene(LandMeetingTest::halves, low, high).ownerLookups(),
                new Scene(LandMeetingTest::halves, low, high, high, high, high).ownerLookups());
    }

    /** What moves the ground stays inside the border and never makes a step of its own. */
    private static void assertMeet(String name, Scene scene, double most) {
        List<Integer> steps = scene.steps((x, z) -> 1);
        assertTrue(name + " met " + steps.size(), steps.size() > 200);
        for (int x = FROM; x < FROM + SIZE - 1; x++) {
            for (int z = FROM; z < FROM + SIZE - 1; z++) {
                if (scene.isWet(x, z) || scene.plan.distance(x, z) > BORDER) {
                    assertEquals(name + " at " + x + " " + z, 0, scene.shift(x, z));
                }
                if (scene.owner(x, z) != LandPlan.IRIS) {
                    assertTrue(name + " at " + x + " " + z, scene.owner(x, z) != scene.owner(x + 1, z) || Math.abs(scene.shift(x, z) - scene.shift(x + 1, z)) <= 1);
                    assertTrue(name + " at " + x + " " + z, scene.owner(x, z) != scene.owner(x, z + 1) || Math.abs(scene.shift(x, z) - scene.shift(x, z + 1)) <= 1);
                }
            }
        }
        assertTrue(name + ": " + share(steps) + " of " + steps.size() + ", highest " + steps.stream().mapToInt(Integer::intValue).max().orElseThrow(),
                share(steps) <= most);
    }

    private static double share(List<Integer> steps) {
        return steps.stream().filter(step -> step > WALL).count() / (double) steps.size();
    }

    private static int halves(int x, int z) {
        return x < 12 * Math.sin(z / 19D) ? 0 : 1;
    }

    private static int thirds(int x, int z) {
        double angle = Math.atan2(z, x) + 0.3D * Math.sin(Math.hypot(x, z) / 25D);
        return Math.floorMod((int) Math.floor(angle / (2D * Math.PI / 3D)), 3);
    }

    private static int hills(int x, int z) {
        return (int) Math.round(96 + 14 * Math.sin(x / 41D) * Math.cos(z / 33D) + 5 * Math.sin((x + z) / 13D));
    }

    /** Hills that rise by up to 40 blocks over 30, with terraces of 5 blocks. */
    private static int steep(int x, int z) {
        return (int) Math.floor((100 + 34 * Math.sin(z / 17D) + 8 * Math.sin(x / 23D)) / 5D) * 5;
    }

    private static Heights lakes() {
        return land(LandMeetingTest::lakeFloor, LandMeetingTest::lakeSurface);
    }

    /** Round lakes at Y 100 every 80 blocks along the border, in a shore as high as their water. */
    private static double lake(int x, int z) {
        return Math.hypot(x + 10, Math.floorMod(z, 80) - 40) - 14D;
    }

    private static int lakeFloor(int x, int z) {
        double shore = lake(x, z);
        return shore < 0D ? 96 : (int) Math.round(101 + (hills(x, z) + 4 - 101) * Math.min(shore / 20D, 1D));
    }

    private static int lakeSurface(int x, int z) {
        return lake(x, z) < 0D ? 101 : lakeFloor(x, z);
    }

    /** A bay of the sea in the middle of the border. */
    private static Heights coast() {
        IntBinaryOperator floor = (x, z) -> (int) Math.round(Math.clamp(64 + (Math.abs(z + 20 * Math.sin(x / 30D)) - 50) * 0.35D, 48, 90));
        return land(floor, (x, z) -> Math.max(floor.applyAsInt(x, z), SEA + 1));
    }

    private static Heights land(IntBinaryOperator floor) {
        return land(floor, floor);
    }

    private static Heights land(IntBinaryOperator floor, IntBinaryOperator surface) {
        return new Heights(floor, surface, new ConcurrentHashMap<>());
    }

    /** Both by the first free Y. */
    private record Heights(IntBinaryOperator floor, IntBinaryOperator surface, Map<Long, LandHeights> made) {
        private LandHeights of(int chunkX, int chunkZ) {
            return made.computeIfAbsent((long) chunkX << 32 | chunkZ & 0xFFFFFFFFL, key -> {
                short[] floors = new short[256];
                short[] surfaces = new short[256];
                for (int column = 0; column < 256; column++) {
                    floors[column] = (short) floor.applyAsInt(chunkX * 16 + column / 16, chunkZ * 16 + column % 16);
                    surfaces[column] = (short) surface.applyAsInt(chunkX * 16 + column / 16, chunkZ * 16 + column % 16);
                }
                return new LandHeights(floors, surfaces);
            });
        }
    }

    private static final class Scene {
        private final MemoryBudget budget = new MemoryBudget(() -> Long.MAX_VALUE);
        private final LandRegions regions;
        private final LandGrounds grounds;
        private final RegionPlan plan;
        private final Heights[] heights;

        /** @param owners the number of the land of each column, or -1 for Iris */
        private Scene(IntBinaryOperator owners, Heights... heights) {
            this.heights = heights;
            IrisRegion own = new IrisRegion();
            List<IrisRegion> withLand = new ArrayList<>();
            List<Land> lands = new ArrayList<>();
            for (int land = 0; land < heights.length; land++) {
                IrisRegion region = new IrisRegion();
                region.setLoadKey("land" + land);
                withLand.add(region.setLand(new IrisRegionLand().setDimension("land" + land).setBend(0.5D).setBorder(BORDER)));
                lands.add(new Land(land, "land" + land, HILLS, 0));
            }
            ProceduralStream<IrisRegion> picked = ProceduralStream.of((x, z) -> {
                int owner = owners.applyAsInt((int) Math.floor(x), (int) Math.floor(z));
                return owner < 0 ? own : withLand.get(owner);
            }, Interpolated.of(region -> 0D, value -> own));
            regions = new LandRegions(new LandRegions.Options(null, null, null, picked, withLand, LandRegions.BareRegion.create(), budget));
            grounds = new LandGrounds(lands, regions, (land, chunkX, chunkZ) -> heights[land].of(chunkX, chunkZ), (x, z) -> 80D, SEA, TOP);
            plan = new RegionPlan(regions, owners(), grounds, budget);
        }

        private int[] owners() {
            return IntStream.range(0, heights.length).toArray();
        }

        /** How often the shifts of a chunk at the border ask who owns a column. */
        private int ownerLookups() {
            AtomicInteger lookups = new AtomicInteger();
            LandPlan counted = (LandPlan) Proxy.newProxyInstance(LandPlan.class.getClassLoader(), new Class<?>[]{LandPlan.class}, (proxy, method, arguments) -> {
                lookups.addAndGet(method.getName().equals("owner") ? 1 : 0);
                return method.invoke(plan, arguments);
            });
            LandDistances distances = new LandDistances(regions, owners(), BORDER, budget);
            LandLimits limits = new LandLimits(plan, grounds);
            LandShifts shifts = new LandShifts(counted, distances, new LandDifferences(plan, distances, grounds, budget),
                    new LandMeetings(plan, distances, grounds, limits, budget), limits, grounds, budget);
            int shift = 0;
            for (int z = 0; z < 16; z++) {
                shift += Math.abs(shifts.at(15, z));
            }
            assertTrue(shift > 0);
            return lookups.get();
        }

        private int owner(int x, int z) {
            return plan.owner(x, z);
        }

        private int shift(int x, int z) {
            return owner(x, z) == LandPlan.IRIS ? 0 : plan.shift(x, z);
        }

        private boolean isWet(int x, int z) {
            int owner = owner(x, z);
            return owner != LandPlan.IRIS && heights[owner].surface.applyAsInt(x, z) > heights[owner].floor.applyAsInt(x, z);
        }

        private boolean isNearWater(int x, int z, int blocks) {
            for (int apart = 0; apart < (2 * blocks + 1) * (2 * blocks + 1); apart++) {
                if (isWet(x + apart / (2 * blocks + 1) - blocks, z + apart % (2 * blocks + 1) - blocks)) {
                    return true;
                }
            }
            return false;
        }

        /** The Y of the highest block, which is water in a lake. */
        private int top(int x, int z) {
            return (isWet(x, z) ? heights[owner(x, z)].surface : heights[owner(x, z)].floor).applyAsInt(x, z) - 1 + shift(x, z);
        }

        /** How far the columns on both sides of every border between lands lie apart, without what the taller one has as a cliff itself. */
        private List<Integer> steps(IntBinaryOperator counts) {
            List<Integer> steps = new ArrayList<>();
            for (int x = FROM; x < FROM + SIZE - 1; x++) {
                for (int z = FROM; z < FROM + SIZE - 1; z++) {
                    for (int side = 0; side < 2; side++) {
                        int otherX = x + 1 - side;
                        int otherZ = z + side;
                        if (owner(x, z) != LandPlan.IRIS && owner(otherX, otherZ) != LandPlan.IRIS && owner(x, z) != owner(otherX, otherZ)
                                && counts.applyAsInt(x, z) > 0) {
                            steps.add(Math.abs(top(x, z) - top(otherX, otherZ)));
                        }
                    }
                }
            }
            return steps;
        }
    }
}
