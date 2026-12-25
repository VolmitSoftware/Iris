package art.arcane.iris.studio.map;

import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.volmlib.util.function.NoiseProvider;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public final class PackGeneratorSamplerTest {
    @Test
    public void samplesTheGeneratorWithItsMixedSeed() {
        PackRuntime runtime = mock(PackRuntime.class);
        IrisGenerator generator = mock(IrisGenerator.class);
        long seed = new RNG(4711L).nextParallelRNG(3245).lmax();
        when(generator.getHeight(any(PackRuntime.class), anyDouble(), anyDouble(), anyLong())).thenReturn(-1D);
        when(generator.getHeight(runtime, 12.5D, -4D, seed)).thenReturn(0.75D);

        NoiseProvider sampler = PackGeneratorSampler.of(generator, runtime, 4711L);

        assertEquals(0.75D, sampler.noise(12.5D, -4D), 0D);
    }
}
