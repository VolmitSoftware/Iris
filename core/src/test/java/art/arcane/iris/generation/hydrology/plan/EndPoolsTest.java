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
    /** Low ground in the north-west, a higher river in the east, a pond in the south. */
    private static final String POOL_BESIDE_WATER = """
            ...............................
            ...............................
            ...............................
            ...............................
            ...............................
            ..........#########............
            ..........###########..........
            ..........###########..........
            ..........############.........
            ..........###########..........
            ..........############.........
            .........############..........
            ........##############.........
            ....#################..........
            ....##################.........
            ....#################..........
            ....##################.........
            ....#################..........
            .....#################.........
            .....################..........
            .....#################.........
            ......###############..........
            ......################.........
            .......##############..........
            ........###........###.........
            .........##........##..........
            ...............................
            ...............................
            ...............................
            ...............................
            ...............................
            """;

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
            assertEquals(WaterRole.POND, scene.role(pool.floorX(), pool.floorZ()));
            assertEquals(WindowKey.owning(river), WindowKey.owning(pool));
        }
    }

    @Test
    public void aPoolIsWiderThanItsRiver() {
        PlannedScene scene = scene(blockedValley());
        for (Reach river : stopped(scene)) {
            float half = river.halfWidth()[river.halfWidth().length - 1];
            assertTrue("pool of " + river, area(pondAt(scene, river)) > Math.PI * half * half);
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
        HydrologySettings settings = PlannedScene.packSettings(SEED);
        long[] full = {-1L};
        List<Pond> ponds = List.of(new Pond(7L, PondKind.NATURAL, 60, 57, 768, 778, 60, new PondMask(764, 777, 1, 8, 8, full), 0L, 0, "water", 768, 780));
        List<Reach> reaches = List.of(river(1L, 0L, 640f, 768f, 768f, 768f, 60, 58, 5f), river(2L, 9L, 779f, 700f, 779f, 840f, 64, 62, 3f),
                river(3L, 9L, 900f, 700f, 900f, 840f, 64, 62, 9f));

        ShapedNetwork filled = new EndPools(settings, new HeightLattice(terrain, WindowPlanner.FINE_CELL, false, TestBudgets.unbounded()))
                .fill(new WindowKey(1, 1), new ShapedNetwork(reaches, ponds), terrain::natural);

        assertEquals(2, filled.ponds().size());
        assertEquals(POOL_BESIDE_WATER, drawn(filled.ponds().getLast().mask()));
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

    private static String drawn(PondMask mask) {
        StringBuilder rows = new StringBuilder();
        for (int j = 0; j < mask.depth(); j++) {
            for (int i = 0; i < mask.width(); i++) {
                rows.append(mask.node(i, j) ? '#' : '.');
            }
            rows.append('\n');
        }
        return rows.toString();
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

    private static int area(Pond pond) {
        int area = 0;
        for (int j = 0; j < pond.mask().depth(); j++) {
            for (int i = 0; i < pond.mask().width(); i++) {
                area += pond.mask().node(i, j) ? pond.mask().step() * pond.mask().step() : 0;
            }
        }
        return area;
    }
}
