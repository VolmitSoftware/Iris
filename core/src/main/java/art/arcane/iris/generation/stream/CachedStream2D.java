/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.generation.stream;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.MeteredCache;
import art.arcane.volmlib.util.cache.ChunkCache2D;
import art.arcane.volmlib.util.cache.WorldCache2D;
import art.arcane.volmlib.util.stream.BasicStream;
import art.arcane.volmlib.util.stream.ProceduralStream;
/**
 * Cached values are the stream's shared biome and region instances, so a resident chunk weighs only its slot arrays.
 */
public class CachedStream2D<T> extends BasicStream<T> implements ProceduralStream<T>, MeteredCache,
        MemoryBudget.Participant, ChunkFillableStream2D {
    static final long CHUNK_BYTES = HeapBytes.object(HeapBytes.references(2) + 2L)
            + HeapBytes.array(256, HeapBytes.REFERENCE) + HeapBytes.bytes(256)
            + ChunkCacheMeter.MAP_ENTRY_BYTES;

    private final String name;
    private final ProceduralStream<T> stream;
    private final WorldCache2D<T> cache;
    private final Engine engine;
    private final ChunkCacheMeter meter = new ChunkCacheMeter();

    public CachedStream2D(String name, Engine engine, ProceduralStream<T> stream) {
        super();
        this.name = name;
        this.stream = stream;
        this.engine = engine;
        cache = WorldCache2D.<T>ofInts((x, z) -> {
            long start = System.nanoTime();
            try {
                return ProvisionalSampling.memoizable(stream, x, z);
            } finally {
                meter.miss(System.nanoTime() - start);
            }
        }, ChunkCacheMeter.STARTING_CHUNKS, () -> new ChunkCache2D<>("iris"));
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
    public double toDouble(T t) {
        return stream.toDouble(t);
    }

    @Override
    public T fromDouble(double d) {
        return stream.fromDouble(d);
    }

    @Override
    public T get(double x, double z) {
        meter.lookup();
        try {
            return cache.get((int) x, (int) z);
        } catch (ProvisionalSampling.Unmemoizable provisional) {
            return provisional.value();
        }
    }

    @Override
    public T get(double x, double y, double z) {
        return stream.get(x, y, z);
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
                target[index] = get(originX + (index & 15), originZ + (index >> 4));
            }
        }
    }
}
