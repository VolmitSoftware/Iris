package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.Network;
import art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.Terrain;
import art.arcane.iris.testsupport.SeaCells;
import org.junit.Test;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.function.DoubleBinaryOperator;

import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.CELL;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.FINE;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.SEED;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.VALLEY_THRESHOLD;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.VALLEY_Z;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.WINDOW;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.byId;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.disk;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.flow;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.fractal;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.network;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.offset;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.settings;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.shape;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.trailingMouth;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ReachShaperMouthTest {
    private static final int OUTLET_POND_LEVEL = SEA_LEVEL + 3;

    @Test
    public void oceanEndIsMouthAtSeaLevelWhenFineGroundIsDry() {
        HydrologySettings settings = settings(config -> {
        });
        int width = 24;
        DemGrid surface = new DemGrid(0, 0, CELL, width, 3);
        Arrays.fill(surface.values(), 60f);
        int[] receivers = new int[width * 3];
        Arrays.fill(receivers, -1);
        float[] accumulation = new float[width * 3];
        BitSet channels = new BitSet(width * 3);
        for (int i = 0; i < width; i++) {
            int cell = surface.index(i, 1);
            receivers[cell] = i + 1 < width ? surface.index(i + 1, 1) : -1;
            accumulation[cell] = (i + 1) * 1000f;
            if (i + 1 < width) {
                channels.set(cell);
            }
        }
        surface.set(width - 1, 1, 30f);
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> 45D), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, surface, receivers, accumulation, channels,
                SeaCells.atOrBelow(surface, SEA_LEVEL), List.of(), fine, SEED);
        int mouths = 0;
        for (Reach reach : shaped.reaches()) {
            int last = reach.xs().length - 1;
            if (reach.xs()[last] == (width - 1) * CELL) {
                mouths++;
                assertEquals(reach.toString(), ReachStyle.MOUTH, reach.style()[last]);
                assertEquals(reach.toString(), SEA_LEVEL, reach.grade()[last]);
                assertEquals(0L, reach.downstreamId());
            }
        }
        assertEquals(1, mouths);
    }

    @Test
    public void mouthHoldsTheSeaSurfaceBelowAPondUnderSeaLevel() {
        HydrologySettings settings = settings(config -> {
        });
        int width = 24;
        DemGrid surface = new DemGrid(0, 0, CELL, width, 3);
        Arrays.fill(surface.values(), 60f);
        int[] receivers = new int[width * 3];
        Arrays.fill(receivers, -1);
        float[] accumulation = new float[width * 3];
        BitSet channels = new BitSet(width * 3);
        for (int i = 0; i < width; i++) {
            int cell = surface.index(i, 1);
            receivers[cell] = i + 1 < width ? surface.index(i + 1, 1) : -1;
            accumulation[cell] = (i + 1) * 1000f;
            if (i + 1 < width) {
                channels.set(cell);
            }
        }
        surface.set(width - 1, 1, 30f);
        Pond sunken = new Pond(77L, PondKind.NATURAL, SEA_LEVEL - 1, SEA_LEVEL - 6, CELL, CELL, SEA_LEVEL + 0.5f,
                new PondMask(0, CELL, CELL, 2, 1, new long[]{0b11L}), 0L, 0, "water", 0, CELL);
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> 45D), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, surface, receivers, accumulation, channels,
                SeaCells.atOrBelow(surface, SEA_LEVEL), List.of(sunken), fine, SEED);
        int mouths = 0;
        for (Reach reach : shaped.reaches()) {
            for (int grade : reach.grade()) {
                assertTrue(reach + " grades below the sea surface", grade >= SEA_LEVEL);
            }
            int last = reach.xs().length - 1;
            if (reach.style()[last] == ReachStyle.MOUTH) {
                mouths++;
                assertEquals(reach.toString(), SEA_LEVEL, reach.grade()[last]);
            }
        }
        assertEquals(1, mouths);
    }

    @Test
    public void oceanReachesFlareOverTheEstuary() {
        HydrologySettings settings = settings(config -> {
        });
        HydrologySettings plain = settings(config -> config.getTiers().forEach(tier -> tier.getEstuary().setFlare(1D)));
        HydrologySettings plainMouth = settings(config -> config.getTiers().forEach(tier -> tier.getEstuary().setLength(0)));
        Reach estuary = coastalRun(settings, true);
        Reach unflared = coastalRun(plain, true);
        Reach mouth = coastalRun(plainMouth, true);
        HydrologyTier.Estuary shape = estuary.tier().estuary();
        assertEquals(48, shape.length());
        assertEquals(2.5f, shape.flare(), 0f);
        assertTrue("the same channel line", Arrays.equals(estuary.xs(), unflared.xs()) && Arrays.equals(estuary.xs(), mouth.xs()));

        int last = estuary.xs().length - 1;
        int start = trailingMouth(estuary);
        float span = estuary.xs()[last] - estuary.xs()[start];
        assertTrue("estuary reaches " + span + " blocks up from the mouth", span >= 40f && span <= 52f);
        for (int point = 0; point <= last; point++) {
            boolean inside = point >= start;
            assertEquals(estuary + " is a mouth at " + point, inside, estuary.style()[point] == ReachStyle.MOUTH);
            assertTrue(estuary + " grade at " + point, inside ? estuary.grade()[point] == SEA_LEVEL : estuary.grade()[point] > SEA_LEVEL);
            assertEquals("the flare leaves the depth alone at " + point, unflared.depth()[point], estuary.depth()[point], 0f);
            if (point <= start) {
                assertEquals("full channel depth above the estuary at " + point, mouth.depth()[point], estuary.depth()[point], 0f);
                assertEquals("no flare above the estuary at " + point, unflared.halfWidth()[point], estuary.halfWidth()[point], 0f);
            } else {
                assertTrue("the estuary shallows toward the mouth at " + point, estuary.depth()[point] <= mouth.depth()[point]);
                float ratio = estuary.halfWidth()[point] / unflared.halfWidth()[point];
                float previous = estuary.halfWidth()[point - 1] / unflared.halfWidth()[point - 1];
                assertTrue("flare grows toward the mouth at " + point + ": " + previous + " then " + ratio, ratio >= previous - 1e-6f);
            }
        }
        float mouthFlare = estuary.halfWidth()[last] / unflared.halfWidth()[last];
        assertTrue("a full-length estuary opens to about flare times the channel: " + mouthFlare, mouthFlare >= 2.45f && mouthFlare <= 2.5f + 1e-4f);
        float half = estuary.xs()[start] + 0.5f * span;
        int middle = start;
        while (estuary.xs()[middle] < half) {
            middle++;
        }
        assertTrue("flare grows slowly at first", estuary.halfWidth()[middle] / unflared.halfWidth()[middle] < 1.75f);
        assertTrue("the estuary shallows gradually", estuary.depth()[middle] > HydrologyTier.MINIMUM_DEPTH);
        assertEquals("the estuary bed meets the seabed at the mouth", HydrologyTier.MINIMUM_DEPTH, estuary.depth()[last], 0f);
        assertTrue("a plain mouth keeps the channel depth", mouth.depth()[last] > 2f * HydrologyTier.MINIMUM_DEPTH);

        assertTrue("length 0 ends in a plain mouth", mouth.xs()[last] - mouth.xs()[trailingMouth(mouth)] < 8f);
        assertTrue("length 0 keeps the channel width", Arrays.equals(unflared.halfWidth(), mouth.halfWidth()));

        Reach inland = coastalRun(settings, false);
        Reach inlandPlain = coastalRun(plain, false);
        assertEquals(0, inland.downstreamId());
        assertNotEquals(ReachStyle.MOUTH, inland.style()[inland.xs().length - 1]);
        assertTrue("a channel that does not reach the sea keeps its width", Arrays.equals(inlandPlain.halfWidth(), inland.halfWidth()));
    }

    @Test
    public void estuaryStopsWhereTheBanksRise() {
        HydrologySettings settings = settings(config -> {
        });
        HydrologySettings plainMouth = settings(config -> config.getTiers().forEach(tier -> tier.getEstuary().setLength(0)));
        double rise = 0.2D;
        Reach estuary = coastalRun(settings, true, rise);
        Reach mouth = coastalRun(plainMouth, true, rise);
        int last = estuary.xs().length - 1;
        int start = trailingMouth(estuary);
        float span = estuary.xs()[last] - estuary.xs()[start];
        int highestBank = SEA_LEVEL + settings.deformation().maxFill();
        assertTrue("banks above " + highestBank + " stop the estuary " + span + " blocks up, short of its length", span >= 16f && span <= 30f);
        for (int point = start; point <= last; point++) {
            double bank = SEA_LEVEL + 1D + rise * (estuary.xs()[last] - estuary.xs()[point]);
            assertTrue("estuary point " + point + " has a bank at " + bank, bank <= highestBank + 1D);
            assertEquals(SEA_LEVEL, estuary.grade()[point]);
        }
        assertEquals("no flare where the estuary starts", mouth.halfWidth()[start], estuary.halfWidth()[start], 0f);
        for (int point = start + 1; point <= last; point++) {
            float ratio = estuary.halfWidth()[point] / mouth.halfWidth()[point];
            float previous = estuary.halfWidth()[point - 1] / mouth.halfWidth()[point - 1];
            assertTrue("flare grows toward the mouth at " + point + ": " + previous + " then " + ratio, ratio >= previous - 1e-6f);
        }
        float mouthFlare = estuary.halfWidth()[last] / mouth.halfWidth()[last];
        assertTrue("a short estuary opens less than flare: " + mouthFlare, mouthFlare > 1.5f && mouthFlare < 2.4f);
        assertEquals("a short estuary still meets the seabed", HydrologyTier.MINIMUM_DEPTH, estuary.depth()[last], 0f);
    }

    @Test
    public void riverOnAPlateauComesDownToTheSeaOverAStretch() {
        HydrologySettings settings = settings(config -> {
        });
        Reach reach = coastalRun(settings, 0, (mouth, x) -> SEA_LEVEL + 1D + Math.min(11D, 0.5D * Math.max(0D, mouth - x)));
        assertGentleRunToTheSea(reach, settings);
        int start = trailingMouth(reach);
        assertEquals("the last water above the sea stands one step up", SEA_LEVEL + reach.tier().stepHeight(), reach.grade()[start - 1]);
        float run = reach.xs()[start] - reach.xs()[firstPointAbove(reach, start, SEA_LEVEL + 6)];
        assertTrue("the river takes " + run + " blocks over its last six", run >= 24f);
    }

    @Test
    public void riverCommittedToRisingBanksStillArrivesInSmallSteps() {
        HydrologySettings settings = settings(config -> {
        });
        assertGentleRunToTheSea(coastalRun(settings, 0, (mouth, x) -> SEA_LEVEL + 1D + 0.2D * Math.max(0D, mouth - x)), settings);
    }

    @Test
    public void shortMouthReachLowersItsFeederToo() {
        HydrologySettings settings = settings(config -> {
        });
        List<Reach> reaches = coastalRuns(settings, 48, (mouth, x) -> SEA_LEVEL + 1D + Math.min(11D, 0.1D * Math.max(0D, mouth - x)));
        assertEquals(2, reaches.size());
        Reach feeder = reaches.get(0).style()[reaches.get(0).style().length - 1] == ReachStyle.MOUTH ? reaches.get(1) : reaches.get(0);
        int last = feeder.grade().length - 1;
        int above = last - 1;
        assertTrue("the feeder end " + feeder.grade()[above] + " stands a step above the sea", feeder.grade()[above] - SEA_LEVEL <= feeder.tier().stepHeight());
        for (int point = 1; point <= last; point++) {
            if (feeder.xs()[last] - feeder.xs()[point] > 24f) {
                continue;
            }
            assertTrue("feeder step at " + point + ": " + feeder.grade()[point - 1] + " to " + feeder.grade()[point],
                    feeder.grade()[point - 1] - feeder.grade()[point] <= feeder.tier().stepHeight());
        }
    }

    @Test
    public void highCliffCoastKeepsItsWaterfallIntoTheSea() {
        HydrologySettings settings = settings(config -> {
        });
        Reach reach = coastalRun(settings, 0, (mouth, x) -> x >= mouth - 2D ? SEA_LEVEL - 4D : SEA_LEVEL + 30D);
        int start = trailingMouth(reach);
        assertTrue("a high cliff stays a fall: " + reach.grade()[start - 1], reach.grade()[start - 1] >= SEA_LEVEL + 16);
        assertEquals(ReachStyle.WATERFALL, reach.style()[start - 1]);
    }

    @Test
    public void inlandFallAwayFromTheSeaKeepsItsHeight() {
        HydrologySettings settings = settings(config -> {
        });
        Reach reach = coastalRun(settings, 0, (mouth, x) -> mouth - x > 150D ? SEA_LEVEL + 30D : SEA_LEVEL + 5D);
        int drop = 0;
        float at = 0f;
        for (int point = 1; point < reach.grade().length; point++) {
            if (reach.grade()[point - 1] - reach.grade()[point] > drop) {
                drop = reach.grade()[point - 1] - reach.grade()[point];
                at = reach.xs()[reach.xs().length - 1] - reach.xs()[point];
            }
        }
        assertTrue("the fall stays " + drop + " tall at " + at + " from the mouth", drop >= 20 && at > 128f);
    }

    @Test
    public void seaApproachLeavesOtherReachesAlone() {
        HydrologySettings settings = settings(config -> {
        });
        Reach inland = coastalRun(settings, false);
        assertTrue("a reach that does not meet the sea is the same object", inland == SeaApproach.apply(List.of(inland), List.of(), (x, z) -> SEA_LEVEL + 40D, SEA_LEVEL).get(0));
    }

    @Test
    public void seaApproachStopsBesideAPond() {
        HydrologySettings settings = settings(config -> {
        });
        DoubleBinaryOperator plateau = (mouth, x) -> SEA_LEVEL + 1D + Math.min(11D, 0.5D * Math.max(0D, mouth - x));
        Reach open = coastalRun(settings, 0, plateau);
        Reach plain = plainPlateau(settings, plateau);
        int start = trailingMouth(open);
        assertTrue("the open plateau lowers", open.grade()[start - 1] < plain.grade()[start - 1]);
        float x = plain.xs()[start - 8];
        float z = plain.zs()[start - 8];
        int offset = Math.round(plain.halfWidth()[start - 8]) + 4;
        Pond pond = new Pond(61L, PondKind.NATURAL, plain.grade()[start - 8], plain.grade()[start - 8] - 3, Math.round(x), Math.round(z), plain.grade()[start - 8] + 1f,
                disk(Math.round(x), Math.round(z) + offset, 4), 0L, 0, "water", Math.round(x), Math.round(z) + offset);
        Reach beside = SeaApproach.apply(List.of(plain), List.of(pond), (px, pz) -> SEA_LEVEL + 1D, SEA_LEVEL).get(0);
        assertEquals("water above the pond's reach is left as planned", plain.grade()[0], beside.grade()[0]);
        for (int point = 1; point < plain.grade().length; point++) {
            assertTrue("no rise at " + point, beside.grade()[point - 1] >= beside.grade()[point]);
        }
        assertEquals("the water beside the pond keeps its level", plain.grade()[start - 8], beside.grade()[start - 8]);
    }

    private static Reach plainPlateau(HydrologySettings settings, DoubleBinaryOperator profile) {
        int width = 30;
        DemGrid surface = new DemGrid(0, 0, CELL, width, 3);
        Arrays.fill(surface.values(), 90f);
        int[] receivers = new int[width * 3];
        Arrays.fill(receivers, -1);
        float[] accumulation = new float[width * 3];
        BitSet channels = new BitSet(width * 3);
        for (int i = 0; i < width; i++) {
            int cell = surface.index(i, 1);
            receivers[cell] = i + 1 < width ? surface.index(i + 1, 1) : -1;
            accumulation[cell] = (i + 1) * 1000f;
            if (i + 1 < width) {
                channels.set(cell);
            }
        }
        surface.set(width - 1, 1, 30f);
        double mouthX = (width - 1) * CELL;
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> profile.applyAsDouble(mouthX, x)), FINE, false, 1 << 16);
        return new ReachShaper(settings).shape(WINDOW, surface, receivers, accumulation, channels,
                SeaCells.atOrBelow(surface, SEA_LEVEL), List.of(), fine, SEED).reaches().get(0);
    }

    private static void assertGentleRunToTheSea(Reach reach, HydrologySettings settings) {
        int start = trailingMouth(reach);
        assertTrue("the reach ends in an estuary", start > 0);
        assertTrue("no step of " + (reach.grade()[start - 1] - SEA_LEVEL) + " at the estuary " + Arrays.toString(reach.grade()),
                reach.grade()[start - 1] - SEA_LEVEL <= reach.tier().stepHeight());
        float mouthX = reach.xs()[reach.xs().length - 1];
        for (int point = 1; point <= start; point++) {
            if (mouthX - reach.xs()[point] <= 96f) {
                assertTrue("step at " + point + ": " + reach.grade()[point - 1] + " to " + reach.grade()[point] + " in " + Arrays.toString(reach.grade()),
                        reach.grade()[point - 1] - reach.grade()[point] <= reach.tier().stepHeight());
            }
        }
    }

    private static int firstPointAbove(Reach reach, int from, int level) {
        int point = from;
        while (point > 0 && reach.grade()[point] < level) {
            point--;
        }
        return point;
    }

    @Test
    public void estuaryStopsAtAHeldPondLip() {
        Reach outlet = coastalOutlet(PondKind.NATURAL);
        PondMask pond = disk(128, 8, 7);
        int lip = 0;
        while (lip < outlet.xs().length && ReachShaper.nearLip(pond, outlet.xs()[lip], outlet.zs()[lip], outlet.halfWidth()[lip])) {
            assertEquals("lip point " + lip + " holds the pond level", OUTLET_POND_LEVEL, outlet.grade()[lip]);
            assertNotEquals("lip point " + lip, ReachStyle.MOUTH, outlet.style()[lip]);
            lip++;
        }
        assertTrue("points along the lip " + lip, lip >= 4);
        assertEstuaryInland(outlet);
    }

    @Test
    public void lakeOutletLeavesTheLakeAtItsLevelBesideAnEstuary() {
        Reach outlet = coastalOutlet(PondKind.LAKE);
        assertEquals("the outlet leaves the lake at its level", OUTLET_POND_LEVEL, outlet.grade()[0]);
        assertNotEquals(ReachStyle.MOUTH, outlet.style()[0]);
        assertEstuaryInland(outlet);
    }

    @Test
    public void estuaryOpeningStaysFiniteWithoutLengthOrDistance() {
        boolean[] ocean = {false, true, true};
        float[] stacked = {0f, 10f, 10f};
        for (ReachShaper.Opening opening : List.of(ReachShaper.estuaryOpening(new HydrologyTier.Estuary(0, 2.5f), ocean, stacked),
                ReachShaper.estuaryOpening(new HydrologyTier.Estuary(48, 2.5f), ocean, stacked))) {
            assertEquals(0f, opening.share(), 0f);
            for (float progress : opening.progress()) {
                assertEquals(0f, progress, 0f);
            }
        }
        ReachShaper.Opening half = ReachShaper.estuaryOpening(new HydrologyTier.Estuary(48, 2.5f), ocean, new float[]{0f, 24f, 48f});
        assertEquals(0.75f, half.share(), 1e-6f);
        assertEquals(0f, half.progress()[1], 0f);
        assertEquals(1f, half.progress()[2], 1e-6f);
    }

    @Test
    public void seaSliverInsideAReachIsNeitherAMouthNorItsBed() {
        HydrologySettings settings = settings(config -> {
        });
        int inletX = 204;
        DoubleBinaryOperator terrain = (x, z) -> 60D - 0.05D * x + 0.1D * Math.abs(z - VALLEY_Z)
                - (Math.abs(x - inletX) <= 2D && Math.abs(z - VALLEY_Z) <= 20D ? 12.3D : 0D);
        ShapedNetwork shaped = shape(settings, network(settings, terrain, 64, 64, VALLEY_THRESHOLD, false));
        int crossing = 0;
        int below = 0;
        int mouths = 0;
        for (Reach reach : shaped.reaches()) {
            int sea = reach.xs().length;
            while (sea > 0 && reach.style()[sea - 1] == ReachStyle.MOUTH) {
                sea--;
            }
            for (int index = 0; index < reach.xs().length; index++) {
                float x = reach.xs()[index];
                if (index >= sea) {
                    mouths++;
                    assertEquals(reach + " mouth point " + index, SEA_LEVEL, reach.grade()[index]);
                    assertTrue(reach + " mouth point " + index + " at " + x + " lies at the sea",
                            terrain.applyAsDouble(x, reach.zs()[index]) < SEA_LEVEL + 8D);
                    continue;
                }
                assertNotEquals(reach + " point " + index + " at " + x + " is a mouth inside the reach", ReachStyle.MOUTH, reach.style()[index]);
                crossing += Math.abs(x - inletX) <= 2f ? 1 : 0;
                if (x >= inletX + 16f && x <= inletX + 96f) {
                    below++;
                    assertTrue(reach + " point " + index + " at " + x + " keeps to the valley below the sliver, graded " + reach.grade()[index],
                            reach.grade()[index] >= Math.floor(terrain.applyAsDouble(x, reach.zs()[index])) - reach.tier().inset() - 2);
                }
            }
        }
        assertTrue("points crossing the sea sliver " + crossing, crossing > 0);
        assertTrue("points below the sea sliver " + below, below > 0);
        assertTrue("mouth points where the valley meets the sea " + mouths, mouths > 0);
    }

    @Test
    public void reachEndingInOceanOrEdgeHasNoDownstream() {
        HydrologySettings settings = settings(config -> {
        });
        DoubleBinaryOperator coast = (x, z) -> fractal(SEED + 3L).applyAsDouble(x, z) - 0.06D * x;
        Network network = network(settings, coast, 64, 64, 2000f, false);
        ShapedNetwork shaped = shape(settings, network);
        int maxX = (network.grid().width() - 1) * CELL;
        int maxZ = (network.grid().depth() - 1) * CELL;
        int mouths = 0;
        int edges = 0;
        for (Reach reach : shaped.reaches()) {
            int last = reach.xs().length - 1;
            float x = reach.xs()[last];
            float z = reach.zs()[last];
            boolean edge = x == 0f || z == 0f || x == maxX || z == maxZ;
            if (reach.style()[last] == ReachStyle.MOUTH) {
                mouths++;
                assertEquals(reach.toString(), 0L, reach.downstreamId());
            }
            if (edge) {
                edges++;
                assertEquals(reach.toString(), 0L, reach.downstreamId());
            }
        }
        assertTrue("mouth ends " + mouths, mouths >= 2);
        assertTrue("edge ends " + edges, edges >= 2);
    }

    @Test
    public void oceanEntryIsMouthWithWaterfallLipBefore() {
        HydrologySettings settings = settings(config -> {
        });
        DoubleBinaryOperator cliff = (x, z) -> x > 204D ? 60D + 0.02D * (x - 204D) + 0.1D * Math.abs(z - VALLEY_Z) : 20D;
        ShapedNetwork shaped = shape(settings, network(settings, cliff, 64, 64, VALLEY_THRESHOLD, false));
        int falls = 0;
        for (Reach reach : shaped.reaches()) {
            int entry = -1;
            for (int index = 0; index < reach.style().length && entry < 0; index++) {
                entry = reach.style()[index] == ReachStyle.MOUTH ? index : -1;
            }
            if (entry < 1) {
                continue;
            }
            assertEquals(reach.toString(), SEA_LEVEL, reach.grade()[entry]);
            int fall = -1;
            for (int index = 1; index <= entry && fall < 0; index++) {
                fall = reach.grade()[index] == SEA_LEVEL ? index : -1;
            }
            if (reach.grade()[fall - 1] - SEA_LEVEL >= reach.tier().waterfallMinDrop()) {
                falls++;
                int lip = fall == entry ? entry - 1 : fall;
                assertEquals(reach.toString(), ReachStyle.WATERFALL, reach.style()[lip]);
                assertEquals(reach.toString(), ReachStyle.MOUTH, reach.style()[entry]);
            }
        }
        assertTrue("coastal falls " + falls, falls >= 1);

        int[] grade = {62, 62, 62, 40, 40};
        boolean[] ocean = {false, false, false, true, true};
        ReachStyle[] styles = ReachShaper.styles(grade, ocean, new boolean[grade.length], 6, SEA_LEVEL, 2);
        assertEquals(List.of(ReachStyle.RUN, ReachStyle.RUN, ReachStyle.WATERFALL, ReachStyle.MOUTH, ReachStyle.MOUTH), List.of(styles));
    }

    private static Reach coastalOutlet(PondKind kind) {
        HydrologySettings settings = settings(config -> {
        });
        int width = 26;
        DemGrid surface = new DemGrid(0, 0, CELL, width, 3);
        Arrays.fill(surface.values(), 60f);
        int[] receivers = new int[width * 3];
        Arrays.fill(receivers, -1);
        float[] accumulation = new float[width * 3];
        BitSet channels = new BitSet(width * 3);
        for (int i = 0; i < 21; i++) {
            flow(surface, receivers, accumulation, channels, i, 1, i + 1, 1, 1600f + 10f * i);
        }
        surface.set(21, 1, 30f);
        Pond pond = new Pond(73L, kind, OUTLET_POND_LEVEL, OUTLET_POND_LEVEL - 4, 136, 8, OUTLET_POND_LEVEL + 0.5f, disk(128, 8, 7), 0L, 0,
                "water", 128, 8);
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> x < 160D ? SEA_LEVEL + 4D : SEA_LEVEL - 5D), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, surface, receivers, accumulation, channels,
                SeaCells.atOrBelow(surface, SEA_LEVEL), List.of(pond), fine, SEED);
        Pond shapedPond = shaped.ponds().get(0);
        assertEquals(kind + " level", OUTLET_POND_LEVEL, shapedPond.level());
        Reach outlet = byId(shaped.reaches()).get(shapedPond.outletReachId());
        assertNotNull(kind + " outlet", outlet);
        assertEquals(ReachStyle.MOUTH, outlet.style()[outlet.style().length - 1]);
        return outlet;
    }

    private static void assertEstuaryInland(Reach outlet) {
        int inland = 0;
        for (int point = 0; point < outlet.xs().length; point++) {
            if (outlet.style()[point] == ReachStyle.MOUTH) {
                assertEquals(outlet + " at " + point, SEA_LEVEL, outlet.grade()[point]);
                inland += outlet.xs()[point] < 156f ? 1 : 0;
            }
        }
        assertTrue("estuary points over the low land " + inland, inland > 0);
    }

    private static Reach coastalRun(HydrologySettings settings, int originX, DoubleBinaryOperator profile) {
        List<Reach> reaches = coastalRuns(settings, originX, profile);
        assertEquals(1, reaches.size());
        return reaches.get(0);
    }

    private static List<Reach> coastalRuns(HydrologySettings settings, int originX, DoubleBinaryOperator profile) {
        int width = 30;
        DemGrid surface = new DemGrid(originX, 0, CELL, width, 3);
        Arrays.fill(surface.values(), 90f);
        int[] receivers = new int[width * 3];
        Arrays.fill(receivers, -1);
        float[] accumulation = new float[width * 3];
        BitSet channels = new BitSet(width * 3);
        for (int i = 0; i < width; i++) {
            int cell = surface.index(i, 1);
            receivers[cell] = i + 1 < width ? surface.index(i + 1, 1) : -1;
            accumulation[cell] = (i + 1) * 1000f;
            if (i + 1 < width) {
                channels.set(cell);
            }
        }
        surface.set(width - 1, 1, 30f);
        double mouthX = originX + (width - 1) * CELL;
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> profile.applyAsDouble(mouthX, x)), FINE, false, 1 << 16);
        List<Reach> shaped = new ReachShaper(settings).shape(WINDOW, surface, receivers, accumulation, channels,
                SeaCells.atOrBelow(surface, SEA_LEVEL), List.of(), fine, SEED).reaches();
        return SeaApproach.apply(shaped, List.of(), (x, z) -> profile.applyAsDouble(mouthX, x), SEA_LEVEL);
    }

    private static Reach coastalRun(HydrologySettings settings, boolean ocean) {
        return coastalRun(settings, ocean, 0.08D);
    }

    private static Reach coastalRun(HydrologySettings settings, boolean ocean, double rise) {
        int width = 24;
        DemGrid surface = new DemGrid(0, 0, CELL, width, 3);
        Arrays.fill(surface.values(), 60f);
        int[] receivers = new int[width * 3];
        Arrays.fill(receivers, -1);
        float[] accumulation = new float[width * 3];
        BitSet channels = new BitSet(width * 3);
        for (int i = 0; i < width; i++) {
            int cell = surface.index(i, 1);
            receivers[cell] = i + 1 < width ? surface.index(i + 1, 1) : -1;
            accumulation[cell] = (i + 1) * 1000f;
            if (i + 1 < width) {
                channels.set(cell);
            }
        }
        if (ocean) {
            surface.set(width - 1, 1, 30f);
        }
        float mouthX = (width - 1) * CELL;
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> SEA_LEVEL + 1D + rise * Math.max(0D, mouthX - x)), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, surface, receivers, accumulation, channels,
                SeaCells.atOrBelow(surface, SEA_LEVEL), List.of(), fine, SEED);
        assertEquals(1, shaped.reaches().size());
        return shaped.reaches().get(0);
    }
}
