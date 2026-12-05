package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCaveFieldModule;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.IrisStyledRange;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.program.NoiseProgram;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

public class IrisCaveCarver3DSamplingTest extends IrisCaveCarver3DSupport {
    @Test
    public void verticalDensityPlanesUseGlobalAnchorsAndReduceSamplesAcrossChunkEdges() throws Exception {
        Engine engine = createEngine(128, 110);
        IrisDimension dimension = engine.getDimension();
        doReturn(4).when(dimension).getCaveDensitySamplingStep();
        doReturn(IrisWorld.builder().minHeight(-63).maxHeight(65).build()).when(engine).getWorld();
        IrisCaveCarver3D carver = new IrisCaveCarver3D(engine,
                createProfile(false, false).setDetailWeight(0D).setAllowFluid(false));
        AtomicInteger calls = new AtomicInteger();
        Set<Integer> sampledY = new HashSet<>();
        CNG density = mock(CNG.class, withSettings().stubOnly());
        doAnswer(invocation -> {
            calls.incrementAndGet();
            double x = invocation.getArgument(0);
            double y = invocation.getArgument(1);
            double z = invocation.getArgument(2);
            sampledY.add((int) y);
            return x * 0.0001D + y * 0.01D + z * 0.0002D;
        }).when(density).noiseFastSigned3D(anyDouble(), anyDouble(), anyDouble());
        baseDensityField.set(carver.densityField(), NoiseProgram.compileSigned3D(density));
        CaveCarveScratch scratch = new CaveCarveScratch();
        for (int y = 0; y < 64; y++) {
            carver.planes().prepareVerticalDensityPlane(scratch, -16, 32, y);
            for (int x = 0; x < 3; x++) {
                for (int z = 0; z < 3; z++) {
                    assertEquals((-16 + x * 8) * 0.0001D + y * 0.01D + (32 + z * 8) * 0.0002D,
                            scratch.adaptivePlaneDensity[x * 3 + z], 1.0E-14D);
                }
            }
        }
        assertEquals(153, calls.get());
        assertFalse(sampledY.contains(1));
        int interpolatedCalls = calls.get();
        doReturn(1).when(dimension).getCaveDensitySamplingStep();
        IrisCaveCarver3D scalar = new IrisCaveCarver3D(engine,
                createProfile(false, false).setDetailWeight(0D).setAllowFluid(false));
        baseDensityField.set(scalar.densityField(), NoiseProgram.compileSigned3D(density));
        CaveCarveScratch scalarScratch = new CaveCarveScratch();
        calls.set(0);
        for (int y = 0; y < 64; y++) {
            scalarScratch.plane.reset(-16, 32, y);
            for (int index = 0; index < 256; index++) {
                scalarScratch.plane.add(index, 0D);
            }
            scalar.planes().classify(scalarScratch, new CavePlaneSampling(8, 0.04D));
        }
        assertEquals(576, calls.get());
        assertTrue(interpolatedCalls < calls.get() * 0.3D);
        assertTrue(sampledY.containsAll(List.of(0, 3, 7, 63)));
        CaveCarveScratch neighboring = new CaveCarveScratch();
        carver.planes().prepareVerticalDensityPlane(neighboring, 0, 32, 63);
        for (int z = 0; z < 3; z++) {
            assertEquals(scratch.adaptivePlaneDensity[6 + z], neighboring.adaptivePlaneDensity[z], 0D);
        }
        carver.planes().prepareVerticalDensityPlane(scratch, 48, -32, 9);
        assertEquals(48 * 0.0001D + 0.09D - 32 * 0.0002D, scratch.adaptivePlaneDensity[0], 1.0E-14D);
    }

