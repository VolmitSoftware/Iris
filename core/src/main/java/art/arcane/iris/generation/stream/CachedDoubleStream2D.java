package art.arcane.iris.generation.stream;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.MeteredCache;
import art.arcane.volmlib.util.stream.BasicStream;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.cache.WorldCache2DDouble;

public class CachedDoubleStream2D extends BasicStream<Double> implements ProceduralStream<Double>, MeteredCache,
        MemoryBudget.Participant, ChunkFillableStream2D, ChunkFillableDoubleStream2D {
    static final long CHUNK_BYTES = HeapBytes.object(HeapBytes.references(2))
            + HeapBytes.bytes(256) + HeapBytes.doubles(256)
            + ChunkCacheMeter.MAP_ENTRY_BYTES;

    private final String name;
    private final ProceduralStream<Double> stream;
    private final WorldCache2DDouble cache;
    private final Engine engine;
    private final ChunkCacheMeter meter = new ChunkCacheMeter();

    public CachedDoubleStream2D(String name, Engine engine, ProceduralStream<Double> stream) {
        super();
        this.name = name;
        this.stream = stream;
        this.engine = engine;
        this.cache = new WorldCache2DDouble((x, z) -> {
            long start = System.nanoTime();
            try {
                return ProvisionalSampling.memoizableDouble(stream, x, z);
            } finally {
                meter.miss(System.nanoTime() - start);
            }
        }, ChunkCacheMeter.STARTING_CHUNKS);
        IrisServices.get(PreservationRegistry.class).registerCache(this);
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public long weightBytes() {
        return cache.getSize() / 256L * CHUNK_BYTES;
    }

    @Override
    public CacheMeter meter() {
        return meter.settle();
    }

    @Override
    public void limit(long bytes) {
        cache.setMaximumChunks(ChunkCacheMeter.chunksFor(bytes, CHUNK_BYTES));
    }

    @Override
    public double toDouble(Double t) {
        return t;
    }

    @Override
    public Double fromDouble(double d) {
        return d;
    }

    @Override
    public Double get(double x, double z) {
        return getDouble(x, z);
    }

    @Override
    public Double get(double x, double y, double z) {
        return stream.get(x, y, z);
    }

    @Override
    public double getDouble(double x, double z) {
        meter.lookup();
        try {
            return cache.get((int) x, (int) z);
        } catch (ProvisionalSampling.Unmemoizable provisional) {
            return provisional.doubleValue();
        }
    }

    public void getBatch(long[] coordinates, int count, double[] target, WorldCache2DDouble.BatchResolver resolver) {
        meter.lookups(count);
        try {
            cache.getBatch(coordinates, count, target, (missing, size, values) -> {
                long start = System.nanoTime();
                try {
                    ProvisionalSampling.memoizable(() -> {
                        resolver.resolve(missing, size, values);
                        return values;
                    });
                } finally {
                    meter.misses(size, System.nanoTime() - start);
                }
            });
        } catch (ProvisionalSampling.Unmemoizable provisional) {
            for (int index = 0; index < count; index++) {
                target[index] = getDouble((int) (coordinates[index] >> 32), (int) coordinates[index]);
            }
        }
    }

    @Override
    public long getSize() {
        return cache.getSize();
    }

    @Override
    public long getMaxSize() {
        return cache.getMaxSize();
    }

    @Override
    public boolean isClosed() {
        return engine.isClosed();
    }

    @Override
    public void fillChunkRaw(int worldX, int worldZ, Object[] target) {
        int chunkX = worldX >> 4;
        int chunkZ = worldZ >> 4;
        meter.lookups(256);
        try {
            cache.fillChunk(chunkX, chunkZ, target);
        } catch (ProvisionalSampling.Unmemoizable provisional) {
            int originX = chunkX << 4;
            int originZ = chunkZ << 4;
            for (int index = 0; index < 256; index++) {
                target[index] = getDouble(originX + (index & 15), originZ + (index >> 4));
            }
        }
    }

    @Override
    public void fillChunkDoubles(int worldX, int worldZ, double[] target) {
        int chunkX = worldX >> 4;
        int chunkZ = worldZ >> 4;
        meter.lookups(256);
        try {
            cache.fillChunk(chunkX, chunkZ, target);
        } catch (ProvisionalSampling.Unmemoizable provisional) {
            int originX = chunkX << 4;
            int originZ = chunkZ << 4;
            for (int index = 0; index < 256; index++) {
                target[index] = getDouble(originX + (index & 15), originZ + (index >> 4));
            }
        }
    }
}
