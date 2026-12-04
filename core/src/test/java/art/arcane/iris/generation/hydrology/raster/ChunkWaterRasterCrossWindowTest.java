package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.plan.IndexedWindow;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlan;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.Scene;
import art.arcane.iris.generation.hydrology.water.ConfluenceGrader;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondKind;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachShaper;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.assertWindowOrderFree;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.circle;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.line;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.pond;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.regions;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.settings;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.stepped;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.tier;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ChunkWaterRasterCrossWindowTest {
    @Test
    public void crossWindowLinkNeverRaisesWaterDownstream() {
        HydrologyTier narrow = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        HydrologyTier wide = tier("river", 3f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach downstream = line(82L, wide, 0L, 504f, 200f, 600f, 200f, (x, z) -> x <= 512f ? 69 : Math.max(60, 69 - (int) ((x - 512f) / 4f)));
        Reach upstream = line(81L, narrow, downstream.id(), 440f, 200f, 504f, 200f, (x, z) -> 72 - (int) ((x - 440f) / 10f));
        int upstreamEnd = upstream.grade()[upstream.grade().length - 1];
        assertEquals(66, upstreamEnd);
        assertTrue("the downstream owner starts above the upstream end", downstream.grade()[0] > upstreamEnd);
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(upstream).reach(downstream);
        int previous = Integer.MAX_VALUE;
        for (int x = 440; x <= 600; x++) {
            int head = scene.head(x, 200);
            assertNotEquals("centre line is water at x=" + x, Integer.MIN_VALUE, head);
            assertTrue("water rises from " + previous + " to " + head + " at x=" + x, head <= previous);
            if (x >= 504 && x <= 520) {
                assertTrue("water near the link stays at or below the upstream end at x=" + x, head <= upstreamEnd);
            }
            previous = head;
        }
        assertFalse("widths blend from the narrow upstream end", scene.water(506, 203));
        assertTrue("the full downstream width returns past the blend", scene.water(540, 203));
        ChunkWaterRaster forward = scene.raster(31, 12);
        List<IndexedWindow> reversed = new ArrayList<>(scene.windows(31, 12));
        Collections.reverse(reversed);
        ChunkWaterRaster backward = new ChunkRasterizer(scene.settings, ChannelFluids.TIER).rasterize(31, 12, scene.natural::applyAsInt, reversed, scene.regions(31, 12));
        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                assertEquals(forward.waterHead(lx, lz), backward.waterHead(lx, lz));
                assertEquals(forward.terrainHeight(lx, lz), backward.terrainHeight(lx, lz));
            }
        }
    }

    @Test
    public void aPondOutletNeverStartsAboveTheComposedPond() {
        HydrologyTier narrow = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach outlet = line(91L, narrow, 0L, 236f, 200f, 320f, 200f, (x, z) -> 72 - (int) ((x - 236f) / 12f));
        Pond pond = new Pond(90L, PondKind.NATURAL, 68, 60, 228, 200, 69.5f, circle(212, 200, 20, 4), outlet.id(), 0, "water", 212, 200);
        assertTrue("the outlet owner starts above the pond", outlet.grade()[0] > pond.level());
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(outlet).pond(pond);
        for (int x = 238; x <= 320; x++) {
            int head = scene.head(x, 200);
            assertNotEquals("centre line is water at x=" + x, Integer.MIN_VALUE, head);
            assertTrue("outlet water at " + head + " above the pond at x=" + x, head <= pond.level());
        }
    }

    @Test
    public void ledInOutletMeetsItsFeedersAcrossAWindowLine() {
        HydrologyTier river = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach outlet = ledIn(line(191L, river, 0L, 516f, 200f, 600f, 200f, (x, z) -> Math.max(60, 68 - (int) ((x - 516f) / 10f))), 503f, 200f);
        Reach feeder = line(192L, river, outlet.id(), 516f, 120f, 516f, 200f, (x, z) -> z < 160f ? 70 : 66);
        Pond pond = new Pond(190L, PondKind.NATURAL, 68, 60, 504, 200, 69.5f, circle(488, 200, 16, 1), outlet.id(), 0, "water", 488, 200);
        assertTrue("the lead-in starts in the pond", pond.mask().contains(503, 200));
        assertEquals(new WindowKey(0, 0), WindowKey.containing(503, 200));
        assertEquals(new WindowKey(1, 0), WindowKey.containing(516, 200));
        int feederEnd = feeder.grade()[feeder.grade().length - 1];
        assertTrue("the outlet owner starts above its feeder's end", outlet.grade()[1] > feederEnd);
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(outlet).reach(feeder).pond(pond);
        for (int x = 516; x <= 600; x++) {
            int head = scene.head(x, 200);
            assertNotEquals("centre line is water at x=" + x, Integer.MIN_VALUE, head);
            assertTrue("outlet water at " + head + " above its feeder's end " + feederEnd + " at x=" + x, head <= feederEnd);
        }
    }

    @Test
    public void ledInOutletKeepsItsOwnWidthBelowATributaryAcrossAWindowLine() {
        HydrologyTier narrow = tier("river", 1f, 0.5f, 4, IrisBankStyle.SMOOTH);
        HydrologyTier medium = tier("river", 4f, 0.5f, 4, IrisBankStyle.SMOOTH);
        HydrologyTier wide = tier("river", 8f, 0.5f, 4, IrisBankStyle.SMOOTH);
        assertEquals(new WindowKey(0, 0), WindowKey.containing(508, 200));
        assertEquals(new WindowKey(1, 0), WindowKey.containing(600, 200));

        Scene spout = outletBelowATributary(medium, narrow);
        for (int x = 497; x <= 530; x++) {
            assertTrue("the outlet keeps its half-width 4 below a narrow tributary at x=" + x, spout.water(x, 203) && spout.water(x, 197));
            assertFalse("the outlet is no wider than its half-width 4 at x=" + x, spout.water(x, 205));
        }

        Scene flood = outletBelowATributary(narrow, wide);
        assertFalse("the outlet keeps its half-width 1 below a wide tributary on the lip", flood.water(500, 205));
        assertFalse("the outlet keeps its half-width 1 below a wide tributary 9 blocks below the junction", flood.water(517, 202));
        assertTrue("the outlet centre line stays water", flood.water(517, 200));
    }

    @Test
    public void lakeOutletKeepsItsOwnWidthBelowATributaryAcrossAWindowLine() {
        HydrologyTier narrow = tier("river", 1f, 0.5f, 4, IrisBankStyle.SMOOTH);
        HydrologyTier medium = tier("river", 4f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach plain = line(231L, medium, 0L, 508f, 200f, 600f, 200f, (x, z) -> 66);
        ReachStyle[] style = plain.style().clone();
        for (int point = 0; point < style.length; point++) {
            style[point] = plain.xs()[point] - plain.xs()[0] <= 8f ? ReachStyle.POND_OUTLET : style[point];
        }
        Reach outlet = new Reach(plain.id(), plain.tier(), plain.downstreamId(), plain.xs(), plain.zs(), plain.grade(), plain.halfWidth(),
                plain.depth(), style, plain.catchment());
        Reach tributary = line(232L, narrow, outlet.id(), 508f, 120f, 508f, 200f, (x, z) -> 66);
        Pond lake = pond(230L, PondKind.LAKE, 66, circle(480, 200, 24, 4), 480, 200, 0).withOutletReachId(outlet.id());
        assertEquals(new WindowKey(0, 0), WindowKey.containing(508, 200));
        assertEquals(new WindowKey(1, 0), WindowKey.containing(600, 200));
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 75).lake(lake).reach(outlet).reach(tributary);
        for (int x = 510; x <= 530; x++) {
            assertTrue("the lake outlet keeps its half-width 4 below a narrow tributary at x=" + x, scene.water(x, 203) && scene.water(x, 197));
            assertFalse("the lake outlet is no wider than its half-width 4 at x=" + x, scene.water(x, 205));
        }
    }

    @Test
    public void skippedLeadInKeepsTheOutletJunctionAtItsFirstVertex() {
        HydrologyTier river = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach outlet = line(201L, river, 0L, 255f, 200f, 335f, 200f, (x, z) -> 68);
        Reach feeder = line(202L, river, outlet.id(), 255f, 140f, 255f, 200f, (x, z) -> 66);
        Reach upstream = line(203L, river, feeder.id(), 255f, 60f, 255f, 140f, (x, z) -> z < 100f ? 70 : 62);
        Pond pond = new Pond(200L, PondKind.NATURAL, 68, 60, 235, 200, 69.5f, circle(235, 200, 8, 1), outlet.id(), 0, "water", 235, 200);
        assertFalse("the outlet starts off the pond", pond.mask().contains(255, 200));
        assertNotEquals("the first two outlet vertices straddle a corner-block line",
                Math.floorDiv((int) Math.floor(outlet.xs()[0]) + WindowKey.SIZE / 2, WindowKey.SIZE),
                Math.floorDiv((int) Math.floor(outlet.xs()[1]) + WindowKey.SIZE / 2, WindowKey.SIZE));
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(outlet).reach(feeder).reach(upstream).pond(pond);
        for (int x = 260; x <= 335; x++) {
            int head = scene.head(x, 200);
            assertNotEquals("centre line is water at x=" + x, Integer.MIN_VALUE, head);
            assertTrue("outlet water at " + head + " above the resolved feeder end 62 at x=" + x, head <= 62);
        }
    }

    @Test
    public void crossWindowFeederSettlesIntoALowerDownstreamStart() {
        HydrologyTier narrow = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        HydrologyTier wide = tier("river", 3f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach downstream = line(222L, wide, 0L, 504f, 200f, 600f, 200f, (x, z) -> Math.max(56, 62 - (int) ((x - 504f) / 8f)));
        Reach feeder = line(221L, narrow, downstream.id(), 440f, 200f, 504f, 200f, (x, z) -> x < 460f ? 68 : 66);
        int start = downstream.grade()[0];
        int last = feeder.xs().length - 1;
        assertEquals(new WindowKey(0, 0), WindowKey.containing(504, 200));
        assertEquals(new WindowKey(1, 0), WindowKey.containing(600, 200));
        assertTrue("the downstream owner starts below the feeder's end", start < feeder.grade()[last]);
        float pool = downstream.halfWidth()[0] + feeder.halfWidth()[last] + ConfluenceGrader.POOL_MARGIN;
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(feeder).reach(downstream);
        int previous = Integer.MAX_VALUE;
        for (int x = 440; x <= 600; x++) {
            int head = scene.head(x, 200);
            assertNotEquals("centre line is water at x=" + x, Integer.MIN_VALUE, head);
            assertTrue("water rises from " + previous + " to " + head + " at x=" + x, head <= previous);
            if (x >= 504f - pool && x <= 504) {
                assertTrue("feeder water at " + head + " above the downstream start " + start + " at x=" + x, head <= start);
            }
            previous = head;
        }
        assertEquals("the feeder keeps its own water upstream", 68, scene.head(450, 200));
        assertWindowOrderFree(scene, 27, 37, 12);
    }

    @Test
    public void clampedSeamDropsAreStyledAsFalls() {
        HydrologyTier narrow = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        HydrologyTier wide = tier("river", 3f, 0.5f, 4, IrisBankStyle.SMOOTH);
        assertEquals(6, narrow.waterfallMinDrop());
        Reach low = line(232L, wide, 0L, 504f, 200f, 600f, 200f, (x, z) -> 62);
        Reach hanging = line(231L, narrow, low.id(), 440f, 200f, 504f, 200f, (x, z) -> 70);
        Scene falls = new Scene(settings(new IrisHydrology()), (x, z) -> 90).reach(hanging).reach(low);
        int bank = (int) Math.ceil(low.xs()[0] - low.halfWidth()[0]);
        assertTrue("the feeder stands more than the margin lowering above the downstream start",
                70 - 62 > ConfluenceGrader.MARGIN_LOWERING);
        assertEquals("the feeder keeps its level beside the receiving bank", 70, falls.head(bank - 1, 200));
        assertEquals(62, falls.head(bank, 200));
        assertEquals("an 8-block drop is a waterfall at the receiving bank", WaterRole.WATERFALL, falls.role(bank, 200));
        Reach steep = line(233L, narrow, low.id(), 440f, 200f, 504f, 200f, (x, z) -> x >= 496f ? 66 : Math.min(80, 66 + (int) ((496f - x) / 2f)));
        Scene cascade = new Scene(settings(new IrisHydrology()), (x, z) -> 90).reach(steep).reach(low);
        assertEquals(66, cascade.head(496, 200));
        assertEquals(62, cascade.head(497, 200));
        assertEquals("a 4-block settled drop is a cascade", WaterRole.CASCADE, cascade.role(497, 200));
        Reach stepped = line(235L, wide, 0L, 504f, 200f, 600f, 200f, (x, z) -> x < 520f ? 70 : 63);
        Reach level = line(234L, narrow, stepped.id(), 440f, 200f, 504f, 200f, (x, z) -> 66);
        assertEquals(ReachStyle.WATERFALL, stepped.style()[8]);
        Scene clamped = new Scene(settings(new IrisHydrology()), (x, z) -> 90).reach(level).reach(stepped);
        assertEquals(66, clamped.head(518, 200));
        assertEquals(62, clamped.head(519, 200));
        assertEquals("a waterfall clamped to a 3-block drop is a cascade", WaterRole.CASCADE, clamped.role(519, 200));
    }

    @Test
    public void crossWindowFeederSettlesToItsDownstreamOutletsPond() {
        HydrologyTier river = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach outlet = ledIn(line(281L, river, 0L, 508f, 200f, 600f, 200f, (x, z) -> 68), 503f, 200f);
        Reach feeder = line(282L, river, outlet.id(), 508f, 120f, 508f, 200f, (x, z) -> 68);
        Pond pond = new Pond(280L, PondKind.NATURAL, 64, 56, 504, 200, 65.5f, circle(488, 200, 16, 1), outlet.id(), 0, "water", 488, 200);
        assertTrue("the lead-in starts in the pond", pond.mask().contains(503, 200));
        assertEquals(new WindowKey(0, 0), WindowKey.containing(508, 200));
        assertEquals(new WindowKey(1, 0), WindowKey.containing(600, 200));
        assertTrue("the pond sits below the outlet's planned start", pond.level() < outlet.grade()[0]);
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(outlet).reach(feeder).pond(pond);
        int previous = Integer.MAX_VALUE;
        for (int z = 120; z <= 199; z++) {
            int head = scene.head(508, z);
            assertNotEquals("feeder centre line is water at z=" + z, Integer.MIN_VALUE, head);
            assertTrue("water rises from " + previous + " to " + head + " at z=" + z, head <= previous);
            if (z >= 194) {
                assertTrue("feeder water at " + head + " above the outlet's pond " + pond.level() + " at z=" + z, head <= pond.level());
            }
            previous = head;
        }
        for (int x = 508; x <= 600; x++) {
            assertTrue("outlet water above its pond at x=" + x, scene.head(x, 200) <= pond.level());
        }
    }

    @Test
    public void fullyPooledShortFeederKeepsItsStartForItsOwnFeeders() {
        HydrologyTier narrow = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        HydrologyTier wide = tier("river", 3f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach low = line(292L, wide, 0L, 504f, 200f, 600f, 200f, (x, z) -> 62);
        Reach stub = line(291L, narrow, low.id(), 498f, 200f, 504f, 200f, (x, z) -> 66);
        Reach upstream = line(290L, narrow, stub.id(), 440f, 200f, 498f, 200f, (x, z) -> 66);
        assertEquals(4, stub.xs().length);
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 90).reach(upstream).reach(stub).reach(low);
        assertEquals("the stub keeps its start level for the reach that feeds it", 66, scene.head(498, 200));
        assertEquals(62, scene.head(499, 200));
        assertEquals("the stub drops inside itself as a cascade", WaterRole.CASCADE, scene.role(499, 200));
        int previous = Integer.MAX_VALUE;
        for (int x = 440; x <= 600; x++) {
            int head = scene.head(x, 200);
            assertNotEquals("centre line is water at x=" + x, Integer.MIN_VALUE, head);
            assertTrue("water rises from " + previous + " to " + head + " at x=" + x, head <= previous);
            previous = head;
        }
    }

    @Test
    public void crossWindowFedStartOneBlockAboveTheJunctionJoinsIt() {
        HydrologyTier narrow = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        HydrologyTier wide = tier("river", 3f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach low = line(342L, wide, 0L, 504f, 200f, 600f, 200f, (x, z) -> 61);
        Reach stub = line(341L, narrow, low.id(), 498f, 200f, 504f, 200f, (x, z) -> 62);
        Reach upstream = line(340L, narrow, stub.id(), 440f, 200f, 498f, 200f, (x, z) -> 62);
        assertEquals(new WindowKey(0, 0), WindowKey.containing(504, 200));
        assertEquals(new WindowKey(1, 0), WindowKey.containing(600, 200));
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 90).reach(upstream).reach(stub).reach(low);
        assertEquals("the stub's start one block above the junction joins it", 60, scene.head(498, 200));
        int previous = Integer.MAX_VALUE;
        for (int x = 440; x <= 600; x++) {
            int head = scene.head(x, 200);
            assertNotEquals("centre line is water at x=" + x, Integer.MIN_VALUE, head);
            assertTrue("water rises from " + previous + " to " + head + " at x=" + x, head <= previous);
            if (head < previous && previous != Integer.MAX_VALUE) {
                assertEquals("the step at x=" + x + " is styled", WaterRole.CASCADE, scene.role(x, 200));
            }
            previous = head;
        }
        assertWindowOrderFree(scene, 27, 37, 12);
    }

    @Test
    public void crossWindowSettlingKeepsAStepAtTheEndOfAnOutletZone() {
        HydrologyTier narrow = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        HydrologyTier wide = tier("river", 3f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach low = line(332L, wide, 0L, 504f, 200f, 600f, 200f, (x, z) -> 62);
        Reach drawn = line(331L, narrow, low.id(), 492f, 200f, 504f, 200f, (x, z) -> x < 500f ? 66 : 65);
        boolean[] zone = new boolean[drawn.xs().length];
        for (int point = 0; point < zone.length; point++) {
            zone[point] = drawn.xs()[point] - drawn.xs()[0] <= 8f;
        }
        ReachStyle[] style = ReachShaper.styles(drawn.grade(), new boolean[zone.length], zone, narrow.waterfallMinDrop(), SEA_LEVEL, narrow.stepHeight());
        assertEquals("the last outlet zone point steps down one block, shown as two", ReachStyle.CASCADE, style[4]);
        assertTrue("the step lies at the end of the outlet zone", zone[4] && !zone[5]);
        Reach outlet = new Reach(drawn.id(), narrow, drawn.downstreamId(), drawn.xs(), drawn.zs(), drawn.grade(), drawn.halfWidth(), drawn.depth(),
                style, drawn.catchment());
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(outlet).reach(low);
        for (int x = 492; x <= 498; x++) {
            assertEquals("outlet zone water at x=" + x, 66, scene.head(x, 200));
        }
        assertEquals("the outlet zone keeps the step at its last point", 64, scene.head(500, 200));
        assertEquals(62, scene.head(502, 200));
        assertWindowOrderFree(scene, 30, 32, 12);
    }

    @Test
    public void crossWindowSettlingKeepsAnOutletsHeldLipAtThePondLevel() {
        HydrologyTier narrow = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        HydrologyTier wide = tier("river", 3f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach low = line(322L, wide, 0L, 504f, 200f, 600f, 200f, (x, z) -> 62);
        Reach shore = line(321L, narrow, low.id(), 486f, 200f, 504f, 200f, (x, z) -> 66);
        ReachStyle[] style = shore.style().clone();
        for (int point = 0; point < style.length; point++) {
            style[point] = shore.xs()[point] - shore.xs()[0] <= 8f ? ReachStyle.POND_OUTLET : style[point];
        }
        Reach outlet = new Reach(shore.id(), shore.tier(), shore.downstreamId(), shore.xs(), shore.zs(), shore.grade(), shore.halfWidth(),
                shore.depth(), style, shore.catchment());
        Pond pond = new Pond(320L, PondKind.NATURAL, 66, 58, 490, 202, 67.5f, circle(490, 210, 8, 1), outlet.id(), 0, "water", 490, 210);
        assertFalse("the outlet is not led in", pond.mask().contains(486, 200));
        assertEquals("the lip vertices past the outlet zone run", ReachStyle.RUN, outlet.style()[7]);
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(outlet).reach(low).pond(pond);
        for (int x = 487; x <= 500; x++) {
            assertEquals("outlet water along its pond's lip at x=" + x, pond.level(), scene.head(x, 200));
        }
        assertEquals("the outlet drops into the lower river past its lip", WaterRole.CASCADE, scene.role(501, 200));
    }

    @Test
    public void crossWindowSettlingHoldsAPondsLipButNotALakes() {
        HydrologyTier narrow = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        HydrologyTier wide = tier("river", 3f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach low = line(342L, wide, 0L, 504f, 200f, 600f, 200f, (x, z) -> 62);
        Reach shore = line(341L, narrow, low.id(), 486f, 200f, 504f, 200f, (x, z) -> 66);
        ReachStyle[] style = shore.style().clone();
        for (int point = 0; point < style.length; point++) {
            style[point] = shore.xs()[point] - shore.xs()[0] <= 8f ? ReachStyle.POND_OUTLET : style[point];
        }
        Reach outlet = new Reach(shore.id(), shore.tier(), shore.downstreamId(), shore.xs(), shore.zs(), shore.grade(), shore.halfWidth(),
                shore.depth(), style, shore.catchment());
        Pond pond = new Pond(340L, PondKind.NATURAL, 66, 58, 490, 202, 67.5f, circle(490, 210, 8, 1), outlet.id(), 0, "water", 490, 210);
        Pond lake = new Pond(340L, PondKind.LAKE, 66, 58, 490, 202, 67.5f, circle(490, 210, 8, 1), outlet.id(), 0, "water", 490, 210);
        Scene held = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(outlet).reach(low).pond(pond);
        Scene free = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(outlet).reach(low).lake(lake);
        for (int x = 497; x <= 500; x++) {
            assertEquals("a pond's outlet stays at its level along the lip at x=" + x, pond.level(), held.head(x, 200));
            assertEquals("a lake's outlet settles to the lower river along the lip at x=" + x, low.grade()[0], free.head(x, 200));
        }
    }

    @Test
    public void sharedOutletWithoutALeadInClampsToTheLastPondInItsPlan() {
        HydrologyTier river = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach outlet = line(311L, river, 0L, 300f, 200f, 380f, 200f, (x, z) -> 68);
        Pond low = new Pond(310L, PondKind.NATURAL, 64, 56, 290, 200, 65.5f, circle(280, 200, 10, 1), outlet.id(), 0, "water", 280, 200);
        Pond high = new Pond(312L, PondKind.NATURAL, 68, 60, 300, 224, 69.5f, circle(300, 230, 6, 1), outlet.id(), 0, "water", 300, 230);
        assertFalse(low.mask().contains(300, 200));
        assertFalse(high.mask().contains(300, 200));
        for (boolean highLast : new boolean[]{true, false}) {
            Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(outlet);
            if (highLast) {
                scene.pond(low).pond(high);
            } else {
                scene.pond(high).pond(low);
            }
            int expected = highLast ? high.level() : low.level();
            for (int x = 302; x <= 320; x++) {
                assertEquals("outlet water with the " + (highLast ? "higher" : "lower") + " pond last at x=" + x, expected, scene.head(x, 200));
            }
        }
    }

    @Test
    public void aDownstreamReachOwnedByTwoWindowsFailsClosed() {
        HydrologyTier river = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach downstream = line(332L, river, 0L, 504f, 200f, 600f, 200f, (x, z) -> 62);
        Reach feeder = line(331L, river, downstream.id(), 440f, 200f, 504f, 200f, (x, z) -> 66);
        List<IndexedWindow> windows = new ArrayList<>();
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                WindowKey key = new WindowKey(dx, dz);
                List<Reach> owned = key.equals(new WindowKey(0, 0)) ? List.of(feeder)
                        : key.equals(new WindowKey(1, 0)) || key.equals(new WindowKey(1, -1)) ? List.of(downstream) : List.of();
                windows.add(new IndexedWindow(new WindowPlan(key, owned, List.of()), ReachIndex.build(key, owned, List.of())));
            }
        }
        ChunkRasterizer rasterizer = new ChunkRasterizer(settings(new IrisHydrology()), ChannelFluids.TIER);
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> rasterizer.rasterize(31, 12, (x, z) -> 75, windows, regions(31, 12, List.of())));
        assertTrue(failure.getMessage(), failure.getMessage().contains("Reach " + downstream.id() + " is owned by window"));
    }

    @Test
    public void crossWindowJunctionDropsSpreadOnTiersWithoutCascades() {
        HydrologyTier gentle = new HydrologyTier("stream", 0f, 2f, 2f, 0f, 0.5f, 1, false, 6, 2, 4, IrisBankStyle.SMOOTH,
                new HydrologyTier.Estuary(48, 2.5f), new HydrologyTier.Delta(0, 35f, 64), new IrisHydrologyMaterials(), "water", List.of());
        HydrologyTier wide = tier("river", 3f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach low = line(262L, wide, 0L, 504f, 200f, 600f, 200f, (x, z) -> 62);
        Reach steep = line(261L, gentle, low.id(), 440f, 200f, 504f, 200f, (x, z) -> x >= 496f ? 66 : Math.min(80, 66 + (int) ((496f - x) / 2f)));
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 90).reach(steep).reach(low);
        for (int x = 441; x <= 504; x++) {
            int drop = scene.head(x - 1, 200) - scene.head(x, 200);
            assertTrue("a " + drop + "-block step at x=" + x, drop >= 0 && drop <= 2);
            assertEquals("channel role at x=" + x, WaterRole.CHANNEL, scene.role(x, 200));
        }
    }

    @Test
    public void crossWindowWidthBlendKeepsAnAlreadyFlaredDownstream() {
        HydrologyTier narrow = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        HydrologyTier wide = tier("river", 8f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach plain = line(241L, narrow, 0L, 504f, 200f, 600f, 200f, (x, z) -> 66);
        Reach feeder = line(242L, wide, plain.id(), 440f, 200f, 504f, 200f, (x, z) -> 66);
        Reach flared = flared(plain, feeder.halfWidth()[feeder.xs().length - 1]);
        Scene unflared = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(feeder).reach(plain);
        Scene preflared = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(feeder).reach(flared);
        assertTrue("half the feeder's width remains 8 blocks below the junction", unflared.water(512, 204));
        assertFalse("the flare is linear 8 blocks below the junction", unflared.water(512, 206));
        for (int x = 504; x <= 530; x++) {
            for (int z = 188; z <= 212; z++) {
                assertEquals("water head at " + x + "," + z, unflared.head(x, z), preflared.head(x, z));
                assertEquals("terrain at " + x + "," + z, unflared.terrain(x, z), preflared.terrain(x, z));
            }
        }
    }

    @Test
    public void sharedOutletClampsToThePondItLeadsOutOf() {
        HydrologyTier river = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach outlet = ledIn(line(251L, river, 0L, 516f, 200f, 600f, 200f, (x, z) -> Math.max(60, 68 - (int) ((x - 516f) / 10f))), 503f, 200f);
        Pond source = new Pond(250L, PondKind.NATURAL, 68, 60, 504, 200, 69.5f, circle(488, 200, 16, 1), outlet.id(), 0, "water", 488, 200);
        Pond shared = new Pond(252L, PondKind.NATURAL, 64, 58, 540, 234, 65.5f, circle(540, 240, 6, 1), outlet.id(), 0, "water", 540, 240);
        assertTrue("the lead-in starts in the source pond", source.mask().contains(503, 200));
        assertFalse("the lead-in starts off the shared pond", shared.mask().contains(503, 200));
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(outlet).pond(source).pond(shared);
        for (int x = 517; x <= 524; x++) {
            assertEquals("outlet water at the level of the pond it leads out of at x=" + x, 68, scene.head(x, 200));
        }
    }

    private static Reach ledIn(Reach reach, float x, float z) {
        int count = reach.xs().length + 1;
        float[] xs = new float[count];
        float[] zs = new float[count];
        int[] grade = new int[count];
        float[] halfWidth = new float[count];
        float[] depth = new float[count];
        ReachStyle[] style = new ReachStyle[count];
        System.arraycopy(reach.xs(), 0, xs, 1, count - 1);
        System.arraycopy(reach.zs(), 0, zs, 1, count - 1);
        System.arraycopy(reach.grade(), 0, grade, 1, count - 1);
        System.arraycopy(reach.halfWidth(), 0, halfWidth, 1, count - 1);
        System.arraycopy(reach.depth(), 0, depth, 1, count - 1);
        System.arraycopy(reach.style(), 0, style, 1, count - 1);
        xs[0] = x;
        zs[0] = z;
        grade[0] = grade[1];
        halfWidth[0] = halfWidth[1];
        depth[0] = depth[1];
        style[0] = style[1];
        return new Reach(reach.id(), reach.tier(), reach.downstreamId(), xs, zs, grade, halfWidth, depth, style, reach.catchment());
    }

    private static Scene outletBelowATributary(HydrologyTier outletTier, HydrologyTier tributaryTier) {
        Reach outlet = ledIn(line(211L, outletTier, 0L, 508f, 200f, 600f, 200f, (x, z) -> 66), 494f, 200f);
        Reach tributary = line(212L, tributaryTier, outlet.id(), 508f, 120f, 508f, 200f, (x, z) -> 66);
        Pond pond = new Pond(210L, PondKind.NATURAL, 66, 58, 496, 200, 67.5f, circle(478, 200, 17, 1), outlet.id(), 0, "water", 478, 200);
        assertTrue("the lead-in starts in the pond", pond.mask().contains(494, 200));
        assertFalse("the junction lies off the pond", pond.mask().contains(508, 200));
        return new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(outlet).reach(tributary).pond(pond);
    }

    private static Reach flared(Reach reach, float width) {
        int count = reach.xs().length;
        float[] halfWidth = new float[count];
        float[] depth = new float[count];
        float along = 0f;
        for (int point = 0; point < count; point++) {
            if (point > 0) {
                along += (float) Math.hypot(reach.xs()[point] - reach.xs()[point - 1], reach.zs()[point] - reach.zs()[point - 1]);
            }
            halfWidth[point] = LinkBlend.blend(width, reach.halfWidth()[point], along);
            depth[point] = reach.tier().depth(halfWidth[point]);
        }
        return new Reach(reach.id(), reach.tier(), reach.downstreamId(), reach.xs(), reach.zs(), reach.grade(), halfWidth, depth,
                reach.style(), reach.catchment());
    }
}
