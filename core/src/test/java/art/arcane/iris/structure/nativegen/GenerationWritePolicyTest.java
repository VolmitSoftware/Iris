package art.arcane.iris.structure.nativegen;

import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.underground.TestWaterCaves;
import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisStaticObjectLayer;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockPositionPredicate;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class GenerationWritePolicyTest {
    private static final int BOTTOM = -64;
    private static final int SEA = TestWaterCaves.SEA + BOTTOM;

    private final HydrologyRuntime runtime = mock(HydrologyRuntime.class);
    private final IrisStaticObjectLayer objects = mock(IrisStaticObjectLayer.class);

    @Test
    public void structuresLeaveWaterCavesAndTheirWallsAlone() {
        NativeBlockPositionPredicate taken = GenerationWritePolicy.structurePositions(engine(true));

        assertTrue("water", taken.test(24, SEA, 8));
        assertTrue("air above the water", taken.test(24, SEA + 3, 8));
        assertTrue("rock under the bed", taken.test(24, SEA - 4, 8));
        assertTrue("rock beside the water", taken.test(24, SEA, 3));
        assertFalse("rock past the wall", taken.test(24, SEA, 0));
        assertFalse("rock deep under the cave", taken.test(24, SEA - 12, 8));
        assertFalse("rock high over the cave", taken.test(24, SEA + 12, 8));
        assertFalse("the next chunk over", taken.test(24, SEA, 40));
    }

    @Test
    public void everyChunkIsWorkedOutOnce() {
        NativeBlockPositionPredicate taken = GenerationWritePolicy.structurePositions(engine(true));

        for (int x = 16; x < 32; x++) {
            taken.test(x, SEA, 8);
        }

        verify(runtime, times(1)).waterCaves(eq(1), eq(0), anyInt());
    }

    @Test
    public void structuresStillLeaveStaticObjectsAlone() {
        Engine engine = engine(true);
        when(objects.contains(200, 10, 200)).thenReturn(true);

        assertTrue(GenerationWritePolicy.structurePositions(engine).test(200, 10 + BOTTOM, 200));
    }

    @Test
    public void worldsWithoutRiversNeverAskForCaves() {
        assertFalse(GenerationWritePolicy.structurePositions(engine(false)).test(24, SEA, 8));

        verify(runtime, never()).waterCaves(anyInt(), anyInt(), anyInt());
    }

    private Engine engine(boolean rivers) {
        List<WaterCave> caves = List.of(TestWaterCaves.straight(1L, 0f, 8f, TestWaterCaves.SEA));
        when(runtime.waterCaves(anyInt(), eq(0), anyInt())).thenReturn(caves);
        when(runtime.raster(anyInt(), anyInt())).thenReturn(ChunkWaterRaster.EMPTY);
        IrisComplex complex = mock(IrisComplex.class);
        when(complex.getHydrologyRuntime()).thenReturn(runtime);
        when(objects.forTransition(any())).thenReturn(objects);
        IrisDimension dimension = mock(IrisDimension.class);
        when(dimension.getStaticObjectLayer(any())).thenReturn(objects);
        when(dimension.getLandmarks()).thenReturn(new KList<>());
        when(dimension.getDisabledComponents()).thenReturn(new KList<>());
        when(dimension.isUseMantle()).thenReturn(true);
        IrisHydrology hydrology = new IrisHydrology();
        hydrology.setEnabled(rivers);
        when(dimension.getHydrology()).thenReturn(hydrology);
        when(dimension.getStructures()).thenReturn(new KList<>());
        when(dimension.getAllRegions(any())).thenReturn(new KList<>());
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>());
        IrisData data = MockPackData.stubOnly();
        Engine engine = mock(Engine.class);
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getMinHeight()).thenReturn(BOTTOM);
        when(engine.getData()).thenReturn(data);
        when(engine.getAllBiomes()).thenReturn(new KList<>());
        when(engine.getSeedManager()).thenReturn(new SeedManager(77L));
        return engine;
    }
}
