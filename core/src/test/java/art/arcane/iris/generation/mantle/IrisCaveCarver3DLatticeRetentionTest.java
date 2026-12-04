package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.program.NoiseProgram;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.withSettings;

public class IrisCaveCarver3DLatticeRetentionTest extends IrisCaveCarver3DSupport {
    @Test
    public void sharedDensityLatticeReproducesIsolatedCarvesAcrossNeighbourChunks() throws Exception {
        Engine engine = createEngine(96, 90);
        for (boolean warp : new boolean[]{false, true}) {
            for (boolean modules : new boolean[]{false, true}) {
                AtomicLong sharedSamples = new AtomicLong();
                AtomicLong isolatedSamples = new AtomicLong();
                IrisCaveCarver3D shared = new IrisCaveCarver3D(engine,
                        createProfile(warp, modules).setAdaptiveSampling(true), new CaveDensityGrid(4096));
                baseDensityField.set(shared.densityField(), NoiseProgram.compileSigned3D(new CountingCNG((NoiseProgram) baseDensityField.get(shared.densityField()), sharedSamples)));
                for (int chunkX = -1; chunkX <= 1; chunkX++) {
                    for (int chunkZ = -1; chunkZ <= 1; chunkZ++) {
                        WriterCapture sharedCapture = createWriterCapture(96);
                        int sharedCarved = shared.carve(sharedCapture.writer, chunkX, chunkZ, fullWeights(), 0D, 0D,
                                null, filledHeights(90));
                        IrisCaveCarver3D isolated = new IrisCaveCarver3D(engine,
                                createProfile(warp, modules).setAdaptiveSampling(true));
                        baseDensityField.set(isolated.densityField(), NoiseProgram.compileSigned3D(new CountingCNG((NoiseProgram) baseDensityField.get(isolated.densityField()), isolatedSamples)));
                        WriterCapture isolatedCapture = createWriterCapture(96);
                        int isolatedCarved = isolated.carve(isolatedCapture.writer, chunkX, chunkZ, fullWeights(), 0D, 0D,
                                null, filledHeights(90));
                        assertTrue(isolatedCarved > 0);
                        assertEquals(isolatedCarved, sharedCarved);
                        assertEquals(isolatedCapture.carvedCells, sharedCapture.carvedCells);
                        assertEquals(isolatedCapture.carvedLiquids, sharedCapture.carvedLiquids);
                    }
                }
                assertTrue("warp=" + warp + " modules=" + modules + " shared=" + sharedSamples.get()
                                + " isolated=" + isolatedSamples.get(),
                        sharedSamples.get() < isolatedSamples.get() * 3 / 4);
            }
        }
    }

