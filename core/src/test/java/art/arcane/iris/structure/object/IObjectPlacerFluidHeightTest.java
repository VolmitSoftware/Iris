package art.arcane.iris.structure.object;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class IObjectPlacerFluidHeightTest {
    @Test
    public void missingEngineOrComplexFallsBackToThePlacersScalarHead() {
        IObjectPlacer withoutEngine = mock(IObjectPlacer.class, CALLS_REAL_METHODS);
        when(withoutEngine.getFluidHeight()).thenReturn(63);
        when(withoutEngine.getEngine()).thenReturn(null);

        assertEquals(63, withoutEngine.getFluidHeight(12, -7));

        IObjectPlacer withoutComplex = mock(IObjectPlacer.class, CALLS_REAL_METHODS);
        PlacementWorld world = mock(PlacementWorld.class);
        when(withoutComplex.getFluidHeight()).thenReturn(63);
        when(withoutComplex.getEngine()).thenReturn(world);
        when(world.samplesTerrain()).thenReturn(false);

        assertEquals(63, withoutComplex.getFluidHeight(12, -7));
    }

    @Test
    public void engineLocalPlacersUseTheRoundedPerColumnWaterHead() {
        IObjectPlacer placer = placer(127, 127, 130.6D);

        assertEquals(131, placer.getFluidHeight(12, -7));

        verify(placer.getEngine()).waterHeadAt(12, -7);
    }

    @Test
    public void worldCoordinatePlacersShiftTheLocalWaterHeadExactlyOnce() {
        IObjectPlacer placer = placer(63, 127, 130.6D);

        assertEquals(67, placer.getFluidHeight(12, -7));

        verify(placer.getEngine()).waterHeadAt(12, -7);
    }

    private static IObjectPlacer placer(int placerFluidHeight, int dimensionFluidHeight, double waterHeadHeight) {
        IObjectPlacer placer = mock(IObjectPlacer.class, CALLS_REAL_METHODS);
        PlacementWorld world = mock(PlacementWorld.class);

        when(placer.getFluidHeight()).thenReturn(placerFluidHeight);
        when(placer.getEngine()).thenReturn(world);
        when(world.samplesTerrain()).thenReturn(true);
        when(world.dimensionFluidHeight()).thenReturn(dimensionFluidHeight);
        when(world.waterHeadAt(12, -7)).thenReturn(waterHeadHeight);
        return placer;
    }
}
