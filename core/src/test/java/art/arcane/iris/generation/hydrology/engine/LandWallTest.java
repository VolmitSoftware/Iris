package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.hydrology.grid.ClosedGround;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.grid.HydrologyTerrainSource;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.testsupport.BoxLand;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashSet;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class LandWallTest {
    private static final int BORDER = 48;
    /** Squares along one side of the area in the comparison. */
    private static final int SIDE = 96;
    private static final float WIDEST = 18f;
    private static final HydrologyTerrainSource DRY = (xs, zs, out, baseOnly) -> Arrays.fill(out.ocean(), false);

    @Test
    public void theLandItsBendAndHalfARiverBesideItAreClosed() {
        LandPlan land = new BoxLand(BORDER, new BoxLand.Box(100, -50, 700, 300));
        LandWall wall = new LandWall(land, DRY, WIDEST);
        for (int z = -400; z <= 700; z += 3) {
            for (int x = -300; x <= 1100; x += 3) {
                double away = Math.hypot(Math.max(0, Math.max(100 - x, x - 700)), Math.max(0, Math.max(-50 - z, z - 300)));
                if (away <= BORDER + WIDEST) {
                    assertTrue(x + "," + z, wall.contains(x, z));
                } else if (away > BORDER + WIDEST + 2.9D * ClosedGround.SQUARE) {
                    assertFalse(x + "," + z, wall.contains(x, z));
                }
            }
        }
    }

    @Test
    public void groundThatTheLandShutsInIsClosedUnlessItHasASea() {
        LandPlan land = ring(3800, 700);
        HydrologyTerrainSource sea = (xs, zs, out, baseOnly) -> {
            for (int index = 0; index < xs.length; index++) {
                out.ocean()[index] = Math.hypot(xs[index] - 4100, zs[index] - 1000) < 100D;
            }
        };
        assertTrue(new LandWall(land, DRY, WIDEST).contains(4150, 1050));
        assertFalse(new LandWall(land, sea, WIDEST).contains(4150, 1050));
        assertFalse(new LandWall(land, DRY, WIDEST).contains(3000, 1050));
    }

    @Test
    public void theAnswerIsTheSameWhicheverPlaceIsAskedFirst() {
        LandPlan land = ring(3800, 3900);
        LandWall forward = new LandWall(land, DRY, WIDEST);
        LandWall backward = new LandWall(land, DRY, WIDEST);
        int side = 160;
        boolean[] first = new boolean[side * side];
        for (int index = 0; index < first.length; index++) {
            first[index] = forward.contains(index % side * 32 + 1500, index / side * 32 + 1500);
        }
        for (int index = first.length - 1; index >= 0; index--) {
            int x = index % side * 32 + 1500;
            int z = index / side * 32 + 1500;
            assertEquals(x + "," + z, first[index], backward.contains(x, z));
        }
        assertTrue("the pocket lies across four sheets", forward.contains(4060, 4130) && forward.contains(4130, 4060));
    }

    @Test
    public void aBoxOfColumnsTouchesTheWallAlsoBetweenItsCorners() {
        LandWall wall = new LandWall(new BoxLand(16, new BoxLand.Box(1000, 1000, 1010, 1010)), DRY, 1f);
        assertTrue(wall.touches(0, 0, 2000, 2000));
        assertFalse(wall.touches(0, 0, 900, 2000));
        assertFalse(ClosedGround.NONE.touches(0, 0, 2000, 2000));
    }

    @Test
    public void nothingOpensThatTheExactBorderCloses() {
        HydrologyTerrainSource ponds = (xs, zs, out, baseOnly) -> {
            for (int index = 0; index < xs.length; index++) {
                out.ocean()[index] = Math.floorMod(xs[index] / 64 * 31 + zs[index] / 64 * 17, 211) == 0;
            }
        };
        int closed = 0;
        int more = 0;
        int pockets = 0;
        for (int seed = 1; seed <= 6; seed++) {
            LandPlan land = walls(new Random(seed), seed % 2 == 0 ? 96 : 24);
            LandWall wall = new LandWall(land, ponds, WIDEST);
            BitSet near = nearTheExactBorder(land);
            BitSet exact = withPockets(near, ponds);
            pockets += exact.cardinality() - near.cardinality();
            for (int square = 0; square < SIDE * SIDE; square++) {
                boolean now = wall.contains(square % SIDE * ClosedGround.SQUARE, square / SIDE * ClosedGround.SQUARE);
                assertTrue("seed " + seed + " square " + square % SIDE + "," + square / SIDE, now || !exact.get(square));
                closed += exact.get(square) ? 1 : 0;
                more += now && !exact.get(square) ? 1 : 0;
            }
        }
        assertTrue("shut in " + pockets, pockets > 50);
        assertTrue(more + " more than " + closed, more * 10 < closed);
    }

    @Test
    public void theFirstQuestionReadsOnlyTheGroundAroundAndMeasuresNoBorder() {
        Set<Long> tiles = new HashSet<>();
        LandPlan land = mock(LandPlan.class, call -> switch (call.getMethod().getName()) {
            case "border" -> 96;
            case "touches" -> {
                tiles.add((long) Math.floorDiv(call.<Integer>getArgument(0), 64) << 32 | Math.floorDiv(call.<Integer>getArgument(1), 64) & 0xFFFFFFFFL);
                yield false;
            }
            default -> throw new AssertionError(call.toString());
        });
        assertFalse(new LandWall(land, DRY, WIDEST).contains(100, 100));
        assertTrue("tiles of 64 blocks: " + tiles.size(), tiles.size() < 2500);
    }

    @Test
    public void callersOfTheSamePlaceShareItsWork() throws Exception {
        List<Thread> callers = new ArrayList<>();
        AtomicInteger samples = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(3);
        HydrologyTerrainSource slow = (xs, zs, out, baseOnly) -> {
            samples.incrementAndGet();
            long end = System.nanoTime() + 5_000_000_000L;
            while (samples.get() == 1 && callers.stream().filter(caller -> caller.getState() == Thread.State.BLOCKED
                    || caller.getState() == Thread.State.WAITING).count() < 2 && System.nanoTime() < end) {
                Thread.onSpinWait();
            }
        };
        LandWall wall = new LandWall(ring(3800, 700), slow, WIDEST);
        AtomicInteger closed = new AtomicInteger();
        for (int caller = 0; caller < 3; caller++) {
            callers.add(new Thread(() -> {
                started.countDown();
                while (started.getCount() > 0) {
                    Thread.onSpinWait();
                }
                closed.addAndGet(wall.contains(4150, 1050) ? 1 : 0);
            }));
        }
        callers.forEach(Thread::start);
        for (Thread caller : callers) {
            caller.join(20_000L);
        }
        assertEquals(3, closed.get());
        assertEquals(1, samples.get());
    }

    /** Long strips of land without order, and frames of land around open ground. */
    private static LandPlan walls(Random random, int border) {
        List<BoxLand.Box> boxes = new ArrayList<>();
        for (int strip = 0; strip < 12; strip++) {
            int x = 600 + random.nextInt(4000);
            int z = 600 + random.nextInt(4000);
            boolean along = random.nextBoolean();
            boxes.add(new BoxLand.Box(x, z, x + 4 + random.nextInt(along ? 1200 : 40), z + 4 + random.nextInt(along ? 40 : 1200)));
        }
        for (int frame = 0; frame < 4; frame++) {
            int x = 600 + random.nextInt(2800);
            int z = 600 + random.nextInt(2800);
            int width = 700 + random.nextInt(1500);
            int depth = 700 + random.nextInt(1500);
            boxes.add(new BoxLand.Box(x, z, x + width, z + 8));
            boxes.add(new BoxLand.Box(x, z + depth, x + width, z + depth + 8));
            boxes.add(new BoxLand.Box(x, z, x + 8, z + depth));
            boxes.add(new BoxLand.Box(x + width, z, x + width + 8, z + depth));
        }
        return new BoxLand(border, boxes.toArray(BoxLand.Box[]::new));
    }

    /** The squares with a chunk whose ground bends, or that lies beside one by the width of the widest river. */
    private static BitSet nearTheExactBorder(LandPlan land) {
        int margin = Math.ceilDiv((int) WIDEST, 16);
        BitSet near = new BitSet(SIDE * SIDE);
        for (int chunkZ = 0; chunkZ < SIDE * 4; chunkZ++) {
            for (int chunkX = 0; chunkX < SIDE * 4; chunkX++) {
                if (land.reach(chunkX - 2, chunkZ - 2) == LandPlan.Reach.IRIS) {
                    continue;
                }
                for (int z = Math.max(0, chunkZ - margin) / 4; z <= Math.min(SIDE - 1, (chunkZ + margin) / 4); z++) {
                    near.set(z * SIDE + Math.max(0, chunkX - margin) / 4, z * SIDE + Math.min(SIDE - 1, (chunkX + margin) / 4) + 1);
                }
            }
        }
        return near;
    }

    private static BitSet withPockets(BitSet near, HydrologyTerrainSource sea) {
        BitSet closed = (BitSet) near.clone();
        BitSet seen = (BitSet) near.clone();
        for (int start = seen.nextClearBit(0); start < SIDE * SIDE; start = seen.nextClearBit(start + 1)) {
            List<Integer> part = new ArrayList<>(List.of(start));
            seen.set(start);
            boolean open = false;
            for (int index = 0; index < part.size(); index++) {
                int x = part.get(index) % SIDE;
                int z = part.get(index) / SIDE;
                open |= x == 0 || z == 0 || x == SIDE - 1 || z == SIDE - 1;
                for (int next : around(x, z)) {
                    if (!seen.get(next)) {
                        seen.set(next);
                        part.add(next);
                    }
                }
            }
            HydrologySampleBuffer samples = new HydrologySampleBuffer(part.size());
            sea.sample(part.stream().mapToInt(square -> square % SIDE * 64).toArray(), part.stream().mapToInt(square -> square / SIDE * 64).toArray(), samples, true);
            for (int index = 0; index < part.size(); index++) {
                open |= samples.ocean()[index];
            }
            if (!open && width(part, square -> square % SIDE) < 64 && width(part, square -> square / SIDE) < 64) {
                part.forEach(closed::set);
            }
        }
        return closed;
    }

    private static int width(List<Integer> squares, IntUnaryOperator axis) {
        IntSummaryStatistics places = squares.stream().mapToInt(axis::applyAsInt).summaryStatistics();
        return places.getMax() - places.getMin();
    }

    /** The neighbours of a square that lie in the area. */
    private static int[] around(int x, int z) {
        return IntStream.of(x > 0 ? z * SIDE + x - 1 : -1, x < SIDE - 1 ? z * SIDE + x + 1 : -1, z > 0 ? (z - 1) * SIDE + x : -1,
                z < SIDE - 1 ? (z + 1) * SIDE + x : -1).filter(square -> square >= 0).toArray();
    }

    /** Four boxes around open ground of 600 by 600 blocks. */
    private static LandPlan ring(int x, int z) {
        return new BoxLand(BORDER, new BoxLand.Box(x - 60, z - 60, x + 660, z - 1), new BoxLand.Box(x - 60, z + 601, x + 660, z + 660),
                new BoxLand.Box(x - 60, z - 60, x - 1, z + 660), new BoxLand.Box(x + 601, z - 60, x + 660, z + 660));
    }
}
