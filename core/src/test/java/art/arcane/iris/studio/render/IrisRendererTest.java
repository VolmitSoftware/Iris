package art.arcane.iris.studio.render;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Test;

import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class IrisRendererTest {
    private static final int BLACK = 0xFF000000;

    @Test
    public void everyPixelHasTheColourOfItsSurfaceBiome() {
        IrisBiome west = biome("#738249");
        IrisBiome east = biome("#2255AA");
        Engine engine = mock(Engine.class);
        IrisComplex complex = mock(IrisComplex.class);
        when(engine.getComplex()).thenReturn(complex);
        when(complex.getTrueBiomeStream()).thenReturn(ProceduralStream.of(
                (x, z) -> z >= 24D ? null : x < 0D ? west : east, Interpolated.of(value -> 0D, value -> west)));

        BufferedImage image = new IrisRenderer(engine).render(-32D, 0D, 64D, 32);

        assertEquals(0xFF738249, image.getRGB(0, 0));
        assertEquals(0xFF738249, image.getRGB(15, 11));
        assertEquals(0xFF2255AA, image.getRGB(16, 11));
        assertEquals(0xFF2255AA, image.getRGB(31, 0));
        assertEquals(BLACK, image.getRGB(0, 12));
    }

    @Test
    public void invalidRequestsAreRejectedBeforeSamplingTheEngine() {
        Engine engine = mock(Engine.class);
        IrisRenderer renderer = new IrisRenderer(engine);

        assertThrows(IllegalArgumentException.class, () -> renderer.render(0D, 0D, 128D, 0));
        assertThrows(IllegalArgumentException.class, () -> renderer.render(0D, 0D, 0D, 128));
        assertThrows(IllegalArgumentException.class, () -> renderer.render(Double.NaN, 0D, 128D, 128));
        verifyNoInteractions(engine);
    }

    @Test
    public void samplingGroupsStayWithinAStreamCacheCell() {
        assertEquals(16, IrisRenderer.sampleGroup(1D, 128));
        assertEquals(4, IrisRenderer.sampleGroup(4D, 128));
        assertEquals(1, IrisRenderer.sampleGroup(32D, 128));
        assertEquals(1, IrisRenderer.sampleGroup(0D, 128));
    }

    private static IrisBiome biome(String color) {
        IrisBiome biome = new IrisBiome();
        biome.setColor(color);
        return biome;
    }
}
