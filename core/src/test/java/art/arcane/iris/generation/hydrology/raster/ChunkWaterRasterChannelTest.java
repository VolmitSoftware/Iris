package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.IndexedWindow;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlan;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.Scene;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondKind;
import art.arcane.iris.generation.hydrology.water.PondMask;
import art.arcane.iris.generation.hydrology.water.Reach;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntBinaryOperator;

import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.circle;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.column;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.line;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.nearest;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.pack;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.pond;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.regions;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.seededSettings;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.settings;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.stepped;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.tier;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ChunkWaterRasterChannelTest {
    private static final int GENTLE_STEP = 3;

    @Test
    public void flatLakesSkipExtraTerrainSamplingForRiffles() {
        AtomicInteger samples = new AtomicInteger();
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> {
            samples.incrementAndGet();
            return 70;
        }).lake(pond(8L, PondKind.LAKE, 80, circle(8, 8, 100, 1), 8, 8, 0));

        assertEquals(80, scene.raster(0, 0).waterHead(8, 8));
        assertEquals(320, samples.get());
    }

    @Test
    public void shallowStandingWaterRetainsItsFootprintWhenItsHeadLowersOneBlock() {
        int desiredLevel = 75;
        Pond water = pond(9L, PondKind.NATURAL, desiredLevel, circle(-16, -16, 12, 1), -16, -16, 0);
        HydrologySettings settings = settings(new IrisHydrology());
        for (Scene scene : List.of(new Scene(settings, (x, z) -> desiredLevel - 1).pond(water),
                new Scene(settings, (x, z) -> desiredLevel - 1).lake(water))) {
            int wet = 0;
            for (int x = -32; x <= 0; x++) {
                for (int z = -32; z <= 0; z++) {
                    if (!water.mask().contains(x, z)) {
                        continue;
                    }
                    wet++;
                    assertEquals("head at " + x + "," + z, desiredLevel - 1, scene.head(x, z));
                    assertTrue("bed at " + x + "," + z, scene.terrain(x, z) < scene.head(x, z));
                }
            }
            assertTrue("wet footprint " + wet, wet > 400);
            assertEquals(0, scene.leaks(-32, -32, 0, 0));
        }
    }

    @Test
    public void channelBedBelowWaterHead() {
        IntBinaryOperator natural = (x, z) -> x >= 40 && x < 50 ? 82 : 90 + (int) Math.round(2D * Math.sin(x / 9D));
        HydrologyTier river = tier("river", 5f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Scene scene = new Scene(settings(new IrisHydrology()), natural).reach(line(11L, river, 0L, -40f, 8f, 88f, 8f, (x, z) -> 87));
        int channel = 0;
        int pooled = 0;
        for (int x = -32; x < 80; x++) {
            for (int z = -8; z < 24; z++) {
                if (!isChannel(scene.role(x, z))) {
                    continue;
                }
                channel++;
                int bed = scene.terrain(x, z);
                int ground = natural.applyAsInt(x, z);
                assertEquals(86, scene.head(x, z));
                assertTrue("bed " + bed + " below the water head at " + x + "," + z, bed < 86);
                assertTrue("bed never above natural at " + x + "," + z, bed <= ground);
                if (ground < 84) {
                    pooled++;
                    assertEquals("a depression under the channel keeps its natural floor at " + x + "," + z, ground, bed);
                }
            }
            assertTrue("the centre line keeps a submerged bed at x=" + x, 86 - scene.terrain(x, 8) >= 2);
        }
        assertTrue("channel columns " + channel, channel > 900);
        assertTrue("pooled columns " + pooled, pooled > 50);
        List<int[]> water = new ArrayList<>();
        for (int x = -80; x < 128; x++) {
            for (int z = -48; z < 64; z++) {
                if (scene.water(x, z)) {
                    water.add(new int[]{x, z});
                }
            }
        }
        int measured = 0;
        for (int x = -32; x < 80; x++) {
            for (int z = -40; z < 56; z++) {
                if (scene.water(x, z)) {
                    assertEquals(0, scene.shore(x, z));
                    continue;
                }
                int expected = (int) Math.min(ChunkWaterRaster.MAX_SHORE_DISTANCE, Math.ceil(nearest(water, x, z) - 1e-9D));
                int actual = scene.shore(x, z);
                assertTrue("river shore distance " + actual + " against " + expected + " at " + x + "," + z, Math.abs(actual - expected) <= 1);
                measured++;
            }
        }
        assertTrue(measured > 5000);
        assertEquals("far columns sit at the cap", ChunkWaterRaster.MAX_SHORE_DISTANCE, scene.shore(0, -40));
    }

    @Test
    public void channelBedsAndBanksVaryAlongConstantWidthReaches() {
        IrisHydrology config = new IrisHydrology();
        config.getDeformation().setBankNoise(0D);
        HydrologySettings settings = settings(config);
        HydrologyTier river = tier("river", 8f, 0.75f, 24, IrisBankStyle.SMOOTH);
        Reach reach = line(15L, river, 0L, -112f, 0f, 112f, 0f, (x, z) -> 100);
        Scene scene = new Scene(settings, (x, z) -> 120).reach(reach);
        Set<Integer> bedHeights = new HashSet<>();
        Set<Integer> bankHeights = new HashSet<>();
        int previousBed = scene.terrain(-80, 4);
        int previousBank = scene.terrain(-80, 20);
        for (int x = -80; x <= 80; x++) {
            int bed = scene.terrain(x, 4);
            int bank = scene.terrain(x, 20);
            bedHeights.add(bed);
            bankHeights.add(bank);
            assertEquals(100, scene.head(x, 4));
            assertEquals(Integer.MIN_VALUE, scene.head(x, 20));
            assertTrue("depth stays within the tier limit", bed >= 94 && bed < 100);
            assertTrue("bank stays between the water and terrain", bank >= 100 && bank <= 120);
            assertTrue("bed variation remains coherent across chunk boundaries", Math.abs(bed - previousBed) <= 1);
            assertTrue("bank variation remains coherent across chunk boundaries", Math.abs(bank - previousBank) <= 1);
            previousBed = bed;
            previousBank = bank;
        }
        assertTrue("constant-width bed has varying contours", bedHeights.size() >= 3);
        assertTrue("constant-distance bank has varying contours", bankHeights.size() >= 3);
    }

    @Test
    public void pondShelvesAndTapersVaryWithoutChangingWaterCoverage() {
        HydrologySettings settings = settings(new IrisHydrology());
        long[] bits = new long[192 * 64 / 64];
        Arrays.fill(bits, -1L);
        Pond water = pond(16L, PondKind.NATURAL, 100, new PondMask(-96, -32, 1, 192, 64, bits), 0, 0, 0);
        Scene scene = new Scene(settings, (x, z) -> 110).pond(water);
        Set<Integer> shelfHeights = new HashSet<>();
        Set<Integer> deepHeights = new HashSet<>();
        Set<Integer> taperHeights = new HashSet<>();
        for (int x = -64; x <= 64; x++) {
            shelfHeights.add(scene.terrain(x, -28));
            deepHeights.add(scene.terrain(x, 0));
            taperHeights.add(scene.terrain(x, -40));
            for (int z = -48; z <= 47; z++) {
                assertEquals("the shoreline remains fixed", water.mask().contains(x, z), scene.water(x, z));
                if (scene.water(x, z)) {
                    assertEquals(100, scene.head(x, z));
                    assertTrue("pond depth remains bounded", scene.terrain(x, z) >= 92 && scene.terrain(x, z) < 100);
                } else {
                    assertTrue("dry taper stays above water", scene.terrain(x, z) >= 100);
                }
            }
        }
        assertTrue("shelf contours vary along a straight shore", shelfHeights.size() >= 3);
        assertTrue("deep floor has relief", deepHeights.size() >= 2);
        assertTrue("dry taper varies along a straight shore", taperHeights.size() >= 2);
        Scene reverse = new Scene(settings, (x, z) -> 110).pond(water);
        for (int x = 64; x >= -64; x--) {
            assertEquals("generation order leaves the floor unchanged", scene.terrain(x, -28), reverse.terrain(x, -28));
        }
    }

    @Test
    public void lakeRimShoreDistanceMatchesNearestLakeWater() {
        IntBinaryOperator natural = (x, z) -> 60 + (int) (Math.hypot(x - 24, z - 24) / 2D);
        Pond lake = pond(131L, PondKind.LAKE, 68, circle(24, 24, 12, 16), 24, 24, 0);
        Scene scene = new Scene(settings(new IrisHydrology()), natural).lake(lake);
        List<int[]> water = new ArrayList<>();
        for (int x = -48; x < 96; x++) {
            for (int z = -48; z < 96; z++) {
                if (lake.mask().grownContains(x, z) && natural.applyAsInt(x, z) < lake.level()) {
                    water.add(new int[]{x, z});
                }
            }
        }
        int rim = 0;
        for (int x = -40; x < 88; x++) {
            for (int z = -40; z < 88; z++) {
                boolean wet = lake.mask().grownContains(x, z) && natural.applyAsInt(x, z) < lake.level();
                assertEquals("lake water by the per-column rule at " + x + "," + z, wet, scene.water(x, z));
                if (wet) {
                    assertEquals(0, scene.shore(x, z));
                    continue;
                }
                int expected = (int) Math.min(ChunkWaterRaster.MAX_SHORE_DISTANCE, Math.ceil(nearest(water, x, z) - 1e-9D));
                int actual = scene.shore(x, z);
                assertTrue("lake shore distance " + actual + " against " + expected + " at " + x + "," + z, Math.abs(actual - expected) <= 1);
                if (lake.mask().contains(x, z)) {
                    rim++;
                }
            }
        }
        assertTrue("dry rim columns inside the mask " + rim, rim > 20);
        assertTrue("a dry rim corner is not a shore", scene.shore(8, 8) >= 6);
        assertNotEquals(WaterRole.POND_SHORE, scene.role(8, 8));
    }

    @Test
    public void chainedCrossOwnerLinksNeverRaiseWater() {
        HydrologyTier river = tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach last = line(143L, river, 0L, 520f, 516f, 500f, 560f, (x, z) -> z < 528f ? 63 : z < 540f ? 61 : 59);
        Reach middle = line(142L, river, last.id(), 516f, 470f, 520f, 516f, (x, z) -> z < 494f ? 64 : 62);
        Reach first = line(141L, river, middle.id(), 440f, 470f, 516f, 470f, (x, z) -> x < 480f ? 62 : 60);
        assertEquals(new WindowKey(1, 0), WindowKey.containing(516, 470));
        assertEquals(new WindowKey(1, 1), WindowKey.containing(520, 516));
        assertEquals(new WindowKey(0, 1), WindowKey.containing(500, 560));
        assertTrue("each downstream owner starts above its feeder's end",
                middle.grade()[0] > first.grade()[first.grade().length - 1] && last.grade()[0] > middle.grade()[middle.grade().length - 1]);
        Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(first).reach(middle).reach(last);
        int previous = Integer.MAX_VALUE;
        int sampled = 0;
        for (Reach reach : List.of(first, middle, last)) {
            for (int point = 0; point < reach.xs().length; point++) {
                int x = Math.round(reach.xs()[point]);
                int z = Math.round(reach.zs()[point]);
                int head = scene.head(x, z);
                assertNotEquals("centre line is water at " + x + "," + z, Integer.MIN_VALUE, head);
                assertTrue("water rises from " + previous + " to " + head + " at " + x + "," + z, head <= previous);
                previous = head;
                sampled++;
            }
        }
        assertTrue(sampled > 60);
        assertTrue("the chain ends at or below the first end grade", previous <= 60);
        List<IndexedWindow> reversed = new ArrayList<>(scene.windows(31, 34));
        Collections.reverse(reversed);
        ChunkWaterRaster backward = new ChunkRasterizer(scene.settings, ChannelFluids.TIER).rasterize(31, 34, scene.natural::applyAsInt, reversed, scene.regions(31, 34));
        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                assertEquals(scene.raster(31, 34).waterHead(lx, lz), backward.waterHead(lx, lz));
            }
        }
    }

    @Test
    public void fallsIntoAPondLeaveItsFloor() {
        IntBinaryOperator natural = (x, z) -> 70 + ((x - 16) * (x - 16) + (z - 16) * (z - 16)) / 20;
        Pond pond = pond(21L, PondKind.NATURAL, 75, circle(16, 16, 14, 4), 16, 16, 0);
        HydrologyTier stream = tier("stream", 1.5f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Scene level = new Scene(settings(new IrisHydrology()), natural).pond(pond).reach(line(23L, stream, 0L, 16f, -48f, 16f, 6f, (x, z) -> 75));
        Scene falling = new Scene(settings(new IrisHydrology()), natural).pond(pond).reach(line(23L, stream, 0L, 16f, -48f, 16f, 6f, (x, z) -> 86));
        int checked = 0;
        for (int x = -8; x < 40; x++) {
            for (int z = -8; z < 40; z++) {
                if (falling.role(x, z) != WaterRole.POND) {
                    continue;
                }
                checked++;
                assertEquals("pond floor under the fall at " + x + "," + z, level.terrain(x, z), falling.terrain(x, z));
            }
        }
        assertTrue("pond columns " + checked, checked > 400);
        assertEquals("the stream falls into the pond", 86, falling.head(16, -2));
        assertEquals(74, falling.head(16, 6));
    }

    @Test
    public void pondColumnsShareOneLevel() {
        IntBinaryOperator natural = (x, z) -> 70 + ((x - 16) * (x - 16) + (z - 16) * (z - 16)) / 20;
        Pond pond = pond(21L, PondKind.NATURAL, 75, circle(16, 16, 14, 4), 16, 16, 0);
        Scene scene = new Scene(settings(new IrisHydrology()), natural).pond(pond);
        Set<Long> chunks = new HashSet<>();
        int wet = 0;
        for (int x = -8; x < 40; x++) {
            for (int z = -8; z < 40; z++) {
                if (pond.mask().contains(x, z)) {
                    assertEquals("every mask column is pond water at " + x + "," + z, WaterRole.POND, scene.role(x, z));
                }
                if (scene.role(x, z) != WaterRole.POND) {
                    continue;
                }
                wet++;
                chunks.add(pack(Math.floorDiv(x, 16), Math.floorDiv(z, 16)));
                assertEquals(pond.id(), scene.feature(x, z));
                assertEquals("pond level at " + x + "," + z, 74, scene.head(x, z));
                assertTrue("pond floor below the level at " + x + "," + z, scene.terrain(x, z) < 74);
                assertEquals("water", scene.fluid(x, z));
            }
        }
        assertTrue("pond columns " + wet, wet > 400);
        assertEquals("the pond spans four chunks", 4, chunks.size());
        assertTrue("open water stays within the maximum depth", scene.terrain(16, 16) >= 74 - 8 && scene.terrain(16, 16) < 74);
        assertEquals(WaterRole.POND_SHORE, scene.role(16, 30));
    }

    @Test
    public void heightsContinuousAcrossChunkSeam() {
        float startX = -48f;
        float startZ = -20f;
        float endX = 80f;
        float endZ = 60f;
        IntBinaryOperator natural = (x, z) -> 79 + (int) Math.floor(0.35D * perpendicular(x, z, startX, startZ, endX, endZ));
        HydrologyTier river = tier("river", 3f, 0.5f, 12, IrisBankStyle.SMOOTH);
        Scene scene = new Scene(settings(new IrisHydrology()), natural).reach(line(31L, river, 0L, startX, startZ, endX, endZ, (x, z) -> 79));
        int interior = 0;
        int seam = 0;
        int wetSeamPairs = 0;
        for (int x = -16; x < 48; x++) {
            for (int z = -16; z < 48; z++) {
                for (int axis = 0; axis < 2; axis++) {
                    int nx = x + (axis == 0 ? 1 : 0);
                    int nz = z + (axis == 0 ? 0 : 1);
                    if (nx >= 48 || nz >= 48) {
                        continue;
                    }
                    int step = Math.abs(scene.terrain(x, z) - scene.terrain(nx, nz));
                    boolean crosses = axis == 0 ? Math.floorMod(nx, 16) == 0 : Math.floorMod(nz, 16) == 0;
                    if (crosses) {
                        seam = Math.max(seam, step);
                        if (scene.water(x, z) && scene.water(nx, nz)) {
                            wetSeamPairs++;
                        }
                    } else {
                        interior = Math.max(interior, step);
                    }
                }
            }
        }
        assertTrue("channel water crosses seams: " + wetSeamPairs, wetSeamPairs >= 8);
        assertTrue("seam step " + seam + " exceeds the steepest interior step " + interior, seam <= interior);
        assertTrue("interior step " + interior + " exceeds the bank slope bound", interior <= GENTLE_STEP);
    }

    @Test
    public void noWaterColumnBesideLowerDryColumn() {
        HydrologySettings settings = settings(new IrisHydrology());
        Scene perched = new Scene(settings, (x, z) -> 100 - Math.floorDiv(z, 4))
                .pond(pond(41L, PondKind.SEEDED, 94, circle(8, 24, 10, 4), 8, 24, 0));
        assertContained("perched pond", perched, -16, 0, 32, 48, true);

        HydrologyTier stream = tier("stream", 1.5f, 0.5f, 0, IrisBankStyle.SMOOTH);
        IntBinaryOperator eastSlope = (x, z) -> 100 - Math.floorDiv(x, 10);
        Scene chained = new Scene(settings, eastSlope)
                .pond(pond(42L, PondKind.CHAINED, 99, circle(0, 8, 8, 4), 0, 8, 0))
                .pond(pond(43L, PondKind.CHAINED, 94, circle(64, 8, 8, 4), 64, 8, 0))
                .reach(line(44L, stream, 0L, 8f, 8f, 56f, 8f, (x, z) -> Math.clamp(eastSlope.applyAsInt((int) x, (int) z) - 1, 94, 99)));
        assertContained("chained ponds", chained, -16, -8, 80, 24, true);

        IntBinaryOperator cliff = (x, z) -> (x < 24 ? 99 : 79) - Math.max(0, z - 8);
        Scene waterfall = new Scene(settings, cliff).reach(line(45L, stream, 0L, -24f, 8f, 72f, 8f, (x, z) -> x < 24 ? 99 : 79));
        assertContained("waterfall", waterfall, -16, -8, 64, 24, true);
        assertEquals(WaterRole.WATERFALL, waterfall.role(24, 8));
        assertEquals(98, waterfall.head(22, 8));
        assertEquals(78, waterfall.head(24, 8));
    }

    @Test
    public void caveCeilingSetUnderWater() {
        for (boolean masked : new boolean[]{true, false}) {
            IrisHydrology config = new IrisHydrology();
            config.getDeformation().setCaveMask(masked);
            Scene scene = new Scene(settings(config), (x, z) -> 80)
                    .reach(line(51L, tier("river", 3f, 0.5f, 6, IrisBankStyle.SMOOTH), 0L, -30f, 8f, 60f, 8f, (x, z) -> 79))
                    .pond(pond(52L, PondKind.NATURAL, 79, circle(8, 40, 8, 4), 8, 40, 0));
            int wet = 0;
            for (int x = -16; x < 48; x++) {
                for (int z = -8; z < 56; z++) {
                    int ceiling = scene.cave(x, z);
                    if (!scene.water(x, z)) {
                        assertEquals("dry columns are unmasked at " + x + "," + z, Integer.MAX_VALUE, ceiling);
                        continue;
                    }
                    wet++;
                    int expected = masked ? scene.terrain(x, z) - 1 : Integer.MAX_VALUE;
                    assertEquals("cave ceiling at " + x + "," + z + " masked=" + masked, expected, ceiling);
                }
            }
            assertTrue("water columns " + wet, wet > 300);
        }
    }

    @Test
    public void riverlessChunkIsEmptyWithoutNeighbourPlans() {
        HydrologySettings settings = settings(new IrisHydrology());
        Reach far = line(61L, tier("stream", 1.5f, 0.5f, 0, IrisBankStyle.SMOOTH), 0L, 400f, 400f, 480f, 400f, (x, z) -> 69);
        WindowKey key = new WindowKey(0, 0);
        IndexedWindow own = new IndexedWindow(new WindowPlan(key, List.of(far), List.of()), ReachIndex.build(key, List.of(far), List.of()));
        AtomicInteger samples = new AtomicInteger();
        IntBinaryOperator natural = (x, z) -> {
            samples.incrementAndGet();
            return 70;
        };
        ChunkRasterizer rasterizer = new ChunkRasterizer(settings, ChannelFluids.TIER);
        ChunkWaterRaster raster = rasterizer.rasterize(0, 0, natural::applyAsInt, List.of(own), regions(0, 0, List.of()));
        assertTrue(raster.empty());
        assertFalse(raster.provisional());
        assertEquals("a riverless chunk never samples natural heights", 0, samples.get());
        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                assertEquals(Integer.MIN_VALUE, raster.waterHead(lx, lz));
                assertEquals(WaterRole.NONE, raster.role(lx, lz));
                assertEquals(Integer.MAX_VALUE, raster.caveCeiling(lx, lz));
                assertEquals(ChunkWaterRaster.MAX_SHORE_DISTANCE, raster.shoreDistance(lx, lz));
                assertEquals(0L, raster.featureId(lx, lz));
                assertNull(raster.tier(lx, lz));
                assertNull(raster.fluid(lx, lz));
            }
        }
        assertThrows(IllegalStateException.class, () -> raster.terrainHeight(0, 0));
        assertTrue(ChunkWaterRaster.PROVISIONAL.provisional());
        assertTrue(ChunkWaterRaster.PROVISIONAL.empty());
        assertThrows(IllegalArgumentException.class, () -> rasterizer.rasterize(40, 0, natural::applyAsInt, List.of(own), regions(40, 0, List.of())));
        assertFalse("a chunk on the reach is not empty",
                rasterizer.rasterize(27, 25, natural::applyAsInt, List.of(own), regions(27, 25, List.of())).empty());
    }

    @Test
    public void reachKeepsThePolicyFluidOfItsUpstreamEnd() {
        HydrologySettings settings = settings(new IrisHydrology());
        HydrologyTier stream = tier("stream", 1.5f, 0.5f, 0, IrisBankStyle.SMOOTH);
        Reach outflow = line(61L, stream, 0L, 400f, 403f, 480f, 403f, (x, z) -> 69);
        Reach inflow = line(62L, stream, 0L, 480f, 412f, 400f, 412f, (x, z) -> 69);
        WindowKey key = new WindowKey(0, 0);
        IndexedWindow own = new IndexedWindow(new WindowPlan(key, List.of(outflow, inflow), List.of()),
                ReachIndex.build(key, List.of(outflow, inflow), List.of()));
        ChannelFluids volcanic = (x, z) -> x < 440 ? "lava" : null;
        ChunkWaterRaster raster = new ChunkRasterizer(settings, volcanic).rasterize(27, 25, (x, z) -> 70, List.of(own), regions(27, 25, List.of()));
        int lava = 0;
        int water = 0;
        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                if (!isChannel(raster.role(lx, lz))) {
                    continue;
                }
                boolean startsVolcanic = raster.featureId(lx, lz) == 61L;
                assertEquals("column " + lx + "," + lz, startsVolcanic ? "lava" : "water", raster.fluid(lx, lz));
                if (startsVolcanic) {
                    lava++;
                } else {
                    water++;
                }
            }
        }
        assertTrue("lava columns " + lava + ", water columns " + water, lava > 0 && water > 0);
    }

    @Test
    public void banksNeverDipAwayFromTheWater() {
        HydrologySettings settings = settings(new IrisHydrology());
        Reach river = line(81L, tier("river", 3f, 0.5f, 32, IrisBankStyle.SMOOTH), 0L, 96f, 256f, 416f, 256f, (x, z) -> 69);
        WindowKey key = new WindowKey(0, 0);
        IndexedWindow own = new IndexedWindow(new WindowPlan(key, List.of(river), List.of()), ReachIndex.build(key, List.of(river), List.of()));
        NaturalHeights natural = (x, z) -> {
            double away = Math.abs(z - 256);
            if (x < 256) {
                return 70D + 8D * Math.min(1D, away / 8D) + 0.15D * Math.max(0D, away - 8D);
            }
            return 70D + 8D * (1D - Math.exp(-away / 6D)) + (x < 336 ? 0D : 0.15D * away);
        };
        ChunkRasterizer rasterizer = new ChunkRasterizer(settings, ChannelFluids.TIER);
        Map<Long, Integer> terrain = new HashMap<>();
        Map<Long, WaterRole> roles = new HashMap<>();
        for (int chunkZ = 13; chunkZ <= 18; chunkZ++) {
            for (int chunkX = 12; chunkX <= 25; chunkX++) {
                ChunkWaterRaster raster = rasterizer.rasterize(chunkX, chunkZ, natural, List.of(own), regions(chunkX, chunkZ, List.of()));
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        int x = chunkX * 16 + lx;
                        int z = chunkZ * 16 + lz;
                        terrain.put(column(x, z), raster.empty() ? (int) Math.round(natural.height(x, z)) : raster.terrainHeight(lx, lz));
                        roles.put(column(x, z), raster.empty() ? WaterRole.NONE : raster.role(lx, lz));
                    }
                }
            }
        }
        int cut = 0;
        List<String> pits = new ArrayList<>();
        for (int z = 13 * 16 + 1; z < 19 * 16 - 1; z++) {
            for (int x = 12 * 16 + 1; x < 26 * 16 - 1; x++) {
                if (roles.get(column(x, z)) != WaterRole.BANK) {
                    continue;
                }
                int height = terrain.get(column(x, z));
                if (height < (int) Math.round(natural.height(x, z))) {
                    cut++;
                }
                int inward = z > 256 ? z - 1 : z + 1;
                if (z == 256 || roles.get(column(x, inward)) != WaterRole.BANK) {
                    continue;
                }
                int nearer = terrain.get(column(x, inward));
                if (height < nearer) {
                    pits.add(x + "," + z + "@" + height + "<" + nearer);
                }
            }
        }
        assertTrue("cut bank columns " + cut, cut > 400);
        assertTrue("bank dips " + pits.size() + " " + pits.subList(0, Math.min(10, pits.size())), pits.isEmpty());
    }

    @Test
    public void lakeWaterWinsOverChannel() {
        IntBinaryOperator natural = (x, z) -> 60 + (int) (Math.hypot(x - 24, z - 24) / 2D);
        Pond lake = pond(71L, PondKind.LAKE, 68, circle(24, 24, 12, 16), 24, 24, 0);
        Reach channel = line(72L, tier("river", 2f, 0.5f, 4, IrisBankStyle.SMOOTH), 0L, -24f, 24f, 72f, 24f, (x, z) -> 70);
        Scene scene = new Scene(settings(new IrisHydrology()), natural).lake(lake).reach(channel);
        int lakeColumns = 0;
        int channelColumns = 0;
        for (int x = -16; x < 64; x++) {
            for (int z = 20; z <= 28; z++) {
                boolean underLake = natural.applyAsInt(x, z) < 68 && lake.mask().grownContains(x, z);
                if (underLake) {
                    lakeColumns++;
                    assertEquals("lake water at " + x + "," + z, WaterRole.POND, scene.role(x, z));
                    assertEquals(68, scene.head(x, z));
                    assertEquals(lake.id(), scene.feature(x, z));
                    assertNull(scene.tier(x, z));
                } else if (Math.abs(z - 24) <= 2) {
                    channelColumns++;
                    assertEquals("channel water at " + x + "," + z, WaterRole.CHANNEL, scene.role(x, z));
                    assertEquals(70, scene.head(x, z));
                    assertEquals(channel.id(), scene.feature(x, z));
                }
            }
        }
        assertTrue("lake columns " + lakeColumns, lakeColumns > 200);
        assertTrue("channel columns " + channelColumns, channelColumns > 200);
        Scene duplicated = new Scene(settings(new IrisHydrology()), natural).lake(lake).reach(channel).lakesInEveryRegion();
        for (int x = -16; x < 64; x++) {
            for (int z = 0; z < 48; z++) {
                assertEquals("lakes deduplicate by id at " + x + "," + z, scene.head(x, z), duplicated.head(x, z));
                assertEquals(scene.terrain(x, z), duplicated.terrain(x, z));
            }
        }
    }

    @Test
    public void receivingRiverOwnsItsFootprintAtAConfluence() {
        HydrologyTier river = tier("river", 8f, 1f, 16, IrisBankStyle.SMOOTH);
        HydrologyTier stream = tier("stream", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach below = line(302L, river, 0L, 16f, 8f, 120f, 8f, (x, z) -> 66);
        Reach main = line(301L, river, below.id(), -96f, 8f, 16f, 8f, (x, z) -> 66);
        for (int tributaryLevel : new int[]{70, 66}) {
            Reach tributary = line(303L, stream, below.id(), 16f, -72f, 16f, 8f, (x, z) -> z >= 8f ? 66 : tributaryLevel);
            Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 75).reach(main).reach(tributary).reach(below);
            for (int x = -16; x <= 48; x++) {
                for (int z = 0; z <= 16; z++) {
                    assertEquals("river head at " + x + "," + z, 66, scene.head(x, z));
                    if (tributaryLevel == 66 && Math.abs(z - 8) <= 2) {
                        assertTrue("river bed under the tributary mouth at " + x + "," + z, scene.terrain(x, z) <= 63);
                    }
                }
            }
            assertEquals("the tributary keeps its own water upstream", tributaryLevel, scene.head(16, -24));
        }
    }

    @Test
    public void stepsAtTheEdgeOfALowerChannelAreStyledAsFalls() {
        HydrologyTier river = tier("river", 8f, 1f, 16, IrisBankStyle.SMOOTH);
        HydrologyTier stream = tier("stream", 2f, 0.5f, 4, IrisBankStyle.SMOOTH);
        Reach lower = line(302L, river, 0L, -96f, 8f, 120f, 8f, (x, z) -> 66);
        Map<Integer, WaterRole> styles = Map.of(68, WaterRole.CASCADE, 70, WaterRole.CASCADE, 72, WaterRole.WATERFALL);
        for (int level : new int[]{68, 70, 72}) {
            Reach perched = line(303L, stream, 0L, 16f, -72f, 16f, 8f, (x, z) -> level);
            Scene scene = new Scene(settings(new IrisHydrology()), (x, z) -> 80).reach(lower).reach(perched);
            for (int x = 15; x <= 17; x++) {
                assertEquals(level, scene.head(x, -1));
                assertEquals(66, scene.head(x, 0));
                assertEquals("the " + (level - 66) + "-block step onto the lower channel's edge at x " + x, styles.get(level), scene.role(x, 0));
                assertEquals("the perched channel above the step at x " + x, WaterRole.CHANNEL, scene.role(x, -1));
            }
            assertEquals("the lower channel away from the step", WaterRole.CHANNEL, scene.role(40, 0));
            assertEquals("the lower channel inside the perched channel's footprint", WaterRole.CHANNEL, scene.role(16, 6));
        }
    }

    private static void assertContained(String name, Scene scene, int minX, int minZ, int maxX, int maxZ, boolean bermed) {
        int water = 0;
        int raised = 0;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (scene.water(x, z)) {
                    water++;
                } else if (scene.terrain(x, z) > scene.natural.applyAsInt(x, z)) {
                    raised++;
                }
            }
        }
        assertTrue(name + " has water: " + water, water > 50);
        assertEquals(name + " leaks", 0, scene.leaks(minX, minZ, maxX, maxZ));
        if (bermed) {
            assertTrue(name + " needed a berm", raised > 0);
        }
    }

    private static boolean isChannel(WaterRole role) {
        return role == WaterRole.CHANNEL || role == WaterRole.CASCADE || role == WaterRole.WATERFALL || role == WaterRole.MOUTH;
    }

    @Test
    public void oneBlockStepsReachTheWorld() {
        Reach fine = stepped(301L, steppedTier(1));
        Reach coarse = stepped(301L, steppedTier(2));
        for (long seed = 1L; seed <= 24L; seed++) {
            String label = "seed " + seed + ": ";
            Scene scene = new Scene(seededSettings(seed), (x, z) -> 110).reach(fine);
            Scene even = new Scene(seededSettings(seed), (x, z) -> 110).reach(coarse);
            int oneBlockSteps = 0;
            for (int x = -39; x < 32; x++) {
                int planned = 100 - Math.floorDiv(x + 40, 8);
                if (Math.floorMod(x + 40, 8) >= 2 && Math.floorMod(x + 40, 8) <= 5) {
                    assertEquals(label + "planned level at " + x, planned, scene.head(x, 8));
                    assertEquals(label + "the 2-block tier snaps at " + x, planned - Math.floorMod(planned - SEA_LEVEL, 2), even.head(x, 8));
                }
                oneBlockSteps += scene.head(x - 1, 8) - scene.head(x, 8) == 1 ? 1 : 0;
            }
            assertTrue(label + "one-block steps " + oneBlockSteps, oneBlockSteps >= 9);
            assertEquals(label + "the upper side of a riffle sits one block deep", scene.head(-1, 8) - 1, scene.terrain(-1, 8));
            int fallCells = 0;
            for (int x = 34; x <= 48; x++) {
                for (int z = 3; z <= 13; z++) {
                    fallCells += scene.role(x, z) == WaterRole.WATERFALL ? 1 : 0;
                }
            }
            assertTrue(label + "the fall keeps its role", fallCells > 0);
            assertEquals(label + "the fall lands on its level", 83, scene.head(44, 12));
            assertTrue(label + "the fall still has a plunge pool: bed " + scene.terrain(44, 8), scene.terrain(44, 8) <= 83 - 3);
            assertEquals(label + "leaks", 0, scene.leaks(-50, -10, 130, 30));
        }
    }

    private static HydrologyTier steppedTier(int stepHeight) {
        return new HydrologyTier("stream", 0f, 5f, 5f, 0f, 0.8f, 1, false, 6, stepHeight, 4, IrisBankStyle.SMOOTH,
                new HydrologyTier.Estuary(48, 2.5f), new HydrologyTier.Delta(0, 35f, 64), new IrisHydrologyMaterials(), "water", List.of());
    }

    private static double perpendicular(int x, int z, float startX, float startZ, float endX, float endZ) {
        double dx = endX - startX;
        double dz = endZ - startZ;
        return Math.abs((x - startX) * dz - (z - startZ) * dx) / Math.hypot(dx, dz);
    }
}