    @Test
    public void retainedLatticeColumnsPreserveRawSamplesThroughEvictionAndClear() throws Exception {
        Engine engine = createEngine(128, 110);
        for (boolean warp : new boolean[]{false, true}) {
            for (boolean modules : new boolean[]{false, true}) {
                AtomicInteger lookups = new AtomicInteger();
                CaveDensityGrid grid = countingGrid(4, lookups);
                IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, createProfile(warp, modules), grid);
                CaveCarveScratch retained = new CaveCarveScratch();
                CaveCarveScratch reference = new CaveCarveScratch();
                for (int y = 0; y < 128; y++) {
                    if (y == 64) {
                        grid.clear();
                    }
                    for (int x = -16; x <= 0; x += 8) {
                        for (int z = 32; z <= 48; z += 8) {
                            double expected = carver.densitySampler().samplePlane(reference, x, y, z);
                            double actual = carver.latticeCache().planeDensity(retained, x, y, z);
                            assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual));
                        }
                    }
                    assertEquals(Double.doubleToRawLongBits(carver.densitySampler().samplePlane(reference, -15, y, 33)),
                            Double.doubleToRawLongBits(carver.latticeCache().planeDensity(retained, -15, y, 33)));
                }
                assertEquals(9, lookups.get());
                retained.releaseReferences();
                carver.latticeCache().planeDensity(retained, -16, 1, 32);
                assertEquals(10, lookups.get());
                double expected = carver.densitySampler().samplePlane(reference, 16, 1, 32);
                double actual = carver.latticeCache().planeDensity(retained, 16, 1, 32);
                assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual));
                assertEquals(11, lookups.get());
                IrisCaveCarver3D reloaded = new IrisCaveCarver3D(engine,
                        createProfile(warp, modules).setBaseWeight(0.73D), grid);
                expected = reloaded.densitySampler().samplePlane(new CaveCarveScratch(), 16, 1, 32);
                actual = reloaded.latticeCache().planeDensity(retained, 16, 1, 32);
                assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual));
                assertEquals(12, lookups.get());
            }
        }
    }

    @Test
    public void retainedLatticeColumnsMatchOriginalCarvesAndReduceLookups() throws Exception {
        Field fixedDensity = CaveDensityField.class.getDeclaredField("fixedStyles");
        fixedDensity.setAccessible(true);
        Engine engine = createEngine(128, 110);
        for (boolean warp : new boolean[]{false, true}) {
            for (boolean modules : new boolean[]{false, true}) {
                AtomicInteger originalLookups = new AtomicInteger();
                AtomicInteger retainedLookups = new AtomicInteger();
                IrisCaveCarver3D original = new IrisCaveCarver3D(engine,
                        createProfile(warp, modules), countingGrid(4096, originalLookups));
                fixedDensity.set(original.densityField(), false);
                IrisCaveCarver3D retained = new IrisCaveCarver3D(engine,
                        createProfile(warp, modules), countingGrid(4096, retainedLookups));
                for (int chunkX = -1; chunkX <= 0; chunkX++) {
                    WriterCapture expected = createWriterCapture(128);
                    WriterCapture actual = createWriterCapture(128);
                    assertEquals(original.carve(expected.writer, chunkX, -3, fullWeights(), 0D, 0D,
                                    null, filledHeights(110)),
                            retained.carve(actual.writer, chunkX, -3, fullWeights(), 0D, 0D,
                                    null, filledHeights(110)));
                    assertFalse(expected.carvedCells.isEmpty());
                    assertEquals(expected.carvedCells, actual.carvedCells);
                    assertEquals(expected.carvedLiquids, actual.carvedLiquids);
                }
                assertEquals(18, retainedLookups.get());
                assertTrue(originalLookups.get() > retainedLookups.get() * 50);
            }
        }
    }

    @Test
    public void expressionDensityDoesNotRetainEvictedColumns() throws Exception {
        Engine engine = createEngine(128, 110);
        CNG density = mock(CNG.class, withSettings().stubOnly());
        AtomicInteger samples = new AtomicInteger();
        doAnswer(invocation -> samples.incrementAndGet() * 0.125D).when(density)
                .noiseFastSigned3D(anyDouble(), anyDouble(), anyDouble());
        IrisGeneratorStyle style = mock(IrisGeneratorStyle.class, withSettings().stubOnly());
        doReturn("density_expression").when(style).getExpression();
        doReturn(density).when(style).create(any(RNG.class), any());
        AtomicInteger lookups = new AtomicInteger();
        CaveDensityGrid grid = countingGrid(4, lookups);
        IrisCaveCarver3D carver = new IrisCaveCarver3D(engine,
                createProfile(false, false).setBaseDensityStyle(style).setDetailWeight(0D), grid);
        CaveCarveScratch scratch = new CaveCarveScratch();
        double first = carver.latticeCache().planeDensity(scratch, -16, 20, 32);
        grid.clear();
        double second = carver.latticeCache().planeDensity(scratch, -16, 20, 32);
        assertNotEquals(Double.doubleToRawLongBits(first), Double.doubleToRawLongBits(second));
        assertEquals(2, samples.get());
        assertEquals(2, lookups.get());
        for (CaveDensityGrid.Column column : scratch.densityColumns) {
            assertNull(column);
        }
    }

    @Test
    public void nestedAdaptiveCarvingPreservesRetainedColumns() throws Exception {
        Engine engine = createEngine(128, 110);
        IrisCaveProfile profile = createProfile(true, true);
        WriterCapture expected = createWriterCapture(128);
        new IrisCaveCarver3D(engine, profile).carve(expected.writer, -1, 2,
                fullWeights(), 0D, 0D, null, filledHeights(110));
        IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, profile);
        NoiseProgram original = (NoiseProgram) baseDensityField.get(carver.densityField());
        CNG density = mock(CNG.class, withSettings().stubOnly());
        AtomicBoolean entered = new AtomicBoolean();
        WriterCapture nested = createWriterCapture(128);
        doAnswer(invocation -> {
            if (entered.compareAndSet(false, true)) {
                carver.carve(nested.writer, -9, -11, fullWeights(), 0D, 0D, null, filledHeights(80));
            }
            double x = invocation.getArgument(0);
            double y = invocation.getArgument(1);
            double z = invocation.getArgument(2);
            return original.sampleSigned3D(x, y, z);
        }).when(density).noiseFastSigned3D(anyDouble(), anyDouble(), anyDouble());
        baseDensityField.set(carver.densityField(), NoiseProgram.compileSigned3D(density));
        WriterCapture actual = createWriterCapture(128);
        carver.carve(actual.writer, -1, 2, fullWeights(), 0D, 0D, null, filledHeights(110));
        assertTrue(entered.get());
        assertFalse(nested.carvedCells.isEmpty());
        assertEquals(expected.carvedCells, actual.carvedCells);
        assertEquals(expected.carvedLiquids, actual.carvedLiquids);
    }

    private CaveDensityGrid countingGrid(int capacity, AtomicInteger lookups) {
        CaveDensityGrid grid = spy(new CaveDensityGrid(capacity));
        doAnswer(invocation -> {
            lookups.incrementAndGet();
            return invocation.callRealMethod();
        }).when(grid).column(any(), anyInt(), anyInt(), anyInt());
        return grid;
    }
}
