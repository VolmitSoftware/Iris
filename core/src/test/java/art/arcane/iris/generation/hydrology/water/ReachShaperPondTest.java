package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.raster.PondChannelSettlement;
import art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.Network;
import art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.Terrain;
import art.arcane.iris.testsupport.SeaCells;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.DoubleBinaryOperator;

import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.CELL;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.FINE;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.SEED;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.VALLEY_THRESHOLD;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.VALLEY_Z;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.WINDOW;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.assertNoFold;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.assertWaterNeverFlowsUphillIntoAPond;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.byId;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.coveringPoint;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.disk;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.endsIn;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.flow;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.network;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.outletGrid;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.rectangle;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.settings;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.shape;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.ungrouped;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.valueNoise;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ReachShaperPondTest {
    private static final double SLIVER_X = 134D;

    @Test
    public void pondLevelIsFloorForUpstreamGrade() {
        HydrologySettings settings = settings(config -> {
            config.getPonds().getSeeded().setEnabled(false);
            config.getPonds().setFreeboard(new KList<>(1, 1));
        });
        DoubleBinaryOperator terrain = bowlValley(new int[]{250});
        Network network = network(settings, terrain, 64, 64, VALLEY_THRESHOLD, true);
        assertEquals(1, network.ponds().size());
        Pond pond = network.ponds().get(0);
        ShapedNetwork shaped = shape(settings, network);
        Map<Long, Reach> byId = byId(shaped.reaches());
        List<Reach> inflows = new ArrayList<>();
        for (Reach reach : shaped.reaches()) {
            if (endsIn(reach, pond)) {
                inflows.add(reach);
            }
        }
        assertFalse(inflows.isEmpty());
        int binding = 0;
        for (Reach inflow : inflows) {
            assertEquals(0L, inflow.downstreamId());
            assertEquals(pond.level(), inflow.grade()[inflow.grade().length - 1]);
            for (Reach reach : upstreamOf(inflow, shaped.reaches(), byId)) {
                for (int index = 0; index < reach.grade().length; index++) {
                    assertTrue(reach + " at " + index, reach.grade()[index] >= pond.level());
                    int natural = (int) Math.floor(terrain.applyAsDouble(reach.xs()[index], reach.zs()[index])) - reach.tier().inset();
                    binding += natural < pond.level() && !pond.mask().contains(Math.round(reach.xs()[index]), Math.round(reach.zs()[index])) ? 1 : 0;
                }
            }
        }
        assertTrue("points where the pond level lifted the grade " + binding, binding > 0);
    }

    @Test
    public void pondOutletLinksToNextPond() {
        HydrologySettings settings = settings(config -> config.getPonds().getSeeded().setEnabled(false));
        Network network = network(settings, bowlValley(new int[]{150, 350}), 64, 64, VALLEY_THRESHOLD, true);
        assertEquals(2, network.ponds().size());
        ShapedNetwork shaped = shape(settings, network);
        assertEquals(2, shaped.ponds().size());
        Pond upper = shaped.ponds().get(0).floorX() < shaped.ponds().get(1).floorX() ? shaped.ponds().get(0) : shaped.ponds().get(1);
        Pond lower = upper == shaped.ponds().get(0) ? shaped.ponds().get(1) : shaped.ponds().get(0);
        assertTrue(lower.level() < upper.level());
        assertNotEquals(0L, upper.outletReachId());
        Map<Long, Reach> byId = byId(shaped.reaches());
        Reach outlet = byId.get(upper.outletReachId());
        assertNotNull(outlet);
        assertTrue(outlet.grade()[0] <= upper.level());
        assertEquals(ReachStyle.POND_OUTLET, outlet.style()[0]);
        assertTrue("outlet leads in from " + outlet.xs()[0] + "," + outlet.zs()[0],
                upper.mask().contains(Math.round(outlet.xs()[0]), Math.round(outlet.zs()[0])));
        assertTrue("outlet exits " + outlet.xs()[1] + "," + outlet.zs()[1] + " spill " + upper.spillX() + "," + upper.spillZ(),
                Math.hypot(outlet.xs()[1] - upper.spillX(), outlet.zs()[1] - upper.spillZ()) <= 1.5D * CELL);
        Reach reach = outlet;
        for (int hops = 0; reach.downstreamId() != 0L && hops < 64; hops++) {
            reach = byId.get(reach.downstreamId());
            assertNotNull(reach);
        }
        assertTrue(reach + " ends outside the lower pond", endsIn(reach, lower));
        assertEquals(lower.level(), reach.grade()[reach.grade().length - 1]);
        Pond original = network.ponds().get(0).id() == upper.id() ? network.ponds().get(0) : network.ponds().get(1);
        assertEquals(original.withOutletReachId(upper.outletReachId()), upper);
    }

    @Test
    public void pondOutletWaterReachesItsPondAtThePondLevel() {
        HydrologySettings settings = settings(config -> {
        });
        DemGrid flat = outletGrid();
        int[] receivers = new int[flat.values().length];
        float[] accumulation = new float[receivers.length];
        BitSet channels = new BitSet(receivers.length);
        outletRow(flat, receivers, accumulation, channels);
        Pond pond = new Pond(31L, PondKind.NATURAL, 99, 94, 104, 64, 100f, disk(96, 64, 5), 0L, 0, "water", 96, 64);
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> Math.hypot(x - 96D, z - 64D) <= 5D ? 94D
                : x <= 104D ? 100D : 100D - 0.5D * (x - 104D)), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, flat, receivers, accumulation, channels,
                SeaCells.atOrBelow(flat, SEA_LEVEL), List.of(pond), fine, SEED);
        Pond shapedPond = shaped.ponds().get(0);
        assertEquals(99, shapedPond.level());
        assertOutletLeavesAtThePondLevel("lip outlet", shapedPond, byId(shaped.reaches()).get(shapedPond.outletReachId()));
        assertEquals(99, PondChannelSettlement.settle(WINDOW, shaped, SEED, SEA_LEVEL).ponds().get(0).level());
    }

    @Test
    public void pondOutletAtAJunctionLowersOnceAndStaysConnected() {
        HydrologySettings settings = settings(config -> {
        });
        DemGrid flat = outletGrid();
        int[] receivers = new int[flat.values().length];
        float[] accumulation = new float[receivers.length];
        BitSet channels = new BitSet(receivers.length);
        outletRow(flat, receivers, accumulation, channels);
        for (int j = flat.depth() - 1; j > 8; j--) {
            flow(flat, receivers, accumulation, channels, 13, j, 13, j - 1, 1500f + 10f * (flat.depth() - j));
        }
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> {
            double radius = Math.hypot(x - 96D, z - 64D);
            if (radius <= 8D) {
                return 93D + radius;
            }
            if (Math.abs(x - 104D) <= 3D && z >= 68D) {
                return 95D;
            }
            return x <= 104D ? 100D : 100D - 0.5D * (x - 104D);
        }), FINE, false, 1 << 16);
        PondPlanner planner = new PondPlanner(settings);
        ReachShaper shaper = new ReachShaper(settings);
        List<Pond> water = List.of(new Pond(41L, PondKind.NATURAL, 99, 93, 104, 64, 100f, disk(96, 64, 5), 0L, 0, "water", 96, 64));
        ShapedNetwork network = PondChannelSettlement.settle(WINDOW, shaper.shape(WINDOW, flat, receivers, accumulation, channels,
                SeaCells.atOrBelow(flat, SEA_LEVEL), water, fine, SEED), SEED, SEA_LEVEL);
        int lowerings = 0;
        while (network.ponds().get(0).level() < water.get(0).level()) {
            lowerings++;
            assertTrue("pond still lowering after " + lowerings + " passes", lowerings <= 2);
            Pond reflooded = planner.reflood(flat, fine, CupSet.EMPTY, network.ponds().get(0));
            assertNotNull("reflooded pond at " + network.ponds().get(0).level(), reflooded);
            water = List.of(reflooded.withOutletReachId(0L));
            network = PondChannelSettlement.settle(WINDOW, shaper.shape(WINDOW, flat, receivers, accumulation, channels,
                    SeaCells.atOrBelow(flat, SEA_LEVEL), water, fine, SEED), SEED, SEA_LEVEL);
        }
        Pond settled = network.ponds().get(0);
        Map<Long, Reach> byId = byId(network.reaches());
        Reach outlet = byId.get(settled.outletReachId());
        assertOutletLeavesAtThePondLevel("junction outlet", settled, outlet);
        Reach tributary = null;
        for (Reach reach : network.reaches()) {
            if (reach.downstreamId() == outlet.id()) {
                tributary = reach;
            }
        }
        assertNotNull("tributary joining the outlet", tributary);
        assertEquals("settlements down to the tributary", 1, lowerings);
        assertEquals(tributary.grade()[tributary.grade().length - 1], settled.level());
    }

    @Test
    public void fallbackOutletRunningTowardItsPondKeepsItsStartAndHoldsThePondLevel() {
        HydrologySettings settings = settings(config -> {
        });
        DemGrid flat = outletGrid();
        int[] receivers = new int[flat.values().length];
        Arrays.fill(receivers, -1);
        float[] accumulation = new float[receivers.length];
        BitSet channels = new BitSet(receivers.length);
        flow(flat, receivers, accumulation, channels, 4, 4, 4, 5, 1600f);
        for (int i = 0; i < 4; i++) {
            flow(flat, receivers, accumulation, channels, i, 5, i + 1, 5, 1500f + 10f * i);
        }
        for (int i = 4; i < flat.width(); i++) {
            flow(flat, receivers, accumulation, channels, i, 5, i + 1 < flat.width() ? i + 1 : -1, 5, 3200f + 10f * i);
        }
        PondMask mask = disk(32, 43, 2);
        assertFalse("no DEM node inside the pond", mask.contains(32, 40) || mask.contains(32, 48));
        Pond pond = new Pond(51L, PondKind.NATURAL, 99, 94, 32, 34, 100f, mask, 0L, 0, "water", 32, 43);
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> 100D), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, flat, receivers, accumulation, channels,
                SeaCells.atOrBelow(flat, SEA_LEVEL), List.of(pond), fine, SEED);
        Pond shapedPond = shaped.ponds().get(0);
        Reach outlet = byId(shaped.reaches()).get(shapedPond.outletReachId());
        assertNotNull(outlet);
        assertNoFold("fallback outlet", outlet);
        assertEquals("the outlet keeps the fallback exit as its start", 32f, outlet.xs()[0], 0f);
        assertEquals(32f, outlet.zs()[0], 0f);
        for (int point = 0; point < outlet.grade().length; point++) {
            assertEquals("held grade at " + point, shapedPond.level(), outlet.grade()[point]);
        }
        assertOutletTouchesAtThePondLevel("fallback outlet", shapedPond, outlet);
        assertEquals(99, PondChannelSettlement.settle(WINDOW, shaped, SEED, SEA_LEVEL).ponds().get(0).level());
    }

    @Test
    public void outletHeldAlongItsPondsShoreIsStyledAsThePondOutlet() {
        HydrologySettings settings = settings(config -> {
        });
        DemGrid flat = outletGrid();
        int[] receivers = new int[flat.values().length];
        Arrays.fill(receivers, -1);
        float[] accumulation = new float[receivers.length];
        BitSet channels = new BitSet(receivers.length);
        for (int i = 9; i < flat.width(); i++) {
            flow(flat, receivers, accumulation, channels, i, 8, i + 1 < flat.width() ? i + 1 : -1, 8, 1600f + 10f * i);
        }
        PondMask shore = rectangle(72, 52, 18, 3);
        Pond pond = new Pond(81L, PondKind.NATURAL, 99, 94, 72, 64, 100f, shore, 0L, 0, "water", 104, 56);
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> shore.contains((int) x, (int) z) ? 94D : 100D), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, flat, receivers, accumulation, channels,
                SeaCells.atOrBelow(flat, SEA_LEVEL), List.of(pond), fine, SEED);
        Reach outlet = byId(shaped.reaches()).get(shaped.ponds().get(0).outletReachId());
        assertNotNull("the pond drains through an outlet along its shore", outlet);
        float farthestHeld = 0f;
        for (int point = 0; point < outlet.xs().length; point++) {
            float along = outlet.xs()[point] - outlet.xs()[0];
            if (outlet.xs()[point] <= 136f) {
                assertEquals("outlet point " + point + " beside the shore at x=" + outlet.xs()[point], ReachStyle.POND_OUTLET, outlet.style()[point]);
                farthestHeld = Math.max(farthestHeld, along);
            } else if (outlet.xs()[point] >= 160f) {
                assertEquals("outlet point " + point + " past the shore at x=" + outlet.xs()[point], ReachStyle.RUN, outlet.style()[point]);
            }
        }
        assertTrue("the held shore runs " + farthestHeld + " blocks, past the 8-block outlet zone", farthestHeld > 40f);
    }

    @Test
    public void pondsSharingAnExitLeadInOnceFromTheirGradingPond() {
        HydrologySettings settings = settings(config -> {
        });
        DemGrid flat = outletGrid();
        int[] receivers = new int[flat.values().length];
        float[] accumulation = new float[receivers.length];
        BitSet channels = new BitSet(receivers.length);
        outletRow(flat, receivers, accumulation, channels);
        receivers[flat.index(13, 7)] = flat.index(13, 8);
        accumulation[flat.index(13, 7)] = 100f;
        Pond fed = new Pond(61L, PondKind.NATURAL, 99, 94, 104, 64, 100f, disk(96, 64, 5), 0L, 0, "water", 96, 64);
        Pond side = new Pond(62L, PondKind.NATURAL, 99, 94, 104, 60, 100f, disk(104, 56, 3), 0L, 0, "water", 104, 56);
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> fed.mask().contains((int) x, (int) z)
                || side.mask().contains((int) x, (int) z) ? 94D : 100D), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, flat, receivers, accumulation, channels,
                SeaCells.atOrBelow(flat, SEA_LEVEL), List.of(fed, side), fine, SEED);
        assertEquals("both ponds drain through the same exit", shaped.ponds().get(0).outletReachId(), shaped.ponds().get(1).outletReachId());
        Reach outlet = byId(shaped.reaches()).get(shaped.ponds().get(1).outletReachId());
        assertNotNull(outlet);
        assertEquals("the exit stays the junction vertex", 104f, outlet.xs()[1], 0f);
        assertEquals(64f, outlet.zs()[1], 0f);
        assertTrue("one lead-in from the grading pond " + outlet.xs()[0] + "," + outlet.zs()[0],
                side.mask().contains(Math.round(outlet.xs()[0]), Math.round(outlet.zs()[0])));
        assertEquals(99, outlet.grade()[0]);
    }

    @Test
    public void heldOutletPointsOverTheSeaStayAtTheSeaSurface() {
        HydrologySettings settings = settings(config -> {
        });
        int width = 24;
        DemGrid surface = new DemGrid(0, 0, CELL, width, 3);
        Arrays.fill(surface.values(), 60f);
        int[] receivers = new int[width * 3];
        Arrays.fill(receivers, -1);
        float[] accumulation = new float[width * 3];
        BitSet channels = new BitSet(width * 3);
        for (int i = 0; i < 19; i++) {
            flow(surface, receivers, accumulation, channels, i, 1, i + 1, 1, 1600f + 10f * i);
        }
        surface.set(19, 1, 30f);
        Pond pond = new Pond(71L, PondKind.NATURAL, 59, 54, 136, 8, 60f, disk(128, 8, 7), 0L, 0, "water", 128, 8);
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> x < 138D ? 60D : 35D), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, surface, receivers, accumulation, channels,
                SeaCells.atOrBelow(surface, SEA_LEVEL), List.of(pond), fine, SEED);
        Pond shapedPond = shaped.ponds().get(0);
        Reach outlet = byId(shaped.reaches()).get(shapedPond.outletReachId());
        assertNotNull(outlet);
        assertTrue(shapedPond.mask().contains(Math.round(outlet.xs()[0]), Math.round(outlet.zs()[0])));
        assertEquals("the lip holds the pond level", shapedPond.level(), outlet.grade()[0]);
        int mouths = 0;
        for (int point = 0; point < outlet.grade().length; point++) {
            if (outlet.style()[point] == ReachStyle.MOUTH) {
                mouths++;
                assertEquals("ocean point " + point + " at " + outlet.xs()[point], SEA_LEVEL, outlet.grade()[point]);
            }
        }
        assertTrue("ocean points " + mouths, mouths > 1);
    }

    @Test
    public void inlandPondOutletOverASeaSliverHoldsThePondLevel() {
        HydrologySettings settings = settings(config -> {
        });
        int width = 24;
        DemGrid surface = new DemGrid(0, 0, CELL, width, 3);
        Arrays.fill(surface.values(), 60f);
        int[] receivers = new int[width * 3];
        Arrays.fill(receivers, -1);
        float[] accumulation = new float[width * 3];
        BitSet channels = new BitSet(width * 3);
        for (int i = 0; i < 19; i++) {
            flow(surface, receivers, accumulation, channels, i, 1, i + 1, 1, 1600f + 10f * i);
        }
        Pond pond = new Pond(73L, PondKind.NATURAL, 59, 54, 136, 8, 60f, disk(128, 8, 7), 0L, 0, "water", 128, 8);
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> x >= SLIVER_X && x < SLIVER_X + 8D ? 35D : 60D), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, surface, receivers, accumulation, channels,
                SeaCells.atOrBelow(surface, SEA_LEVEL), List.of(pond), fine,
                SEED);
        Pond shapedPond = shaped.ponds().get(0);
        Reach outlet = byId(shaped.reaches()).get(shapedPond.outletReachId());
        assertNotNull(outlet);
        assertEquals("the inland pond keeps its level", 59, shapedPond.level());
        assertTrue("the outlet leads in from the pond", shapedPond.mask().contains(Math.round(outlet.xs()[0]), Math.round(outlet.zs()[0])));
        assertTrue("the outlet starts over the sea sliver", outlet.xs()[1] >= SLIVER_X && outlet.xs()[1] < SLIVER_X + 8D);
        assertEquals("the lead-in holds the pond level", shapedPond.level(), outlet.grade()[0]);
        assertEquals("the lip holds the pond level", shapedPond.level(), outlet.grade()[1]);
        for (int point = 0; point < outlet.grade().length; point++) {
            assertNotEquals("outlet point " + point + " at " + outlet.xs()[point] + " is a mouth", ReachStyle.MOUTH, outlet.style()[point]);
            assertTrue("outlet point " + point + " at " + outlet.xs()[point] + " drops to the sea surface, graded " + outlet.grade()[point],
                    outlet.grade()[point] > SEA_LEVEL + 10);
        }
    }

    @Test
    public void shortPitIsPooledInsteadOfLockingTheGrade() {
        HydrologySettings settings = settings(config -> {
        });
        int pitX = 204;
        DoubleBinaryOperator shallow = pittedValley(pitX, 4D);
        HydrologySettings plain = settings(ReachShaperFixtures::ungrouped);
        Network shallowNetwork = network(settings, shallow, 64, 64, VALLEY_THRESHOLD, false);
        ShapedNetwork shaped = shape(settings, shallowNetwork);
        for (Reach reach : shape(plain, shallowNetwork).reaches()) {
            for (int index = 0; index < reach.xs().length; index++) {
                float x = reach.xs()[index];
                if (x >= pitX + 48 && x <= pitX + 200 && Math.abs(reach.zs()[index] - VALLEY_Z) <= 12f) {
                    int natural = (int) Math.floor(shallow.applyAsDouble(x, reach.zs()[index])) - reach.tier().inset();
                    assertTrue("ungrouped " + reach + " at " + x + " grade " + reach.grade()[index] + " natural " + natural, reach.grade()[index] >= natural - 1);
                }
            }
        }
        int checked = 0;
        int pooled = 0;
        for (Reach reach : shaped.reaches()) {
            for (int index = 0; index < reach.xs().length; index++) {
                float x = reach.xs()[index];
                float z = reach.zs()[index];
                int poolEnd = (int) Math.floor(shallow.applyAsDouble(x + StepPools.POOL_MAX, z)) - reach.tier().inset();
                if (x >= pitX + 48 && x <= pitX + 200 && Math.abs(z - VALLEY_Z) <= 12f) {
                    checked++;
                    assertTrue(reach + " at " + x + " grade " + reach.grade()[index] + " pool end " + poolEnd, reach.grade()[index] >= poolEnd - 1);
                }
                if (overPit(x, z, pitX)) {
                    pooled += reach.grade()[index] > (int) Math.floor(shallow.applyAsDouble(pitX, VALLEY_Z)) - reach.tier().inset() ? 1 : 0;
                }
            }
        }
        assertTrue("points downstream of the pit " + checked, checked > 100);
        assertTrue("pooled points over the pit " + pooled, pooled > 0);

        DoubleBinaryOperator deep = pittedValley(pitX, 30D);
        int bottom = (int) Math.floor(deep.applyAsDouble(pitX, VALLEY_Z));
        int over = 0;
        for (Reach reach : shape(settings, network(settings, deep, 64, 64, VALLEY_THRESHOLD, false)).reaches()) {
            for (int index = 0; index < reach.xs().length; index++) {
                if (overPit(reach.xs()[index], reach.zs()[index], pitX)) {
                    over++;
                    assertTrue(reach + " grade " + reach.grade()[index] + " pit bottom " + bottom,
                            reach.grade()[index] <= bottom - reach.tier().inset() + 4);
                }
            }
        }
        assertTrue("points over the deep pit " + over, over > 0);
    }

    @Test
    public void inflowMeetsPondAtItsLevelDespiteDeepPit() {
        HydrologySettings settings = settings(config -> {
            config.getPonds().getSeeded().setEnabled(false);
            config.getPonds().setFreeboard(new KList<>(1, 1));
        });
        int pitX = 212;
        DoubleBinaryOperator bowl = bowlValley(new int[]{250});
        DoubleBinaryOperator terrain = (x, z) -> bowl.applyAsDouble(x, z) - (Math.hypot(x - pitX, z - VALLEY_Z) <= 3D ? 12D : 0D);
        Network network = network(settings, terrain, 64, 64, VALLEY_THRESHOLD, true);
        assertEquals(1, network.ponds().size());
        Pond pond = network.ponds().get(0);
        ShapedNetwork shaped = shape(settings, network);
        Map<Long, Reach> byId = byId(shaped.reaches());
        int inflows = 0;
        int overPit = 0;
        for (Reach inflow : shaped.reaches()) {
            if (!endsIn(inflow, pond)) {
                continue;
            }
            inflows++;
            assertEquals(inflow.toString(), pond.level(), inflow.grade()[inflow.grade().length - 1]);
            for (Reach reach : upstreamOf(inflow, shaped.reaches(), byId)) {
                assertTrue("pit sits deep enough to bind: " + reach, (int) Math.floor(terrain.applyAsDouble(pitX, VALLEY_Z)) - reach.tier().inset() + 4 < pond.level());
                for (int index = 0; index < reach.grade().length; index++) {
                    assertTrue(reach + " at " + index + " grade " + reach.grade()[index], reach.grade()[index] >= pond.level());
                    overPit += overPit(reach.xs()[index], reach.zs()[index], pitX) ? 1 : 0;
                }
            }
        }
        assertTrue("inflows " + inflows, inflows > 0);
        assertTrue("inflow points over the pit " + overPit, overPit > 0);
    }

    @Test
    public void backwaterNeverSitsMoreThanTheFillLimitAboveTheBanks() {
        HydrologySettings settings = settings(config -> {
            config.getPonds().getSeeded().setEnabled(false);
            config.getPonds().getNatural().setMinArea(1024);
            config.getPonds().setFreeboard(new KList<>(1, 1));
        });
        int maxFill = settings.deformation().maxFill();
        int pitX = 176;
        DoubleBinaryOperator bowl = bowlValley(new int[]{250});
        DoubleBinaryOperator terrain = (x, z) -> bowl.applyAsDouble(x, z) - (Math.hypot(x - pitX, z - VALLEY_Z) <= 14D ? 20D : 0D);
        Network network = network(settings, terrain, 64, 64, VALLEY_THRESHOLD, true);
        assertEquals(1, network.ponds().size());
        Pond pond = network.ponds().get(0);
        ShapedNetwork shaped = shape(settings, network);
        Map<Long, Reach> byId = byId(shaped.reaches());
        int checked = 0;
        for (Reach inflow : shaped.reaches()) {
            if (!endsIn(inflow, pond)) {
                continue;
            }
            for (Reach reach : upstreamOf(inflow, shaped.reaches(), byId)) {
                for (int index = 0; index < reach.grade().length; index++) {
                    float x = reach.xs()[index];
                    float z = reach.zs()[index];
                    if (Math.abs(x - pitX) > 3f || Math.abs(z - VALLEY_Z) > 3f || pond.mask().contains(Math.round(x), Math.round(z))) {
                        continue;
                    }
                    double edge = reach.halfWidth()[index] + 1D;
                    double bank = Math.min(Math.min(terrain.applyAsDouble(x, z - edge), terrain.applyAsDouble(x, z + edge)),
                            Math.min(terrain.applyAsDouble(x - edge, z), terrain.applyAsDouble(x + edge, z)));
                    assertTrue(reach + " at " + index + " grade " + reach.grade()[index] + " over banks at " + bank + ", pond " + pond.level(),
                            reach.grade()[index] <= Math.floor(bank) + maxFill + 1 && reach.grade()[index] < pond.level());
                    checked++;
                }
            }
        }
        assertTrue("points over the wide pit " + checked, checked > 0);
        assertWaterNeverFlowsUphillIntoAPond("wide pit", shaped);
    }

    @Test
    public void backwaterNeverFloatsAboveGround() {
        HydrologySettings settings = settings(config -> config.getPonds().getSeeded().setEnabled(false));
        List<DoubleBinaryOperator> terrains = new ArrayList<>();
        DoubleBinaryOperator bowl = bowlValley(new int[]{250});
        terrains.add((x, z) -> bowl.applyAsDouble(x, z) - (Math.hypot(x - 212D, z - VALLEY_Z) <= 3D ? 12D : 0D));
        terrains.add(bowlValley(new int[]{150, 350}));
        for (int tile = 0; tile < 6; tile++) {
            terrains.add(rolling(9000L + tile, tile < 3 ? 24D : 40D));
        }
        int lifted = 0;
        int pooled = 0;
        for (DoubleBinaryOperator terrain : terrains) {
            Network network = network(settings, terrain, 64, 64, 2000f, true);
            ShapedNetwork shaped = shape(settings, network);
            Map<Long, Reach> byId = byId(shaped.reaches());
            for (Pond pond : shaped.ponds()) {
                for (Reach inflow : shaped.reaches()) {
                    if (!endsIn(inflow, pond)) {
                        continue;
                    }
                    for (Reach reach : upstreamOf(inflow, shaped.reaches(), byId)) {
                        for (int index = 0; index < reach.grade().length; index++) {
                            float x = reach.xs()[index];
                            float z = reach.zs()[index];
                            if (reach.grade()[index] != pond.level() || pond.mask().contains(Math.round(x), Math.round(z))) {
                                continue;
                            }
                            lifted++;
                            int natural = (int) Math.floor(terrain.applyAsDouble(x, z)) - reach.tier().inset();
                            if (reach.grade()[index] > natural) {
                                pooled++;
                                float fill = filledAt(network.grid(), x, z);
                                assertTrue(reach + " at " + index + " floats: grade " + reach.grade()[index] + " natural " + natural + " fill " + fill,
                                        fill >= pond.level() - 1f);
                            }
                        }
                    }
                }
            }
        }
        assertTrue("backwater points " + lifted, lifted > 100);
        assertTrue("pooled backwater points " + pooled, pooled > 10);
    }

    @Test
    public void outletRankedByThePondsOwnOutflow() {
        HydrologySettings settings = settings(config -> {
        });
        int width = 32;
        int depth = 16;
        DemGrid flat = new DemGrid(0, 0, CELL, width, depth);
        Arrays.fill(flat.values(), 100f);
        int[] receivers = new int[width * depth];
        Arrays.fill(receivers, -1);
        float[] accumulation = new float[width * depth];
        Arrays.fill(accumulation, 64f);
        BitSet channels = new BitSet(width * depth);
        for (int i = 0; i < width; i++) {
            int main = flat.index(i, 8);
            receivers[main] = i + 1 < width ? flat.index(i + 1, 8) : -1;
            accumulation[main] = (i + 1) * 1000f;
            channels.set(main);
            int side = flat.index(i, 11);
            receivers[side] = i + 1 < width ? flat.index(i + 1, 11) : -1;
            accumulation[side] = (i + 1) * 20000f;
            channels.set(side);
        }
        for (int i = 10; i <= 14; i++) {
            for (int j = 6; j <= 10; j++) {
                if (j != 8) {
                    receivers[flat.index(i, j)] = flat.index(i, j < 8 ? j + 1 : j - 1);
                }
            }
        }
        receivers[flat.index(12, 10)] = flat.index(12, 11);
        accumulation[flat.index(12, 10)] = 300f;
        Pond pond = new Pond(21L, PondKind.NATURAL, 101, 98, 0, 0, 102f, rectangle(80, 48, 9, 9), 0L, 0, "water", 96, 64);
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> 100D), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, flat, receivers, accumulation, channels,
                SeaCells.atOrBelow(flat, SEA_LEVEL), List.of(pond), fine, SEED);
        Reach outlet = byId(shaped.reaches()).get(shaped.ponds().get(0).outletReachId());
        assertNotNull(outlet);
        assertTrue(pond.mask().contains(Math.round(outlet.xs()[0]), Math.round(outlet.zs()[0])));
        assertEquals(120f, outlet.xs()[1], 0f);
        assertEquals(64f, outlet.zs()[1], 0f);
    }

    @Test
    public void outletRunningBackIntoItsPondLeavesEveryPondAtOrBelowItsInflows() {
        HydrologySettings settings = settings(config -> {
        });
        int width = 32;
        int depth = 24;
        DemGrid flat = new DemGrid(0, 0, CELL, width, depth);
        Arrays.fill(flat.values(), 100f);
        int[] receivers = new int[width * depth];
        Arrays.fill(receivers, -1);
        float[] accumulation = new float[width * depth];
        Arrays.fill(accumulation, 64f);
        BitSet channels = new BitSet(width * depth);
        for (int i = 0; i <= 8; i++) {
            flow(flat, receivers, accumulation, channels, i, 6, i + 1, 6, i == 8 ? 50000f : 40000f + i * 1000f);
        }
        flow(flat, receivers, accumulation, channels, 9, 6, 8, 7, 50000f);
        flow(flat, receivers, accumulation, channels, 8, 7, 8, 8, 50000f);
        flow(flat, receivers, accumulation, channels, 8, 8, 8, 9, 50000f);
        flow(flat, receivers, accumulation, channels, 8, 9, 8, 10, 50000f);
        for (int i = 8; i < width; i++) {
            flow(flat, receivers, accumulation, channels, i, 10, i + 1 < width ? i + 1 : -1, 10, 50000f);
        }
        for (int j = depth - 1; j > 16; j--) {
            flow(flat, receivers, accumulation, channels, 22, j, 22, j - 1, 2000f + (depth - j) * 1000f);
        }
        flow(flat, receivers, accumulation, channels, 22, 16, 23, 16, 9000f);
        flow(flat, receivers, accumulation, channels, 23, 16, 24, 16, 9000f);
        for (int i = 24; i < width; i++) {
            flow(flat, receivers, accumulation, channels, i, 16, i + 1 < width ? i + 1 : -1, 16, 9000f);
        }
        int maxFill = settings.deformation().maxFill();
        Pond looped = new Pond(31L, PondKind.NATURAL, 101, 98, 72, 48, 102f, rectangle(32, 32, 9, 9), 0L, 0, "water", 48, 48);
        Pond fed = new Pond(32L, PondKind.NATURAL, 100 + maxFill + 4, 98, 192, 128, 100 + maxFill + 5f, rectangle(160, 112, 9, 9), 0L, 0,
                "water", 176, 128);
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> 100D), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, flat, receivers, accumulation, channels,
                SeaCells.atOrBelow(flat, SEA_LEVEL), List.of(looped, fed), fine, SEED);
        int inflows = 0;
        for (Reach reach : shaped.reaches()) {
            if (reach.downstreamId() == 0L && endsIn(reach, fed)) {
                inflows++;
            }
        }
        assertEquals(1, inflows);
        assertTrue("fed pond lowered below " + fed.level(), shaped.ponds().get(1).level() < fed.level());
        assertWaterNeverFlowsUphillIntoAPond("outlet loop", shaped);
        Reach outlet = byId(shaped.reaches()).get(shaped.ponds().get(0).outletReachId());
        assertTrue("outlet " + outlet + " runs back into its own pond", outlet == null || !endsIn(outlet, looped));
    }

    @Test
    public void pondOutletIsTheChannelThatDrainsIt() {
        HydrologySettings settings = settings(config -> {
        });
        DoubleBinaryOperator terrain = (x, z) -> 150D - 0.05D * x + 0.1D * Math.abs(z - VALLEY_Z);
        Network open = network(settings, terrain, 64, 64, VALLEY_THRESHOLD, false);
        int level = (int) Math.floor(terrain.applyAsDouble(340, VALLEY_Z)) + 1;
        Pond drained = new Pond(11L, PondKind.NATURAL, level, level - 3, 288, VALLEY_Z, level + 1f, rectangle(300, VALLEY_Z - 12, 11, 7),
                0L, 0, "water", 320, VALLEY_Z);
        Pond beside = new Pond(12L, PondKind.NATURAL, level - 5, level - 7, 424, VALLEY_Z, level - 4f, rectangle(420, VALLEY_Z - 4, 1, 1),
                0L, 0, "water", 420, VALLEY_Z - 4);
        Network network = new Network(open.grid(), open.receivers(), open.accumulation(), open.channels(), List.of(drained, beside), open.fine());
        ShapedNetwork shaped = shape(settings, network);
        Map<Long, Reach> byId = byId(shaped.reaches());
        Reach outlet = byId.get(shaped.ponds().get(0).outletReachId());
        assertNotNull(outlet);
        assertTrue(drained.mask().contains(Math.round(outlet.xs()[0]), Math.round(outlet.zs()[0])));
        assertEquals(344f, outlet.xs()[1], 0f);
        assertEquals((float) VALLEY_Z, outlet.zs()[1], 0f);
        assertEquals(ReachStyle.POND_OUTLET, outlet.style()[0]);
        assertFalse(endsIn(outlet, drained));
        for (Reach reach : shaped.reaches()) {
            assertFalse(reach + " starts at the spill point beside the inflow", reach.xs()[0] == 288f && reach.zs()[0] == VALLEY_Z);
        }
        Reach fallback = byId.get(shaped.ponds().get(1).outletReachId());
        assertNotNull(fallback);
        assertTrue(beside.mask().contains(Math.round(fallback.xs()[0]), Math.round(fallback.zs()[0])));
        assertEquals(424f, fallback.xs()[1], 0f);
        assertEquals((float) VALLEY_Z, fallback.zs()[1], 0f);
    }

    @Test
    public void pondLookupMatchesLinearScan() {
        Random random = new Random(SEED);
        List<Pond> ponds = new ArrayList<>();
        for (int index = 0; index < 40; index++) {
            int width = 1 + random.nextInt(12);
            int depth = 1 + random.nextInt(12);
            long[] bits = new long[(width * depth + 63) >>> 6];
            for (int bit = 0; bit < width * depth; bit++) {
                if (random.nextInt(3) > 0) {
                    bits[bit >>> 6] |= 1L << bit;
                }
            }
            int step = random.nextBoolean() ? 4 : 16;
            PondMask mask = new PondMask(random.nextInt(600) - 300, random.nextInt(600) - 300, step, width, depth, bits);
            ponds.add(new Pond(index, PondKind.NATURAL, 100, 90, 0, 0, 101f, mask, 0L, 0, "water", 0, 0));
        }
        PondLookup lookup = new PondLookup(ponds);
        int hits = 0;
        for (int sample = 0; sample < 20000; sample++) {
            int x = random.nextInt(800) - 400;
            int z = random.nextInt(800) - 400;
            int expected = -1;
            for (int index = 0; index < ponds.size() && expected < 0; index++) {
                expected = ponds.get(index).mask().contains(x, z) ? index : -1;
            }
            assertEquals(x + "," + z, expected, lookup.at(x, z));
            hits += expected >= 0 ? 1 : 0;
        }
        assertTrue("hits " + hits, hits > 1000);
        assertEquals(-1, new PondLookup(List.of()).at(0, 0));
    }

    private static float filledAt(DemGrid grid, float x, float z) {
        int i = Math.clamp(Math.round((x - grid.originX()) / grid.cell()), 0, grid.width() - 1);
        int j = Math.clamp(Math.round((z - grid.originZ()) / grid.cell()), 0, grid.depth() - 1);
        return grid.get(i, j);
    }

    private static DoubleBinaryOperator rolling(long seed, double amplitude) {
        return (x, z) -> {
            double height = 95D - 0.02D * x;
            double scale = amplitude;
            double wavelength = 256D;
            for (int octave = 0; octave < 5; octave++) {
                height += scale * valueNoise(seed * 31L + octave, x / wavelength, z / wavelength);
                scale *= 0.5D;
                wavelength *= 0.5D;
            }
            return height;
        };
    }

    private static void outletRow(DemGrid grid, int[] receivers, float[] accumulation, BitSet channels) {
        Arrays.fill(receivers, -1);
        for (int i = 0; i < grid.width(); i++) {
            flow(grid, receivers, accumulation, channels, i, 8, i + 1 < grid.width() ? i + 1 : -1, 8, 1600f + 10f * i);
        }
    }

    private static void assertOutletLeavesAtThePondLevel(String label, Pond pond, Reach outlet) {
        assertNotNull(label, outlet);
        assertTrue(label + " starts off the shore at " + outlet.xs()[0] + "," + outlet.zs()[0],
                pond.mask().contains(Math.round(outlet.xs()[0]), Math.round(outlet.zs()[0])));
        assertOutletTouchesAtThePondLevel(label, pond, outlet);
    }

    private static void assertOutletTouchesAtThePondLevel(String label, Pond pond, Reach outlet) {
        PondMask mask = pond.mask();
        int touched = 0;
        for (int j = 0; j < mask.depth(); j++) {
            for (int i = 0; i < mask.width(); i++) {
                if (!mask.node(i, j)) {
                    continue;
                }
                int x = mask.originX() + i * mask.step();
                int z = mask.originZ() + j * mask.step();
                int[][] cells = {{x, z}, {x + 1, z}, {x - 1, z}, {x, z + 1}, {x, z - 1}};
                for (int[] cell : cells) {
                    int point = coveringPoint(outlet, cell[0], cell[1]);
                    if (point >= 0) {
                        touched++;
                        assertEquals(label + " water at " + cell[0] + "," + cell[1], pond.level(), outlet.grade()[point]);
                    }
                }
            }
        }
        assertTrue(label + " water touches the pond", touched > 0);
    }

    private static DoubleBinaryOperator pittedValley(int pitX, double depth) {
        return (x, z) -> 150D - 0.05D * x + 0.1D * Math.abs(z - VALLEY_Z) - (Math.hypot(x - pitX, z - VALLEY_Z) <= 3D ? depth : 0D);
    }

    private static boolean overPit(float x, float z, int pitX) {
        return Math.abs(x - pitX) <= 2f && Math.abs(z - VALLEY_Z) <= 2f;
    }

    private static DoubleBinaryOperator bowlValley(int[] centres) {
        return (x, z) -> {
            double height = 150D - 0.05D * x + 0.1D * Math.abs(z - VALLEY_Z);
            for (int centre : centres) {
                double ratio = Math.hypot(x - centre, z - VALLEY_Z) / 40D;
                height -= 10D * Math.max(0D, 1D - ratio * ratio);
            }
            return height;
        };
    }

    private static List<Reach> upstreamOf(Reach reach, List<Reach> reaches, Map<Long, Reach> byId) {
        List<Reach> found = new ArrayList<>();
        found.add(reach);
        for (int index = 0; index < found.size(); index++) {
            long target = found.get(index).id();
            for (Reach candidate : reaches) {
                if (candidate.downstreamId() == target && byId.containsKey(candidate.id()) && !found.contains(candidate)) {
                    found.add(candidate);
                }
            }
        }
        return found;
    }
}
