package art.arcane.iris.generation.stream;

import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.spi.IrisServices;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Test;
import org.mockito.MockedStatic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

public class CachedStreamBudgetTest {
    @Test
    public void doubleCacheWeighsResidentChunksAndShrinksUnderALowerLimit() {
        try (MockedStatic<IrisServices> services = mockStatic(IrisServices.class)) {
            services.when(() -> IrisServices.get(PreservationRegistry.class)).thenReturn(mock(PreservationRegistry.class));
            CachedDoubleStream2D cached = new CachedDoubleStream2D("heights", mock(Engine.class),
                    ProceduralStream.ofDouble((x, z) -> x * 31D + z));
            cached.limit(64L * CachedDoubleStream2D.CHUNK_BYTES);
            double[] target = new double[256];
            for (int chunk = 0; chunk < 32; chunk++) {
                cached.fillChunkDoubles(chunk << 4, 0, target);
            }

            assertEquals(32L * CachedDoubleStream2D.CHUNK_BYTES, cached.weightBytes());

            cached.limit(8L * CachedDoubleStream2D.CHUNK_BYTES);

            assertEquals(8L * CachedDoubleStream2D.CHUNK_BYTES, cached.weightBytes());
            assertEquals(8L * 256L, cached.getMaxSize());
        }
    }

    @Test
    public void doubleCacheCountsResolverCallsAsMissesAndTheRestAsHits() {
        try (MockedStatic<IrisServices> services = mockStatic(IrisServices.class)) {
            services.when(() -> IrisServices.get(PreservationRegistry.class)).thenReturn(mock(PreservationRegistry.class));
            CachedDoubleStream2D cached = new CachedDoubleStream2D("heights", mock(Engine.class),
                    ProceduralStream.ofDouble((x, z) -> x + z));
            cached.limit(CachedDoubleStream2D.CHUNK_BYTES);

            cached.getDouble(1, 2);
            cached.getDouble(1, 2);
            cached.getDouble(1, 2);
            cached.getDouble(3, 2);
            CacheMeter meter = cached.meter();

            assertEquals(2L, meter.misses());
            assertEquals(2L, meter.hits());
            cached.getDouble(3, 2);
            assertEquals(3L, cached.meter().hits());
        }
    }

    @Test
    public void objectCacheWeighsResidentChunksAndShrinksUnderALowerLimit() {
        try (MockedStatic<IrisServices> services = mockStatic(IrisServices.class)) {
            services.when(() -> IrisServices.get(PreservationRegistry.class)).thenReturn(mock(PreservationRegistry.class));
            CachedStream2D<String> cached = new CachedStream2D<>("labels", mock(Engine.class),
                    ProceduralStream.of((x, z) -> "column", Interpolated.of(value -> 0D, value -> "column")));
            cached.limit(64L * CachedStream2D.CHUNK_BYTES);
            Object[] target = new Object[256];
            for (int chunk = 0; chunk < 16; chunk++) {
                cached.fillChunkRaw(0, chunk << 4, target);
            }

            assertEquals(16L * CachedStream2D.CHUNK_BYTES, cached.weightBytes());
            assertEquals(16L * 256L, cached.meter().misses());

            cached.limit(CachedStream2D.CHUNK_BYTES / 2L);

            assertTrue(cached.weightBytes() <= CachedStream2D.CHUNK_BYTES);
        }
    }
}
