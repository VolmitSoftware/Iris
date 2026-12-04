package art.arcane.iris.platform.biome;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.IrisDimension;
import org.junit.Test;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class BiomeResolverTest {
    @Test
    public void featureOwnsPublishedBiomeAboveDepthGateAndBeforeStackOwnership() {
        Engine engine = mock(Engine.class);
        IrisBiome feature = mock(IrisBiome.class);
        IrisDimension host = new IrisDimension();
        when(engine.getComplex()).thenReturn(mock(IrisComplex.class));
        when(engine.getMinHeight()).thenReturn(-64);
        when(engine.getDimension()).thenReturn(host);
        when(engine.getSubterrainBiome(12, 224, -20)).thenReturn(feature);
        DimensionStackLayout stack = mock(DimensionStackLayout.class);

        BiomeResolution resolved = new BiomeResolver(engine).resolveVisible(BiomeColumns.of(engine), 3, 40, -5, null, stack);

        assertSame(feature, resolved.irisBiome());
        assertSame(host, resolved.dimension());
        assertTrue(resolved.underground());
        verify(engine).getSubterrainBiome(12, 224, -20);
        verifyNoInteractions(stack);
    }
}
