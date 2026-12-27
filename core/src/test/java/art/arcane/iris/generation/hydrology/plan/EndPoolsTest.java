package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.hydrology.water.EndPools;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondKind;
import art.arcane.iris.generation.hydrology.water.PondMask;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import art.arcane.iris.generation.hydrology.water.ShapedNetwork;
import art.arcane.iris.testsupport.TestBudgets;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EndPoolsTest {
    private static final long SEED = 1337L;
    private static final double BLOCKED_WEST = 560D;
    private static final double BLOCKED_EAST = 700D;

    @Test
    public void riversStoppedByBlockedGroundEndInAPool() {
        PlannedScene scene = scene(blockedValley());
        List<Reach> stopped = stopped(scene);
        assertFalse("the blocked ground stops rivers", stopped.isEmpty());
        for (Reach river : stopped) {
            int last = river.xs().length - 1;
            Pond pool = pondAt(scene, river);
            assertTrue("the river ends dry: " + river, pool != null);
            assertTrue("the river runs down into its pool " + pool + ": " + river, pool.level() <= river.grade()[last]);
            assertEquals(WaterRole.POND, scene.role(Math.round(river.xs()[last]), Math.round(river.zs()[last])));
            assertEquals(WindowKey.owning(river), WindowKey.owning(pool));
        }
    }

    @Test
    public void aPoolIsWiderThanItsRiver() {
        PlannedScene scene = scene(blockedValley());
        for (Reach river : stopped(scene)) {
            float half = river.halfWidth()[river.halfWidth().length - 1];
            assertTrue("pool of " + river, pondAt(scene, river).mask().area() > Math.PI * half * half);
        }
    }

    @Test
    public void noPoolStandsWherePondsAreBlocked() {
        PlannedScene scene = scene(blockedValley().withPondsBlocked((x, z) -> true));
        assertTrue(scene.ponds().toString(), scene.ponds().isEmpty());
    }

    @Test
    public void riversThatReachWaterGetNoPool() {
        PlannedScene scene = scene(SyntheticTerrain.valleySlope());
        Set<Long> outlets = new HashSet<>();
        for (Pond pond : scene.ponds()) {
            assertTrue("a pool of its own: " + pond, outlets.add(pond.id()) && pond.spillHeight() > pond.level());
        }
    }

    @Test
    public void aPoolKeepsClearOfWaterAndLowGround() {
        SyntheticTerrain terrain = SyntheticTerrain.flat(60D).withPit(758D, 760D, 6D, 30D);
        long[] full = {-1L};
        Pond pond = new Pond(7L, PondKind.NATURAL, 60, 57, 768, 778, 60, new PondMask(764, 777, 1, 8, 8, full), 0L, 0, "water", 768, 780);
        Reach higher = river(2L, 9L, 779f, 700f, 779f, 840f, 64, 62, 3f);

        ShapedNetwork filled = filled(terrain, List.of(pond),
                List.of(river(1L, 0L, 640f, 768f, 768f, 768f, 60, 58, 5f), higher, river(3L, 9L, 900f, 700f, 900f, 840f, 64, 62, 9f)));

        assertEquals(2, filled.ponds().size());
        Pond pool = filled.ponds().getLast();
        assertTrue(pool.toString(), pool.level() <= 58);
        assertTrue(lowestAround(pool, terrain) >= pool.level());
        assertFalse(pool.mask().overlaps(pond.mask()));
        for (int z = 740; z < 800; z++) {
            assertFalse("beside the higher river at " + z, pool.mask().contains(775, z));
        }
    }

    @Test
    public void aPoolOnASlopeSinksUntilTheLandHoldsIt() {
        SyntheticTerrain terrain = SyntheticTerrain.southSlope(200D, 0.18D);
        int ground = (int) terrain.natural(768, 768);

        ShapedNetwork filled = filled(terrain, List.of(), List.of(river(1L, 0L, 640f, 768f, 768f, 768f, ground + 3, ground + 1, 4f)));

        Pond pool = filled.ponds().getFirst();
        assertTrue("lowest ground " + lowestAround(pool, terrain) + " around " + pool, lowestAround(pool, terrain) >= pool.level());
        assertTrue(pool.toString(), pool.level() <= ground);
    }

    @Test
    public void noPoolStandsBetweenPits() {
        SyntheticTerrain terrain = SyntheticTerrain.flat(60D).withPit(752D, 752D, 14D, 30D).withPit(784D, 752D, 14D, 30D)
                .withPit(752D, 784D, 14D, 30D).withPit(784D, 784D, 14D, 30D);

        ShapedNetwork filled = filled(terrain, List.of(), List.of(river(1L, 0L, 640f, 768f, 768f, 768f, 60, 60, 12f)));

        assertTrue(filled.ponds().toString(), filled.ponds().isEmpty());
    }

    @Test
    public void aPoolIsNoCircle() {
        ShapedNetwork filled = filled(SyntheticTerrain.flat(60D), List.of(), List.of(river(1L, 0L, 640f, 768f, 768f, 768f, 60, 60, 5f)));

        PondMask mask = filled.ponds().getFirst().mask();
        float farthest = 0f;
        for (int z = mask.originZ(); z < mask.originZ() + mask.depth(); z++) {
            for (int x = mask.originX(); x < mask.originX() + mask.width(); x++) {
                farthest = mask.contains(x, z) ? Math.max(farthest, (float) Math.hypot(x - 768, z - 768)) : farthest;
            }
        }
        double round = mask.area() / (Math.PI * farthest * farthest);
        assertTrue("fills " + round + " of the circle around it", round < 0.75D);
    }

    private static ShapedNetwork filled(SyntheticTerrain terrain, List<Pond> ponds, List<Reach> reaches) {
        return new EndPools(PlannedScene.packSettings(SEED), new HeightLattice(terrain, WindowPlanner.FINE_CELL, false, TestBudgets.unbounded()))
                .fill(new WindowKey(1, 1), new ShapedNetwork(reaches, ponds), terrain::natural);
    }

    /** The lowest natural ground within three blocks of the water. */
    private static int lowestAround(Pond pool, SyntheticTerrain terrain) {
        PondMask mask = pool.mask();
        int lowest = Integer.MAX_VALUE;
        for (int z = mask.originZ() - 3; z < mask.originZ() + mask.depth() + 3; z++) {
            for (int x = mask.originX() - 3; x < mask.originX() + mask.width() + 3; x++) {
                if (mask.nearest(x, z, 3f) != null) {
                    lowest = Math.min(lowest, (int) Math.round(terrain.natural(x, z)));
                }
            }
        }
        return lowest;
    }

    private static Reach river(long id, long downstream, float fromX, float fromZ, float toX, float toZ, int fromGrade, int toGrade, float half) {
        int points = 1 + (int) Math.hypot(toX - fromX, toZ - fromZ) / 2;
        float[] xs = new float[points];
        float[] zs = new float[points];
        int[] grade = new int[points];
        float[] halfWidth = new float[points];
        float[] depth = new float[points];
        ReachStyle[] style = new ReachStyle[points];
        for (int point = 0; point < points; point++) {
            float along = point / (float) (points - 1);
            xs[point] = fromX + along * (toX - fromX);
            zs[point] = fromZ + along * (toZ - fromZ);
            grade[point] = Math.round(fromGrade + along * (toGrade - fromGrade));
            halfWidth[point] = half;
            depth[point] = 2f;
            style[point] = ReachStyle.RUN;
        }
        return new Reach(id, PlannedScene.packSettings(SEED).tiers().getFirst(), downstream, xs, zs, grade, halfWidth, depth, style, 1f);
    }

    private static SyntheticTerrain blockedValley() {
        return SyntheticTerrain.valleySlope().withStreamsBlocked((x, z) -> x >= BLOCKED_WEST && x < BLOCKED_EAST);
    }

    private static PlannedScene scene(SyntheticTerrain terrain) {
        return PlannedScene.plan(terrain, PlannedScene.packSettings(SEED), 2, 2);
    }

    /** Rivers of the scene that no other river, no sea and no window beyond the scene takes on. */
    private static List<Reach> stopped(PlannedScene scene) {
        List<Reach> stopped = new ArrayList<>();
        for (Reach reach : scene.reaches()) {
            int last = reach.xs().length - 1;
            if (reach.downstreamId() == 0L && reach.style()[last] == ReachStyle.RUN && Math.abs(reach.xs()[last] - BLOCKED_WEST) <= 2 * WindowPlanner.CELL) {
                stopped.add(reach);
            }
        }
        return stopped;
    }

    private static Pond pondAt(PlannedScene scene, Reach river) {
        for (Pond pond : scene.ponds()) {
            if (OnwardCourses.endsIn(river, pond)) {
                return pond;
            }
        }
        return null;
    }
}
