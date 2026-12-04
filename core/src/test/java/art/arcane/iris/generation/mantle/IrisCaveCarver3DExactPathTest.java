package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCaveFieldModule;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.IrisStyledRange;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.testsupport.WaterScene;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.program.NoiseProgram;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class IrisCaveCarver3DExactPathTest extends IrisCaveCarver3DSupport {
    private static final int SURFACE_CEILING_FADE_DEPTH = 12;

    private static final double SURFACE_CEILING_SOLID_EPSILON = 0.000001D;

    @Test
    public void columnCeilingsCapEveryCarvedCellOfTheirColumns() {
        Engine engine = createEngine(128, 80);
        IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, carveEverywhere());
        int[] ceilings = new int[256];
        Arrays.fill(ceilings, CaveCeilingMask.UNMASKED);
        for (int lx = 0; lx < 8; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                ceilings[PowerOfTwoCoordinates.packLocal16(lx, lz)] = 40;
            }
        }
        WriterCapture masked = createWriterCapture(128);
        WriterCapture open = createWriterCapture(128);

        carver.carve(masked.writer, 0, 0, fullWeights(), 0D, 0D, null, filledHeights(80), null, ceilings, null,
                new CaveFluidSupportPlan());
        carver.carve(open.writer, 0, 0, fullWeights(), 0D, 0D, null, filledHeights(80), null, null, null,
                new CaveFluidSupportPlan());

        boolean maskedBelow = false;
        boolean unmaskedAbove = false;
        for (String cell : masked.carvedCells) {
            int x = coordinate(cell, 0);
            int y = coordinate(cell, 1);
            if (x < 8) {
                assertTrue("masked column carved above its ceiling at " + cell, y <= 40);
                maskedBelow = true;
            } else {
                unmaskedAbove |= y > 40;
            }
        }
        boolean openAbove = false;
        for (String cell : open.carvedCells) {
            openAbove |= coordinate(cell, 0) < 8 && coordinate(cell, 1) > 40;
        }
        assertTrue(maskedBelow);
        assertTrue(unmaskedAbove);
        assertTrue("without a ceiling the same columns carve above 40", openAbove);
    }

    @Test
    public void waterMaskKeepsCavesUnderPondFloorsAndRiverBedsAndAwayFromWaterSides() {
        WaterScene scene = CaveCeilingMaskTest.scene(new IrisHydrology());
        IrisCaveCarver3D carver = new IrisCaveCarver3D(createEngine(128, 80), carveEverywhere());
        int[] field = new int[CaveCeilingMask.FIELD * CaveCeilingMask.FIELD];
        int[] ceilings = new int[256];
        int carved = 0;
        int underWater = 0;
        for (int chunkX = -1; chunkX <= 1; chunkX++) {
            for (int chunkZ = 0; chunkZ <= 2; chunkZ++) {
                boolean masked = CaveCeilingMask.fill(chunkX, chunkZ, scene::raster, field, ceilings);
                WriterCapture capture = createWriterCapture(128);
                carver.carve(capture.writer, chunkX, chunkZ, fullWeights(), 0D, 0D, null, filledHeights(80), null,
                        masked ? ceilings : null, null, new CaveFluidSupportPlan());
                for (String cell : capture.carvedCells) {
                    int lx = coordinate(cell, 0);
                    int y = coordinate(cell, 1);
                    int lz = coordinate(cell, 2);
                    int x = (chunkX << 4) + lx;
                    int z = (chunkZ << 4) + lz;
                    carved++;
                    assertTrue("cave above the ceiling at " + x + "," + y + "," + z,
                            !masked || y <= ceilings[PowerOfTwoCoordinates.packLocal16(lx, lz)]);
                    if (scene.water(x, z)) {
                        underWater++;
                        assertTrue("cave reaches within two blocks of the floor at " + x + "," + y + "," + z,
                                y <= scene.terrain(x, z) - 3);
                    }
                    for (int[] side : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        int nx = x + side[0];
                        int nz = z + side[1];
                        assertFalse("cave opens sideways into water at " + x + "," + y + "," + z,
                                scene.water(nx, nz) && y > scene.terrain(nx, nz) && y <= scene.head(nx, nz));
                    }
                }
            }
        }
        assertTrue("carved cells " + carved, carved > 10_000);
        assertTrue("caves still pass below the water " + underWater, underWater > 100);
    }

    @Test
    public void exactPathCarvesChunkEdgesAndRespectsWorldHeightClipping() {
        Engine engine = createEngine(48, 46);
        IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, createProfile(true, true));
        WriterCapture capture = createWriterCapture(48);
        double[] columnWeights = fullWeights();
        int[] precomputedSurfaceHeights = filledHeights(46);

        int carved = carver.carve(capture.writer, 0, 0, columnWeights, 0D, 0D, new IrisRange(0D, 80D), precomputedSurfaceHeights);

        assertTrue(carved > 0);
        assertTrue(hasX(capture.carvedCells, 14));
        assertTrue(hasX(capture.carvedCells, 15));
        assertTrue(hasZ(capture.carvedCells, 14));
        assertTrue(hasZ(capture.carvedCells, 15));
        assertTrue(maxY(capture.carvedCells) <= 47);
        assertTrue(minY(capture.carvedCells) >= 0);
    }

    @Test
    public void flatSurfaceDoesNotHardClipLargeCaveCeiling() {
        assertFlatSurfaceCeiling(createFluidProfile()
                .setVerticalRange(new IrisRange(20D, 72D))
                .setAllowSurfaceBreak(false)
                .setSurfaceClearance(5)
                .setAllowFluid(false)
                .setAllowLava(false)
                .setAdaptiveSampling(false)
                .setSampleStep(1));
        assertFlatSurfaceCeiling(createFluidProfile()
                .setVerticalRange(new IrisRange(20D, 72D))
                .setAllowSurfaceBreak(false)
                .setSurfaceClearance(5)
                .setAllowFluid(false)
                .setAllowLava(false)
                .setAdaptiveSampling(true)
                .setSampleStep(1));
    }

    @Test
    public void exactPathMatchesNaiveReferenceWithoutWarpOrModules() throws Exception {
        assertExactParity(false, false, false);
    }

    @Test
    public void exactPathMatchesNaiveReferenceWithWarpAndModules() throws Exception {
        assertExactParity(true, true, false);
    }

    @Test
    public void exactPathMatchesNaiveReferenceWhenProfileCeilingExceedsTerrain() throws Exception {
        Engine engine = createEngine(256, 64);
        double[] columnWeights = fullWeights();
        int[] precomputedSurfaceHeights = filledHeights(64);
        IrisCaveProfile optimizedProfile = createProfile(true, true)
                .setVerticalRange(new IrisRange(0D, 220D))
                .setAllowSurfaceBreak(false)
                .setAdaptiveSampling(false);
        IrisCaveCarver3D optimizedCarver = new IrisCaveCarver3D(engine, optimizedProfile);
        WriterCapture optimizedCapture = createWriterCapture(256);
        int optimizedCarved = optimizedCarver.carve(
                optimizedCapture.writer, 5, -1, columnWeights, 0D, 0D, null, precomputedSurfaceHeights);

        IrisCaveProfile referenceProfile = createProfile(true, true)
                .setVerticalRange(new IrisRange(0D, 220D))
                .setAllowSurfaceBreak(false)
                .setAdaptiveSampling(false);
        IrisCaveCarver3D referenceCarver = new IrisCaveCarver3D(engine, referenceProfile);
        WriterCapture referenceCapture = createWriterCapture(256);
        int referenceCarved = carveNaiveExact(
                referenceCarver, referenceCapture.writer, 5, -1, columnWeights, null, precomputedSurfaceHeights);

        assertEquals(referenceCarved, optimizedCarved);
        assertEquals(referenceCapture.carvedCells, optimizedCapture.carvedCells);
        assertEquals(referenceCapture.carvedLiquids, optimizedCapture.carvedLiquids);
    }

    @Test
    public void deepAdaptiveSampleClassifierMatchesLegacyDecisionTree() throws Exception {
        IrisCaveProfile profile = createProfile(true, true);
        IrisCaveCarver3D carver = new IrisCaveCarver3D(createEngine(128, 92), profile);
        CaveCarveScratch scratch = new CaveCarveScratch();
        int adaptiveSampleStep = 8;
        int axisCells = 2;
        int axisSamples = 3;
        CaveDensityPlane plane = scratch.plane;
        double[] planeThresholdLimit = plane.thresholdLimits;
        boolean[] planeCarve = plane.carved;
        double[] adaptivePlaneDensity = scratch.adaptivePlaneDensity;
        plane.reset(0, 0, 0);
        for (int index = 0; index < 256; index++) {
            plane.add(index, ((index % 17) - 8) * 0.11D);
            planeCarve[index] = (index & 1) == 0;
        }
        for (int index = 0; index < axisSamples * axisSamples; index++) {
            adaptivePlaneDensity[index] = ((index * 13) % 19 - 9) * 0.14D;
        }

        carver.planes().classifyInterpolated(scratch, adaptiveSampleStep);

        double normalization = Math.abs(profile.getBaseWeight()) + Math.abs(profile.getDetailWeight());
        for (IrisCaveFieldModule module : profile.getModules()) {
            normalization += Math.abs(module.getWeight());
        }
        double inverseNormalization = 1D / normalization;
        double adaptiveThresholdMargin = 0.19D;
        for (int columnIndex = 0; columnIndex < plane.count; columnIndex++) {
            int localX = columnIndex >> 4;
            int localZ = columnIndex & 15;
            int cellX = Math.min(localX / adaptiveSampleStep, axisCells - 1);
            int cellZ = Math.min(localZ / adaptiveSampleStep, axisCells - 1);
            int x0 = cellX * adaptiveSampleStep;
            int z0 = cellZ * adaptiveSampleStep;
            int x1 = Math.min(x0 + adaptiveSampleStep, 16);
            int z1 = Math.min(z0 + adaptiveSampleStep, 16);
            double tx = x1 == x0 ? 0D : (localX - x0) / (double) (x1 - x0);
            double tz = z1 == z0 ? 0D : (localZ - z0) / (double) (z1 - z0);
            int row0 = cellX * axisSamples;
            int row1 = (cellX + 1) * axisSamples;
            double d00 = adaptivePlaneDensity[row0 + cellZ];
            double d01 = adaptivePlaneDensity[row0 + cellZ + 1];
            double d10 = adaptivePlaneDensity[row1 + cellZ];
            double d11 = adaptivePlaneDensity[row1 + cellZ + 1];
            double dx0 = d00 + ((d10 - d00) * tx);
            double dx1 = d01 + ((d11 - d01) * tx);
            double predictedDensity = dx0 + ((dx1 - dx0) * tz);
            double threshold = planeThresholdLimit[columnIndex] * inverseNormalization;
            double minDensity = Math.min(Math.min(d00, d01), Math.min(d10, d11));
            double maxDensity = Math.max(Math.max(d00, d01), Math.max(d10, d11));
            double ambiguityMargin = adaptiveThresholdMargin + ((maxDensity - minDensity) * 0.125D);
            boolean expected;
            if (localX % adaptiveSampleStep == 0 && localZ % adaptiveSampleStep == 0) {
                expected = predictedDensity <= threshold;
            } else if (predictedDensity <= threshold - ambiguityMargin) {
                expected = true;
            } else if (predictedDensity > threshold + ambiguityMargin) {
                expected = false;
            } else {
                expected = predictedDensity <= threshold;
            }
            assertEquals("column " + columnIndex, expected, planeCarve[columnIndex]);
        }
    }

    @Test
    public void aquiferCupSupportStopsAsSoonAsTheResultIsKnown() throws Exception {
        Engine engine = createEngine(128, 92);
        IrisCaveProfile profile = createProfile(false, false)
                .setBaseWeight(1D)
                .setDetailWeight(0D)
                .setFluidRequiresFloor(true);
        IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, profile);
        Map<String, Double> rejectedDensity = new HashMap<>();
        rejectedDensity.put("11:10:10", -1D);
        rejectedDensity.put("9:10:10", -1D);
        CoordinateDensityCNG rejectedNoise = new CoordinateDensityCNG(rejectedDensity);
        baseDensityField.set(carver.densityField(), NoiseProgram.compileSigned3D(rejectedNoise));

        boolean rejected = carver.matter().hasAquiferCupSupport(new CaveCarveScratch(), 10, 10, 10, 0D);

        assertFalse(rejected);
        assertEquals(List.of("10:9:10", "10:8:10", "11:10:10", "9:10:10"), rejectedNoise.sampledCoordinates);

        CoordinateDensityCNG acceptedNoise = new CoordinateDensityCNG(Map.of());
        baseDensityField.set(carver.densityField(), NoiseProgram.compileSigned3D(acceptedNoise));

        boolean accepted = carver.matter().hasAquiferCupSupport(new CaveCarveScratch(), 10, 10, 10, 0D);

        assertTrue(accepted);
        assertEquals(
                List.of("10:9:10", "10:8:10", "11:10:10", "9:10:10", "10:10:11", "10:10:9"),
                acceptedNoise.sampledCoordinates
        );
    }

    @Test
    public void legacySampleStepTwoMatchesExactReference() throws Exception {
        Engine engine = createEngine(96, 90);
        double[] columnWeights = fullWeights();
        int[] precomputedSurfaceHeights = filledHeights(90);
        IrisRange worldYRange = new IrisRange(0D, 88D);

        IrisCaveProfile exactProfile = createProfile(true, true).setSampleStep(1).setAdaptiveSampling(false);
        IrisCaveCarver3D exactCarver = new IrisCaveCarver3D(engine, exactProfile);
        WriterCapture exactCapture = createWriterCapture(96);
        int exactCarved = exactCarver.carve(exactCapture.writer, 5, -1, columnWeights, 0D, 0D, worldYRange, precomputedSurfaceHeights);

        IrisCaveProfile legacyProfile = createProfile(true, true).setSampleStep(2).setAdaptiveSampling(false);
        IrisCaveCarver3D legacyCarver = new IrisCaveCarver3D(engine, legacyProfile);
        WriterCapture legacyCapture = createWriterCapture(96);
        int legacyCarved = legacyCarver.carve(legacyCapture.writer, 5, -1, columnWeights, 0D, 0D, worldYRange, precomputedSurfaceHeights);

        assertEquals(exactCarved, legacyCarved);
        assertEquals(exactCapture.carvedCells, legacyCapture.carvedCells);
        assertEquals(exactCapture.carvedLiquids, legacyCapture.carvedLiquids);
    }

    @Test
    public void optimizedExactPathOutperformsNaiveReference() throws Exception {
        Engine engine = createEngine(128, 92);
        IrisCaveCarver3D optimizedCarver = new IrisCaveCarver3D(engine, createProfile(true, true).setAdaptiveSampling(false));
        IrisCaveCarver3D naiveCarver = new IrisCaveCarver3D(engine, createProfile(true, true).setAdaptiveSampling(false));
        double[] columnWeights = fullWeights();
        int[] precomputedSurfaceHeights = filledHeights(92);
        IrisRange worldYRange = new IrisRange(0D, 96D);
        AtomicLong optimizedSamples = new AtomicLong();
        AtomicLong naiveSamples = new AtomicLong();
        countSkippableSamples(optimizedCarver, optimizedSamples);
        countSkippableSamples(naiveCarver, naiveSamples);

        WriterCapture optimizedCapture = createWriterCapture(128);
        int optimizedCarved = optimizedCarver.carve(optimizedCapture.writer, 3, -2, columnWeights, 0D, 0D,
                worldYRange, precomputedSurfaceHeights);
        WriterCapture naiveCapture = createWriterCapture(128);
        int naiveCarved = carveNaiveExact(naiveCarver, naiveCapture.writer, 3, -2, columnWeights,
                worldYRange, precomputedSurfaceHeights);

        assertTrue(optimizedCarved > 0);
        assertEquals(naiveCarved, optimizedCarved);
        assertEquals(naiveCapture.carvedCells, optimizedCapture.carvedCells);
        assertEquals(naiveCapture.carvedLiquids, optimizedCapture.carvedLiquids);

        long optimizedSampleCount = optimizedSamples.get();
        long naiveSampleCount = naiveSamples.get();
        assertTrue(optimizedSampleCount > 0L);
        double sampleRatio = naiveSampleCount / (double) optimizedSampleCount;
        assertTrue("expected at least 1.4x fewer detail and module samples but was " + sampleRatio,
                sampleRatio >= 1.4D);
    }

    @Test
    public void adaptivePathStaysNearExactReferenceWithWarpAndModules() throws Exception {
        Engine engine = createEngine(96, 90);
        double[] columnWeights = fullWeights();
        int[] precomputedSurfaceHeights = filledHeights(90);
        IrisRange worldYRange = new IrisRange(0D, 88D);

        IrisCaveCarver3D adaptiveCarver = new IrisCaveCarver3D(engine, createProfile(true, true).setAdaptiveSampling(true));
        WriterCapture adaptiveCapture = createWriterCapture(96);
        int adaptiveCarved = adaptiveCarver.carve(adaptiveCapture.writer, 5, -1, columnWeights, 0D, 0D, worldYRange, precomputedSurfaceHeights);

        IrisCaveCarver3D exactCarver = new IrisCaveCarver3D(engine, createProfile(true, true).setAdaptiveSampling(false));
        WriterCapture exactCapture = createWriterCapture(96);
        int exactCarved = exactCarver.carve(exactCapture.writer, 5, -1, columnWeights, 0D, 0D, worldYRange, precomputedSurfaceHeights);

        Set<String> differingCells = new HashSet<>(adaptiveCapture.carvedCells);
        differingCells.addAll(exactCapture.carvedCells);
        Set<String> sharedCells = new HashSet<>(adaptiveCapture.carvedCells);
        sharedCells.retainAll(exactCapture.carvedCells);
        differingCells.removeAll(sharedCells);

        int baselineCells = Math.max(1, exactCapture.carvedCells.size());
        double carveDeltaRatio = Math.abs(adaptiveCarved - exactCarved) / (double) baselineCells;
        double differingRatio = differingCells.size() / (double) baselineCells;
        assertTrue("expected carve count delta below 2.5% but was " + carveDeltaRatio, carveDeltaRatio <= 0.025D);
        assertTrue("expected carved cell delta below 3.5% but was " + differingRatio, differingRatio <= 0.035D);
    }

    private void assertFlatSurfaceCeiling(IrisCaveProfile profile) {
        Engine engine = createEngine(96, 72);
        WriterCapture capture = createWriterCapture(96);

        new IrisCaveCarver3D(engine, profile).carve(
                capture.writer, 0, 0, fullWeights(), 0D, 0D, null, filledHeights(72));

        int[] ceilingYByColumn = new int[256];
        Arrays.fill(ceilingYByColumn, Integer.MIN_VALUE);
        for (String cell : capture.carvedCells) {
            int localX = coordinate(cell, 0);
            int y = coordinate(cell, 1);
            int localZ = coordinate(cell, 2);
            int columnIndex = (localX << 4) | localZ;
            ceilingYByColumn[columnIndex] = Math.max(ceilingYByColumn[columnIndex], y);
        }

        Map<Integer, Integer> ceilingPlaneCounts = new HashMap<>();
        int largestPlane = 0;
        for (int ceilingY : ceilingYByColumn) {
            assertTrue(ceilingY != Integer.MIN_VALUE);
            assertTrue(ceilingY <= 67);
            int planeCount = ceilingPlaneCounts.merge(ceilingY, 1, Integer::sum);
            largestPlane = Math.max(largestPlane, planeCount);
        }

        assertTrue("expected at least three ceiling levels but found " + ceilingPlaneCounts,
                ceilingPlaneCounts.size() >= 3);
        assertTrue("expected no dominant ceiling plane but found " + ceilingPlaneCounts,
                largestPlane < 192);
    }

    private void assertExactParity(boolean warp, boolean modules, boolean adaptiveSampling) throws Exception {
        Engine engine = createEngine(96, 90);
        double[] columnWeights = fullWeights();
        int[] precomputedSurfaceHeights = filledHeights(90);
        IrisRange worldYRange = new IrisRange(0D, 88D);

        IrisCaveCarver3D optimizedCarver = new IrisCaveCarver3D(engine, createProfile(warp, modules).setAdaptiveSampling(adaptiveSampling));
        WriterCapture optimizedCapture = createWriterCapture(96);
        int optimizedCarved = optimizedCarver.carve(optimizedCapture.writer, 5, -1, columnWeights, 0D, 0D, worldYRange, precomputedSurfaceHeights);

        IrisCaveCarver3D naiveCarver = new IrisCaveCarver3D(engine, createProfile(warp, modules).setAdaptiveSampling(false));
        WriterCapture naiveCapture = createWriterCapture(96);
        int naiveCarved = carveNaiveExact(naiveCarver, naiveCapture.writer, 5, -1, columnWeights, worldYRange, precomputedSurfaceHeights);

        assertEquals(optimizedCarved, naiveCarved);
        assertEquals(optimizedCapture.carvedCells, naiveCapture.carvedCells);
        assertEquals(optimizedCapture.carvedLiquids, naiveCapture.carvedLiquids);
    }

    private void countSkippableSamples(IrisCaveCarver3D carver, AtomicLong samples) throws Exception {
        detailDensityField.set(carver.densityField(), NoiseProgram.compileSigned3D(new CountingCNG((NoiseProgram) detailDensityField.get(carver.densityField()), samples)));
        CaveFieldModuleState[] modules = carver.densityField().modules;
        for (CaveFieldModuleState module : modules) {
            moduleDensityField.set(module, NoiseProgram.compileSigned3D(new CountingCNG((NoiseProgram) moduleDensityField.get(module), samples)));
        }
    }

    private int carveNaiveExact(IrisCaveCarver3D carver, MantleWriter writer, int chunkX, int chunkZ, double[] columnWeights, IrisRange worldYRange, int[] precomputedSurfaceHeights) throws Exception {
        Engine engine = carver.engine();
        IrisData data = engine.getData();
        IrisCaveProfile profile = carver.profile();
        CNG surfaceBreakDensity = carver.columnPlanner().surfaceBreakDensity;
        RNG thresholdRng = carver.columnPlanner().thresholdRng;
        MatterCavern carveAir = carver.matter().air;
        MatterCavern carveFluid = carver.matter().fluid;
        MatterCavern carveLava = carver.matter().lava;
        MatterCavern carveForcedAir = carver.matter().forcedAir;
        CaveCarveScratch scratch = carverScratch(carver);

        double[] resolvedWeights = columnWeights;
        if (resolvedWeights == null || resolvedWeights.length < 256) {
            resolvedWeights = fullWeights();
        }

        int worldHeight = writer.getMantle().getWorldHeight();
        int minY = Math.max(0, (int) Math.floor(profile.getVerticalRange().getMin()));
        int maxY = Math.min(worldHeight - 1, (int) Math.ceil(profile.getVerticalRange().getMax()));
        if (worldYRange != null) {
            int worldMinHeight = engine.getWorld().minHeight();
            int rangeMinY = (int) Math.floor(worldYRange.getMin() - worldMinHeight);
            int rangeMaxY = (int) Math.ceil(worldYRange.getMax() - worldMinHeight);
            minY = Math.max(minY, rangeMinY);
            maxY = Math.min(maxY, rangeMaxY);
        }
        if (maxY < minY) {
            return 0;
        }

        boolean allowSurfaceBreak = profile.isAllowSurfaceBreak();
        int surfaceClearance = Math.max(0, profile.getSurfaceClearance());
        int surfaceBreakDepth = Math.max(0, profile.getSurfaceBreakDepth());
        double surfaceBreakNoiseThreshold = profile.getSurfaceBreakNoiseThreshold();
        double surfaceBreakThresholdBoost = Math.max(0D, profile.getSurfaceBreakThresholdBoost());
        int[] columnTopY = new int[256];
        int[] surfaceBreakFloorY = new int[256];
        boolean[] surfaceBreakColumn = new boolean[256];
        boolean[] surfaceCeilingColumn = new boolean[256];
        int[] fluidMaxY = new int[256];
        double[] passThreshold = new double[256];
        double[] verticalEdgeFade = computeVerticalEdgeFade(profile, minY, maxY);
        double[] surfaceClosureThreshold = computeSurfaceClosureThresholds(profile, minY, maxY);
        MatterCavern[] matterByY = computeMatterByY(engine, profile, carveAir, carveLava, carveForcedAir, minY, maxY);

        int x0 = chunkX << 4;
        int z0 = chunkZ << 4;
        for (int localX = 0; localX < 16; localX++) {
            int x = x0 + localX;
            for (int localZ = 0; localZ < 16; localZ++) {
                int z = z0 + localZ;
                int columnIndex = (localX << 4) | localZ;
                int columnSurfaceY;
                if (precomputedSurfaceHeights != null && precomputedSurfaceHeights.length > columnIndex) {
                    columnSurfaceY = precomputedSurfaceHeights[columnIndex];
                } else {
                    columnSurfaceY = engine.getHeight(x, z);
                }

                int unclampedClearanceTopY = columnSurfaceY - surfaceClearance;
                int clearanceTopY = Math.min(maxY, Math.max(minY, unclampedClearanceTopY));
                boolean breakColumn = allowSurfaceBreak && signed(surfaceBreakDensity.noiseFast2D(x, z)) >= surfaceBreakNoiseThreshold;
                int resolvedTopY = breakColumn ? Math.min(maxY, Math.max(minY, columnSurfaceY)) : clearanceTopY;
                columnTopY[columnIndex] = resolvedTopY;
                fluidMaxY[columnIndex] = profile.isAllowFluid()
                        ? Math.min(engine.getDimension().getFluidHeight(), columnSurfaceY - Math.max(0, profile.getFluidMinDepthBelowSurface()))
                        : Integer.MIN_VALUE;
                surfaceBreakFloorY[columnIndex] = Math.max(minY, columnSurfaceY - surfaceBreakDepth);
                surfaceBreakColumn[columnIndex] = breakColumn;
                surfaceCeilingColumn[columnIndex] = !breakColumn && unclampedClearanceTopY <= maxY;
                double columnWeight = clampColumnWeight(resolvedWeights[columnIndex]);
                if (columnWeight <= 0D || resolvedTopY < minY) {
                    passThreshold[columnIndex] = Double.NaN;
                    continue;
                }

                passThreshold[columnIndex] = profile.getDensityThreshold().get(thresholdRng, x, z, PackRuntime.standalone(data)) - profile.getThresholdBias();
            }
        }

        @SuppressWarnings("unchecked")
        MantleChunk<Matter> chunk = writer.acquireChunk(chunkX, chunkZ);
        if (chunk == null) {
            return 0;
        }

        int carved = 0;
        for (int localX = 0; localX < 16; localX++) {
            int x = x0 + localX;
            for (int localZ = 0; localZ < 16; localZ++) {
                int z = z0 + localZ;
                int columnIndex = (localX << 4) | localZ;
                if (Double.isNaN(passThreshold[columnIndex])) {
                    continue;
                }

                int topY = columnTopY[columnIndex];
                for (int y = minY; y <= topY; y++) {
                    double localThreshold = passThreshold[columnIndex];
                    if (surfaceBreakColumn[columnIndex] && y >= surfaceBreakFloorY[columnIndex]) {
                        localThreshold += surfaceBreakThresholdBoost;
                    }
                    localThreshold -= verticalEdgeFade[y - minY];
                    localThreshold = applySurfaceCeilingFade(
                            localThreshold,
                            surfaceCeilingColumn[columnIndex],
                            topY,
                            y,
                            minY,
                            surfaceClosureThreshold
                    );

                    double density = carver.densitySampler().sample(scratch, x, y, z);
                    if (density > localThreshold) {
                        continue;
                    }

                    Matter sectionMatter = chunk.getOrCreate(y >> 4);
                    MatterSlice<MatterCavern> cavernSlice = sectionMatter.slice(MatterCavern.class);
                    MatterCavern verticalMatter = matterByY[y - minY];
                    boolean aquifer = verticalMatter == carveAir
                            && y <= fluidMaxY[columnIndex]
                            && carver.matter().isAquiferCandidate(scratch, x, y, z, localThreshold);
                    MatterCavern matter = aquifer ? carveFluid : verticalMatter;
                    cavernSlice.set(localX, y & 15, localZ, matter);
                    carved++;
                }
            }
        }

        return carved;
    }

    private double applySurfaceCeilingFade(
            double threshold,
            boolean surfaceCeilingColumn,
            int columnTopY,
            int y,
            int minY,
            double[] surfaceClosureThreshold
    ) {
        if (!surfaceCeilingColumn) {
            return threshold;
        }

        int ceilingDistance = columnTopY - y;
        if (ceilingDistance < 0 || ceilingDistance >= SURFACE_CEILING_FADE_DEPTH) {
            return threshold;
        }

        double closureThreshold = surfaceClosureThreshold[y - minY];
        if (threshold <= closureThreshold) {
            return threshold;
        }

        double progress = ceilingDistance / (double) SURFACE_CEILING_FADE_DEPTH;
        double smooth = progress * progress * (3D - (2D * progress));
        return closureThreshold + ((threshold - closureThreshold) * smooth);
    }

    private double[] computeSurfaceClosureThresholds(IrisCaveProfile profile, int minY, int maxY) {
        double normalization = Math.abs(profile.getBaseWeight()) + Math.abs(profile.getDetailWeight());
        for (IrisCaveFieldModule module : profile.getModules()) {
            normalization += Math.abs(module.getWeight());
        }
        if (normalization <= 0D) {
            normalization = 1D;
        }

        double[] thresholds = new double[Math.max(0, maxY - minY + 1)];
        double baseMinimum = -Math.abs(profile.getBaseWeight()) - Math.abs(profile.getDetailWeight());
        for (int y = minY; y <= maxY; y++) {
            double minimumDensity = baseMinimum;
            for (IrisCaveFieldModule module : profile.getModules()) {
                IrisRange range = module.getVerticalRange();
                if (y < Math.floor(range.getMin()) || y > Math.ceil(range.getMax())) {
                    continue;
                }
                double rawMinimum = module.isInvert()
                        ? module.getThreshold() - 1D
                        : -1D - module.getThreshold();
                double rawMaximum = module.isInvert()
                        ? module.getThreshold() + 1D
                        : 1D - module.getThreshold();
                minimumDensity += Math.min(rawMinimum * module.getWeight(), rawMaximum * module.getWeight());
            }
            thresholds[y - minY] = (minimumDensity / normalization) - SURFACE_CEILING_SOLID_EPSILON;
        }
        return thresholds;
    }

    private double[] computeVerticalEdgeFade(IrisCaveProfile profile, int minY, int maxY) {
        int size = Math.max(0, maxY - minY + 1);
        double[] verticalEdgeFade = new double[size];
        int fadeRange = Math.max(0, profile.getVerticalEdgeFade());
        double fadeStrength = Math.max(0D, profile.getVerticalEdgeFadeStrength());
        if (size == 0 || fadeRange <= 0 || maxY <= minY || fadeStrength <= 0D) {
            return verticalEdgeFade;
        }

        for (int y = minY; y <= maxY; y++) {
            int floorDistance = y - minY;
            int ceilingDistance = maxY - y;
            int edgeDistance = Math.min(floorDistance, ceilingDistance);
            int offsetIndex = y - minY;
            if (edgeDistance >= fadeRange) {
                continue;
            }

            double t = Math.max(0D, Math.min(1D, edgeDistance / (double) fadeRange));
            double smooth = t * t * (3D - (2D * t));
            verticalEdgeFade[offsetIndex] = (1D - smooth) * fadeStrength;
        }

        return verticalEdgeFade;
    }

    private MatterCavern[] computeMatterByY(Engine engine, IrisCaveProfile profile, MatterCavern carveAir, MatterCavern carveLava, MatterCavern carveForcedAir, int minY, int maxY) {
        MatterCavern[] matterByY = new MatterCavern[Math.max(0, maxY - minY + 1)];
        boolean allowLava = profile.isAllowLava();
        int lavaHeight = engine.getDimension().getCaveLavaHeight();

        for (int y = minY; y <= maxY; y++) {
            int offset = y - minY;
            if (allowLava && y <= lavaHeight) {
                matterByY[offset] = carveLava;
                continue;
            }
            if (!allowLava && y <= lavaHeight) {
                matterByY[offset] = carveForcedAir;
                continue;
            }

            matterByY[offset] = carveAir;
        }

        return matterByY;
    }

    private IrisCaveProfile carveEverywhere() {
        return createProfile(false, false)
                .setDensityThreshold(new IrisStyledRange(4D, 4D, new IrisGeneratorStyle(NoiseStyle.FLAT)))
                .setAllowFluid(false)
                .setAllowLava(false);
    }

    private double clampColumnWeight(double weight) {
        if (Double.isNaN(weight) || Double.isInfinite(weight)) {
            return 0D;
        }
        if (weight <= 0D) {
            return 0D;
        }
        if (weight >= 1D) {
            return 1D;
        }
        return weight;
    }

    private double signed(double value) {
        return (value * 2D) - 1D;
    }

    private boolean hasX(Set<String> carvedCells, int x) {
        for (String cell : carvedCells) {
            String[] split = cell.split(":");
            if (Integer.parseInt(split[0]) == x) {
                return true;
            }
        }

        return false;
    }

    private boolean hasZ(Set<String> carvedCells, int z) {
        for (String cell : carvedCells) {
            String[] split = cell.split(":");
            if (Integer.parseInt(split[2]) == z) {
                return true;
            }
        }

        return false;
    }

    private static final class CoordinateDensityCNG extends CNG {
        private final Map<String, Double> densityByCoordinate;
        private final List<String> sampledCoordinates = new ArrayList<>();

        private CoordinateDensityCNG(Map<String, Double> densityByCoordinate) {
            super(new RNG(82_991L));
            this.densityByCoordinate = densityByCoordinate;
        }

        @Override
        public double noiseFastSigned3D(double x, double y, double z) {
            String coordinate = (int) x + ":" + (int) y + ":" + (int) z;
            sampledCoordinates.add(coordinate);
            return densityByCoordinate.getOrDefault(coordinate, 1D);
        }
    }
}