    @Test
    public void expressionStylesKeepTheOriginalSamplingAndCarvingBehavior() throws Exception {
        CNG density = mock(CNG.class, withSettings().stubOnly());
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            calls.incrementAndGet();
            double y = invocation.getArgument(1);
            return Math.sin(y * 0.2D);
        }).when(density).noiseFastSigned3D(anyDouble(), anyDouble(), anyDouble());
        IrisGeneratorStyle style = mock(IrisGeneratorStyle.class, withSettings().stubOnly());
        doReturn("density_expression").when(style).getExpression();
        doReturn(density).when(style).create(any(RNG.class), any());
        IrisCaveProfile profile = createProfile(false, false).setBaseDensityStyle(style)
                .setDetailWeight(0D).setAllowFluid(false)
                .setDensityThreshold(new IrisStyledRange(0.15D, 0.15D, new IrisGeneratorStyle(NoiseStyle.FLAT)));
        WriterCapture expected = null;
        int expectedSamples = 0;
        for (int step : new int[]{1, 4}) {
            Engine engine = createEngine(128, 110);
            IrisDimension dimension = engine.getDimension();
            doReturn(step).when(dimension).getCaveDensitySamplingStep();
            WriterCapture capture = createWriterCapture(128);
            calls.set(0);
            new IrisCaveCarver3D(engine, profile).carve(capture.writer, 0, 0,
                    fullWeights(), 0D, 0D, null, filledHeights(110));
            assertFalse(capture.carvedCells.isEmpty());
            if (expected == null) {
                expected = capture;
                expectedSamples = calls.get();
            } else {
                assertEquals(expectedSamples, calls.get());
                assertEquals(expected.carvedCells, capture.carvedCells);
                assertEquals(expected.carvedLiquids, capture.carvedLiquids);
            }
        }
    }

    @Test
    public void sparseProfilesSampleOnlyActiveColumnsAndDiscardPreviousPassColumns() {
        for (int sampleStep : new int[]{1, 2, 3}) {
            for (boolean adaptive : new boolean[]{false, true}) {
                Engine engine = createEngine(128, 110);
                AtomicInteger heightSamples = new AtomicInteger();
                doAnswer(invocation -> {
                    heightSamples.incrementAndGet();
                    return 110;
                }).when(engine).getHeight(anyInt(), anyInt(), anyBoolean());
                IrisCaveProfile profile = createProfile(false, false)
                        .setSampleStep(sampleStep).setAdaptiveSampling(adaptive)
                        .setAllowFluid(false).setAllowSurfaceBreak(false)
                        .setDensityThreshold(new IrisStyledRange(2D, 2D, new IrisGeneratorStyle(NoiseStyle.FLAT)));
                IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, profile);
                double[] weights = new double[256];
                weights[0] = 1D;
                weights[255] = 1D;
                WriterCapture first = createWriterCapture(128);

                carver.carve(first.writer, 0, 0, weights, 0.08D, 0.24D);

                assertEquals(2, heightSamples.get());
                assertFalse(first.carvedCells.isEmpty());
                for (String cell : first.carvedCells) {
                    int x = coordinate(cell, 0);
                    int z = coordinate(cell, 2);
                    assertTrue(x == 0 && z == 0 || x == 15 && z == 15);
                }

                Arrays.fill(weights, 0D);
                weights[(7 << 4) | 3] = 1D;
                heightSamples.set(0);
                WriterCapture second = createWriterCapture(128);

                carver.carve(second.writer, 0, 0, weights, 0.08D, 0.24D);

                assertEquals(1, heightSamples.get());
                assertFalse(second.carvedCells.isEmpty());
                for (String cell : second.carvedCells) {
                    assertEquals(7, coordinate(cell, 0));
                    assertEquals(3, coordinate(cell, 2));
                }
            }
        }
    }

    @Test
    public void verticalDensityPreservesTwoBlockModuleTunnelsWithoutBleedingAcrossBands() throws Exception {
        for (int step : new int[]{2, 4, 8}) {
            Engine engine = createEngine(128, 110);
            IrisDimension dimension = engine.getDimension();
            doReturn(step).when(dimension).getCaveDensitySamplingStep();
            IrisCaveProfile profile = createProfile(false, false).setDetailWeight(0D).setAllowFluid(false)
                    .setVerticalEdgeFade(0).setVerticalEdgeFadeStrength(0D).setAllowSurfaceBreak(false)
                    .setDensityThreshold(new IrisStyledRange(0.25D, 0.25D, new IrisGeneratorStyle(NoiseStyle.FLAT)))
                    .setModules(new KList<>(new IrisCaveFieldModule(new IrisGeneratorStyle(NoiseStyle.FLAT),
                            1D, 0D, new IrisRange(5D, 6D), false)));
            IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, profile);
            CNG base = mock(CNG.class, withSettings().stubOnly());
            doReturn(1D).when(base).noiseFastSigned3D(anyDouble(), anyDouble(), anyDouble());
            baseDensityField.set(carver.densityField(), NoiseProgram.compileSigned3D(base));
            CNG module = mock(CNG.class, withSettings().stubOnly());
            doReturn(-1D).when(module).noiseFastSigned3D(anyDouble(), anyDouble(), anyDouble());
            moduleDensityField.set(carver.densityField().modules[0], NoiseProgram.compileSigned3D(module));
            WriterCapture capture = createWriterCapture(128);
            carver.carve(capture.writer, -1, 2, fullWeights(), 0D, 0D, null, filledHeights(110));
            assertEquals(512, capture.carvedCells.size());
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    assertTrue(capture.carvedCells.contains(cellKey(x, 5, z)));
                    assertTrue(capture.carvedCells.contains(cellKey(x, 6, z)));
                    assertFalse(capture.carvedCells.contains(cellKey(x, 4, z)));
                    assertFalse(capture.carvedCells.contains(cellKey(x, 7, z)));
                }
            }
        }
    }

    @Test
    public void carvingReleasesReferencesAfterSuccessAndFailure() throws Exception {
        for (boolean fail : new boolean[]{false, true}) {
            Engine engine = createEngine(128, 110);
            IrisCaveProfile profile = createProfile(false, false).setAdaptiveSampling(true)
                    .setAllowFluid(false).setDetailWeight(0D)
                    .setDensityThreshold(new IrisStyledRange(2D, 2D, new IrisGeneratorStyle(NoiseStyle.FLAT)));
            IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, profile);
            WriterCapture capture = createWriterCapture(128);
            if (fail) {
                AtomicInteger samples = new AtomicInteger();
                CNG density = mock(CNG.class, withSettings().stubOnly());
                doAnswer(invocation -> {
                    if (samples.incrementAndGet() > 300) {
                        throw new IllegalStateException("Density sample failed");
                    }
                    return -1D;
                }).when(density).noiseFastSigned3D(anyDouble(), anyDouble(), anyDouble());
                baseDensityField.set(carver.densityField(), NoiseProgram.compileSigned3D(density));
                assertThrows(IllegalStateException.class, () -> carver.carve(capture.writer, 0, 0,
                        fullWeights(), 0D, 0D, null, filledHeights(110)));
            } else {
                carver.carve(capture.writer, 0, 0, fullWeights(), 0D, 0D, null, filledHeights(110));
                assertFalse(capture.carvedCells.isEmpty());
            }
            CaveCarveScratch scratch = carverScratch(carver);
            assertTrue(scratch.columns.sectionCount() > 0);
            assertFalse(scratch.columns.holdsSectionReferences());
            for (CaveDensityGrid.Column column : scratch.densityColumns) {
                assertNull(column);
            }
            for (CaveDensityGrid.Column column : scratch.cells.lattice.densityColumns) {
                assertNull(column);
            }
            for (CaveDensityGrid.Column column : scratch.cells.lattice.warpColumns) {
                assertNull(column);
            }
        }
    }

    @Test
    public void nestedCarvingPreservesOuterScratch() {
        Engine engine = createEngine(128, 110);
        doReturn(110).when(engine).getHeight(anyInt(), anyInt(), anyBoolean());
        IrisCaveProfile profile = createProfile(true, true).setAdaptiveSampling(false);
        WriterCapture expected = createWriterCapture(128);
        new IrisCaveCarver3D(engine, profile).carve(expected.writer, 2, 3);
        IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, profile);
        WriterCapture nested = createWriterCapture(128);
        AtomicBoolean entered = new AtomicBoolean();
        doAnswer(invocation -> {
            if (entered.compareAndSet(false, true)) {
                carver.carve(nested.writer, -9, -11, fullWeights(), 0D, 0D, null, filledHeights(80));
            }
            return 110;
        }).when(engine).getHeight(anyInt(), anyInt(), anyBoolean());
        WriterCapture actual = createWriterCapture(128);
        carver.carve(actual.writer, 2, 3);
        assertTrue(entered.get());
        assertFalse(nested.carvedCells.isEmpty());
        assertEquals(expected.carvedCells, actual.carvedCells);
        assertEquals(expected.carvedLiquids, actual.carvedLiquids);
    }

    @Test
    public void carvedCellDistributionStableAcrossEquivalentCarvers() {
        Engine engine = createEngine(128, 92);

        IrisCaveCarver3D firstCarver = new IrisCaveCarver3D(engine, createProfile(true, true));
        WriterCapture firstCapture = createWriterCapture(128);
        int firstCarved = firstCarver.carve(firstCapture.writer, 7, -3);

        IrisCaveCarver3D secondCarver = new IrisCaveCarver3D(engine, createProfile(true, true));
        WriterCapture secondCapture = createWriterCapture(128);
        int secondCarved = secondCarver.carve(secondCapture.writer, 7, -3);

        assertTrue(firstCarved > 0);
        assertEquals(firstCarved, secondCarved);
        assertEquals(firstCapture.carvedCells, secondCapture.carvedCells);
        assertEquals(firstCapture.carvedLiquids, secondCapture.carvedLiquids);
    }

    @Test
    public void warpCacheDoesNotCrossContaminateCarverInstancesOnSameThread() throws Exception {
        Engine engine = createEngine(128, 92);
        IrisCaveProfile firstProfile = createProfile(true, false);
        firstProfile.setWarpStyle(new IrisGeneratorStyle(NoiseStyle.SIMPLEX).zoomed(0.1875D));
        IrisCaveProfile secondProfile = createProfile(true, false);
        secondProfile.setWarpStyle(new IrisGeneratorStyle(NoiseStyle.CELLULAR).zoomed(0.1875D));
        IrisCaveProfile controlProfile = createProfile(true, false);
        controlProfile.setWarpStyle(new IrisGeneratorStyle(NoiseStyle.CELLULAR).zoomed(0.1875D));
        IrisCaveCarver3D firstCarver = new IrisCaveCarver3D(engine, firstProfile);
        IrisCaveCarver3D secondCarver = new IrisCaveCarver3D(engine, secondProfile);
        IrisCaveCarver3D controlCarver = new IrisCaveCarver3D(engine, controlProfile);
        int x = 48;
        int y = 64;
        int z = -352;

        double firstDensity = sampleDensity(firstCarver, x, y, z);
        double secondDensity = sampleDensity(secondCarver, x, y, z);
        AtomicReference<Double> controlDensity = new AtomicReference<>();
        AtomicReference<Throwable> controlFailure = new AtomicReference<>();
        Thread controlThread = new Thread(() -> {
            try {
                controlDensity.set(sampleDensity(controlCarver, x, y, z));
            } catch (Throwable throwable) {
                controlFailure.set(throwable);
            }
        }, "Iris cave warp cache control");
        controlThread.start();
        controlThread.join();

        if (controlFailure.get() != null) {
            throw new AssertionError(controlFailure.get());
        }
        assertNotEquals(firstDensity, controlDensity.get(), 0D);
        assertEquals(controlDensity.get(), secondDensity, 0D);
    }

    private double sampleDensity(IrisCaveCarver3D carver, int x, int y, int z) throws Exception {
        return carver.densitySampler().sample(carverScratch(carver), x, y, z);
    }
}
