package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.config.IrisHydrologyTier;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.Network;
import art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.Terrain;
import art.arcane.iris.testsupport.SeaCells;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.FINE;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.SEED;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.WINDOW;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.byId;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.disk;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.feeders;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.flow;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.fractal;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.incoming;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.network;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.outletGrid;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.settings;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.shape;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ReachShaperWidthTest {
    private static float[] plungeShare(Reach reach) {
        boolean[] mouth = new boolean[reach.style().length];
        for (int point = 0; point < mouth.length; point++) {
            mouth[point] = reach.style()[point] == ReachStyle.MOUTH;
        }
        return ReachShaper.plungeFlare(reach.grade(), reach.style(), mouth, ReachShaper.distances(reach.xs(), reach.zs()), 0f, reach.tier().waterfallMinDrop());
    }

    private static float channelMaximum(Reach reach) {
        float[] pool = plungeShare(reach);
        float widest = 0f;
        for (int point = 0; point < pool.length; point++) {
            widest = pool[point] > 0f ? widest : Math.max(widest, reach.halfWidth()[point]);
        }
        return widest;
    }

    @Test
    public void widthFollowsSqrtCatchment() {
        HydrologySettings settings = settings(config -> config.setTiers(new KList<>(new IrisHydrologyTier()
                .setHalfWidth(new KList<>(0.5D, 64D)))));
        HydrologyTier tier = settings.tiers().get(0);
        Network network = network(settings, fractal(SEED + 1L), 64, 64, 2000f, false);
        ShapedNetwork shaped = shape(settings, network);
        float[] quadrupled = network.accumulation().clone();
        for (int cell = 0; cell < quadrupled.length; cell++) {
            quadrupled[cell] *= 4f;
        }
        ShapedNetwork wider = new ReachShaper(settings).shape(WINDOW, network.grid(), network.receivers(), quadrupled, network.channels(),
                SeaCells.atOrBelow(network.grid(), SEA_LEVEL), network.ponds(), network.fine(), SEED);
        Map<Long, Reach> widerById = byId(wider.reaches());
        Map<Long, Integer> incoming = incoming(shaped.reaches());
        int compared = 0;
        int tapered = 0;
        for (Reach reach : shaped.reaches()) {
            int last = reach.xs().length - 1;
            for (int index = 0; index <= last; index++) {
                assertEquals(tier.depth(reach.halfWidth()[index]), reach.depth()[index], 0f);
            }
            boolean head = !incoming.containsKey(reach.id());
            if (firstBeyond(reach, head ? 24f : 16f) < 0) {
                continue;
            }
            float expected = tier.minHalfWidth() + tier.widthFactor() * (float) Math.sqrt(reach.catchment() / 2500f);
            assertEquals(reach.toString(), expected, reach.halfWidth()[last], 1e-3f);
            Reach scaled = widerById.get(reach.id());
            assertNotNull(scaled);
            assertEquals(4f * reach.catchment(), scaled.catchment(), 1e-2f * reach.catchment());
            float growth = (scaled.halfWidth()[scaled.xs().length - 1] - tier.minHalfWidth()) / (reach.halfWidth()[last] - tier.minHalfWidth());
            assertEquals(reach.toString(), 2f, growth, 1e-3f);
            compared++;
            if (head) {
                assertTrue(reach.toString(), reach.halfWidth()[0] < 0.5f * reach.halfWidth()[firstBeyond(reach, 24f)]);
                tapered++;
            }
        }
        assertTrue("compared " + compared, compared >= 20);
        assertTrue("tapered heads " + tapered, tapered >= 5);
    }

    @Test
    public void waistRuleNeverNarrowsBelowHalfUpstreamMax() {
        HydrologySettings settings = settings(config -> config.setTiers(new KList<>(
                new IrisHydrologyTier().setHalfWidth(new KList<>(4D, 6D)),
                new IrisHydrologyTier().setName("river").setMinCatchment(20000D).setHalfWidth(new KList<>(0.5D, 2D)))));
        ShapedNetwork shaped = shape(settings, network(settings, fractal(SEED + 2L), 64, 64, 2000f, false));
        Map<Long, Float> upstreamMax = new HashMap<>();
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Reach reach : shaped.reaches()) {
                if (reach.downstreamId() == 0L) {
                    continue;
                }
                float carried = Math.max(upstreamMax.getOrDefault(reach.id(), 0f), channelMaximum(reach));
                if (carried > upstreamMax.getOrDefault(reach.downstreamId(), 0f)) {
                    upstreamMax.put(reach.downstreamId(), carried);
                    changed = true;
                }
            }
        }
        int widened = 0;
        for (Reach reach : shaped.reaches()) {
            float running = upstreamMax.getOrDefault(reach.id(), 0f);
            float[] pool = plungeShare(reach);
            for (int index = 0; index < reach.halfWidth().length; index++) {
                assertTrue(reach + " at " + index, reach.halfWidth()[index] >= 0.5f * running - 1e-6f);
                running = pool[index] > 0f ? running : Math.max(running, reach.halfWidth()[index]);
                widened += reach.halfWidth()[index] > reach.tier().maxHalfWidth() ? 1 : 0;
            }
        }
        assertTrue("points widened past their tier by the waist rule " + widened, widened > 0);
    }

    @Test
    public void junctionWidthBlendsOverSixteenBlocks() {
        HydrologySettings settings = settings(config -> config.setTiers(new KList<>(
                new IrisHydrologyTier().setHalfWidth(new KList<>(1D, 3D)),
                new IrisHydrologyTier().setName("river").setMinCatchment(6000D).setHalfWidth(new KList<>(8D, 12D)))));
        DemGrid flat = outletGrid();
        int[] receivers = new int[flat.values().length];
        Arrays.fill(receivers, -1);
        float[] accumulation = new float[receivers.length];
        BitSet channels = new BitSet(receivers.length);
        for (int i = 0; i < 12; i++) {
            flow(flat, receivers, accumulation, channels, i, 8, i + 1, 8, 2000f + 10f * i);
        }
        for (int j = 0; j < 8; j++) {
            flow(flat, receivers, accumulation, channels, 12, j, 12, j + 1, 3500f + 10f * j);
        }
        for (int i = 12; i < flat.width(); i++) {
            flow(flat, receivers, accumulation, channels, i, 8, i + 1 < flat.width() ? i + 1 : -1, 8, 6400f);
        }
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> 100D), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, flat, receivers, accumulation, channels,
                SeaCells.atOrBelow(flat, SEA_LEVEL), List.of(), fine, SEED);
        Map<Long, List<Reach>> feeders = feeders(shaped.reaches());
        assertEquals("one confluence " + feeders.keySet(), 1, feeders.size());
        Map.Entry<Long, List<Reach>> confluence = feeders.entrySet().iterator().next();
        assertEquals("two feeders", 2, confluence.getValue().size());
        Reach downstream = byId(shaped.reaches()).get(confluence.getKey());
        float widest = 0f;
        for (Reach feeder : confluence.getValue()) {
            assertEquals("feeders are streams", "stream", feeder.tier().name());
            widest = Math.max(widest, feeder.halfWidth()[feeder.halfWidth().length - 1]);
        }
        assertEquals("the merged catchment is a river", "river", downstream.tier().name());
        float law = downstream.tier().halfWidth(downstream.catchment());
        assertTrue("streams " + widest + " join a river " + law, widest < 0.5f * law);
        float along = 0f;
        float previous = widest;
        int blended = 0;
        for (int point = 0; point < downstream.xs().length; point++) {
            if (point > 0) {
                along += (float) Math.hypot(downstream.xs()[point] - downstream.xs()[point - 1], downstream.zs()[point] - downstream.zs()[point - 1]);
            }
            float halfWidth = downstream.halfWidth()[point];
            float expected = along >= 16f ? law : widest + (law - widest) * (along / 16f);
            assertEquals("half-width " + along + " blocks below the junction", expected, halfWidth, 1e-3f);
            assertTrue("half-width narrows from " + previous + " to " + halfWidth + " at " + along, halfWidth >= previous - 1e-6f);
            assertEquals(downstream.tier().depth(halfWidth), downstream.depth()[point], 0f);
            blended += along > 0f && along < 16f ? 1 : 0;
            previous = halfWidth;
        }
        assertTrue("vertices inside the blend " + blended, blended >= 2);
    }

    @Test
    public void pondOutletTakingATributaryAtItsExitKeepsItsOwnWidth() {
        HydrologySettings settings = settings(config -> config.setTiers(new KList<>(
                new IrisHydrologyTier().setHalfWidth(new KList<>(1D, 3D)),
                new IrisHydrologyTier().setName("river").setMinCatchment(6000D).setHalfWidth(new KList<>(8D, 12D)))));
        DemGrid flat = outletGrid();
        int[] receivers = new int[flat.values().length];
        Arrays.fill(receivers, -1);
        float[] accumulation = new float[receivers.length];
        BitSet channels = new BitSet(receivers.length);
        for (int i = 0; i < flat.width(); i++) {
            flow(flat, receivers, accumulation, channels, i, 8, i + 1 < flat.width() ? i + 1 : -1, 8, i < 13 ? 1600f + 10f * i : 6400f);
        }
        for (int j = flat.depth() - 1; j > 8; j--) {
            flow(flat, receivers, accumulation, channels, 13, j, 13, j - 1, 1500f + 10f * (flat.depth() - j));
        }
        Pond pond = new Pond(71L, PondKind.NATURAL, 99, 94, 104, 64, 100f, disk(96, 64, 5), 0L, 0, "water", 96, 64);
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> Math.hypot(x - 96D, z - 64D) <= 5D ? 94D
                : x <= 104D ? 100D : 100D - 0.5D * (x - 104D)), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, flat, receivers, accumulation, channels,
                SeaCells.atOrBelow(flat, SEA_LEVEL), List.of(pond), fine, SEED);
        Reach outlet = byId(shaped.reaches()).get(shaped.ponds().get(0).outletReachId());
        assertNotNull("the pond drains through an outlet", outlet);
        assertEquals("the outlet is a river", "river", outlet.tier().name());
        Reach tributary = null;
        for (Reach reach : shaped.reaches()) {
            if (reach.downstreamId() == outlet.id()) {
                tributary = reach;
            }
        }
        assertNotNull("a tributary joins the outlet at its exit", tributary);
        float law = outlet.tier().halfWidth(outlet.catchment());
        float tributaryEnd = tributary.halfWidth()[tributary.halfWidth().length - 1];
        assertTrue("the tributary " + tributaryEnd + " is narrower than the outlet " + law, tributaryEnd < 0.5f * law);
        float[] pool = plungeShare(outlet);
        for (int point = 0; point < outlet.xs().length; point++) {
            assertEquals("outlet half-width at point " + point + " (" + outlet.xs()[point] + "," + outlet.zs()[point] + ")",
                    Math.min(outlet.tier().maxHalfWidth(), law * (1f + pool[point])), outlet.halfWidth()[point], 1e-3f);
        }
    }

    private static int firstBeyond(Reach reach, float distance) {
        float travelled = 0f;
        for (int index = 1; index < reach.xs().length; index++) {
            travelled += (float) Math.hypot(reach.xs()[index] - reach.xs()[index - 1], reach.zs()[index] - reach.zs()[index - 1]);
            if (travelled >= distance) {
                return index;
            }
        }
        return -1;
    }
}
