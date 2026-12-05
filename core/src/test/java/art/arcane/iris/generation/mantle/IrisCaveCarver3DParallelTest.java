package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.IrisStyledRange;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.program.NoiseProgram;
import org.junit.Test;

import java.util.Arrays;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

public class IrisCaveCarver3DParallelTest extends IrisCaveCarver3DSupport {
    @Test
    public void verticalDensityMatchesParallelDecisionsAndKeepsSurfaceFluidBarriers() throws Exception {
        try (ForkJoinPool pool = new ForkJoinPool(4)) {
            for (boolean warp : new boolean[]{false, true}) {
                Engine engine = createEngine(128, 110);
                IrisDimension dimension = engine.getDimension();
                doReturn(4).when(dimension).getCaveDensitySamplingStep();
                doReturn(IrisWorld.builder().minHeight(-63).maxHeight(65).build()).when(engine).getWorld();
                IrisCaveProfile profile = createProfile(warp, true).setFluidRequiresFloor(false)
                        .setDensityThreshold(new IrisStyledRange(0.15D, 0.15D, new IrisGeneratorStyle(NoiseStyle.FLAT)));
                IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, profile);
                long[] boundaries = new long[256];
                Arrays.fill(boundaries, SurfaceFluidBoundaryPlan.boundary(
                        SurfaceFluidBoundaryPlan.NO_BOUNDARY, Integer.MIN_VALUE));
                boundaries[16] = SurfaceFluidBoundaryPlan.boundary(61, 64);
                WriterCapture serial = createWriterCapture(128);
                WriterCapture parallel = createWriterCapture(128);
                int[] heights = filledHeights(110);
                int expected = carver.carve(serial.writer, -17, 19, fullWeights(), 0D, 0D,
                        null, heights, boundaries, null, null, new CaveFluidSupportPlan());
                int actual = pool.submit(() -> carver.carve(parallel.writer, -17, 19, fullWeights(), 0D, 0D,
                        null, heights, boundaries, null, null, new CaveFluidSupportPlan())).get(20, TimeUnit.SECONDS);
                assertTrue(expected > 0);
                assertEquals(expected, actual);
                assertEquals(serial.carvedCells, parallel.carvedCells);
                assertEquals(serial.carvedLiquids, parallel.carvedLiquids);
                for (int y = 61; y <= 64; y++) {
                    assertFalse(serial.carvedCells.contains(cellKey(1, y, 0)));
                }
                assertTrue(countLiquid(serial, (byte) 2) > 0);
                assertTrue(countLiquid(serial, (byte) 0) > 0);
                assertTrue(maxY(serial.carvedCells) <= 110);
            }
        }
    }

    @Test
    public void parallelDensityPreservesExactAndAdaptiveCavernsAndLiquids() throws Exception {
        try (ForkJoinPool pool = new ForkJoinPool(4)) {
            for (boolean adaptive : new boolean[]{false, true}) {
                for (boolean warp : new boolean[]{false, true}) {
                    for (boolean modules : new boolean[]{false, true}) {
                        Engine engine = createEngine(128, 110);
                        IrisCaveProfile profile = createProfile(warp, modules).setAdaptiveSampling(adaptive)
                                .setDensityThreshold(new IrisStyledRange(0.08D, 0.08D, new IrisGeneratorStyle(NoiseStyle.FLAT)))
                                .setFluidRequiresFloor(true);
                        IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, profile);
                        WriterCapture serial = createWriterCapture(128);
                        WriterCapture parallel = createWriterCapture(128);
                        int[] heights = filledHeights(110);
                        double[] weights = fullWeights();
                        long[] boundaries = new long[256];
                        Arrays.fill(boundaries, SurfaceFluidBoundaryPlan.boundary(
                                SurfaceFluidBoundaryPlan.NO_BOUNDARY, Integer.MIN_VALUE));
                        for (int column = 0; column < 256; column += 11) {
                            heights[column] = 80;
                            weights[column] = column % 3 == 0 ? 0D : 0.6D;
                            boundaries[column] = SurfaceFluidBoundaryPlan.boundary(56, 64);
                        }
                        int expected = carver.carve(serial.writer, -17, 19, weights, 0.1D, 0.15D,
                                null, heights, boundaries, null, null, new CaveFluidSupportPlan());
                        int actual = pool.submit(() -> carver.carve(parallel.writer, -17, 19, weights, 0.1D, 0.15D,
                                null, heights, boundaries, null, null, new CaveFluidSupportPlan())).get(20, TimeUnit.SECONDS);
                        assertTrue(expected > 0);
                        assertEquals(expected, actual);
                        assertEquals(serial.carvedCells, parallel.carvedCells);
                        assertEquals(serial.carvedLiquids, parallel.carvedLiquids);
                    }
                }
            }
        }
    }

    @Test
    public void rejectedParallelVoxelsDoNotSampleAquifers() throws Exception {
        Engine engine = createEngine(128, 110);
        IrisCaveProfile profile = createProfile(false, false).setAdaptiveSampling(false)
                .setBaseDensityStyle(new IrisGeneratorStyle(NoiseStyle.FLAT))
                .setDetailWeight(0D)
                .setDensityThreshold(new IrisStyledRange(-2D, -2D, new IrisGeneratorStyle(NoiseStyle.FLAT)));
        IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, profile);
        CNG detail = mock(CNG.class, withSettings().stubOnly());
        doAnswer(invocation -> {
            throw new AssertionError("Rejected voxel sampled an aquifer");
        }).when(detail).noiseFastSigned3D(anyDouble(), anyDouble(), anyDouble());
        detailDensityField.set(carver.densityField(), NoiseProgram.compileSigned3D(detail));
        WriterCapture capture = createWriterCapture(128);
        try (ForkJoinPool pool = new ForkJoinPool(4)) {
            assertEquals(0, pool.submit(() -> carver.carve(capture.writer, 0, 0, fullWeights(),
                    0D, 0D, null, filledHeights(110))).get(20, TimeUnit.SECONDS).intValue());
        }
        assertTrue(capture.carvedCells.isEmpty());
    }

    @Test
    public void parallelMaterialDecisionsPreserveLavaFluidAndForcedAir() throws Exception {
        try (ForkJoinPool pool = new ForkJoinPool(4)) {
            for (boolean lava : new boolean[]{false, true}) {
                Engine engine = createEngine(128, 110);
                IrisCaveProfile profile = createProfile(true, true).setAdaptiveSampling(true)
                        .setAllowLava(lava).setFluidRequiresFloor(false)
                        .setDensityThreshold(new IrisStyledRange(2D, 2D, new IrisGeneratorStyle(NoiseStyle.FLAT)));
                IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, profile);
                WriterCapture serial = createWriterCapture(128);
                WriterCapture parallel = createWriterCapture(128);
                int[] heights = filledHeights(110);
                int expected = carver.carve(serial.writer, 7, -3, fullWeights(), 0D, 0D, null, heights);
                int actual = pool.submit(() -> carver.carve(parallel.writer, 7, -3, fullWeights(), 0D, 0D,
                        null, heights)).get(20, TimeUnit.SECONDS);
                assertEquals(expected, actual);
                assertEquals(serial.carvedCells, parallel.carvedCells);
                assertEquals(serial.carvedLiquids, parallel.carvedLiquids);
                assertTrue(countLiquid(serial, (byte) 0) > 0);
                assertTrue(countLiquid(serial, (byte) 1) > 0);
                assertTrue(countLiquid(serial, lava ? (byte) 2 : (byte) 3) > 0);
            }
        }
    }

    @Test
    public void parallelLatticePreservesCavernsAndResolvedFluidSupport() throws Exception {
        try (ForkJoinPool pool = new ForkJoinPool(4)) {
            for (int step : new int[]{3, 5}) {
                Engine engine = createEngine(384, 360);
                IrisCaveProfile profile = createProfile(true, true).setSampleStep(step)
                        .setVerticalRange(new IrisRange(6, 350))
                        .setDensityThreshold(new IrisStyledRange(0.08D, 0.08D, new IrisGeneratorStyle(NoiseStyle.FLAT)))
                        .setFluidRequiresFloor(true);
                IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, profile);
                WriterCapture serial = createWriterCapture(384);
                WriterCapture parallel = createWriterCapture(384);
                int[] heights = filledHeights(340);
                double[] weights = fullWeights();
                for (int column = 0; column < 256; column += 7) {
                    heights[column] = 80;
                    weights[column] = column % 3 == 0 ? 0D : 0.6D;
                }
                int expected = carver.carve(serial.writer, 9, -7, weights, 0.1D, 0.15D, null, heights);
                int actual = pool.submit(() -> carver.carve(parallel.writer, 9, -7, weights, 0.1D, 0.15D,
                        null, heights)).get(20, TimeUnit.SECONDS);
                assertTrue(expected > 0);
                assertEquals(expected, actual);
                assertEquals(serial.carvedCells, parallel.carvedCells);
                assertEquals(serial.carvedLiquids, parallel.carvedLiquids);
            }
        }
    }

    @Test
    public void expressionsInDensityFracturesDisableParallelClassification() throws Exception {
        IrisCaveProfile profile = createProfile(true, true);
        assertTrue(CaveDensityField.hasFixedStyles(profile));
        profile.getWarpStyle().setFracture(new IrisGeneratorStyle(NoiseStyle.SIMPLEX).setExpression("live-height"));
        assertFalse(CaveDensityField.hasFixedStyles(profile));
        profile = createProfile(true, true);
        profile.getModules().get(0).getStyle().setExpression("live-height");
        assertFalse(CaveDensityField.hasFixedStyles(profile));
    }
}
