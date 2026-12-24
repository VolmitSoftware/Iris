/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

package art.arcane.iris.modded.command;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.world.GenerationStall;
import art.arcane.volmlib.nativelib.terrain.NativePregenRuntime;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/** Chunks that are generated while the server keeps ticking, and stay loaded until the area is closed. */
final class ModdedLoadedArea implements AutoCloseable {
    private final NativePregenRuntime runtime;
    private final Engine engine;
    private final LongSupplier nanos;
    private final AtomicLong arrived = new AtomicLong();
    private final Map<Long, CompletableFuture<Void>> chunks = new ConcurrentHashMap<>();

    private ModdedLoadedArea(NativePregenRuntime runtime, Engine engine, LongSupplier nanos) {
        this.runtime = runtime;
        this.engine = engine;
        this.nanos = nanos;
    }

    /**
     * Done once every chunk up to {@code radius} chunks away is loaded. Fails when one can not be, or when generation
     * stands still before all have arrived, and then holds none.
     *
     * @param engine generates the world; may be null
     */
    static CompletableFuture<ModdedLoadedArea> load(NativePregenRuntime runtime, int chunkX, int chunkZ, int radius, Engine engine) {
        return load(runtime, chunkX, chunkZ, radius, engine, System::nanoTime);
    }

    static CompletableFuture<ModdedLoadedArea> load(NativePregenRuntime runtime, int chunkX, int chunkZ, int radius, Engine engine,
                                                    LongSupplier nanos) {
        ModdedLoadedArea area = new ModdedLoadedArea(runtime, engine, nanos);
        List<CompletableFuture<?>> loading = new ArrayList<>();
        for (int x = chunkX - radius; x <= chunkX + radius; x++) {
            for (int z = chunkZ - radius; z <= chunkZ + radius; z++) {
                loading.add(area.request(x, z));
            }
        }
        CompletableFuture<Void> all = CompletableFuture.allOf(loading.toArray(CompletableFuture<?>[]::new));
        return area.watch(all).handle((ignored, failure) -> {
            if (failure != null) {
                area.close();
                throw new IllegalStateException("Could not load the chunks around " + chunkX + ", " + chunkZ, failure);
            }
            return area;
        });
    }

    /**
     * Loads a chunk and holds it with the others; done at once when the area holds it already. Fails when generation
     * stands still before it has arrived.
     */
    CompletableFuture<Void> include(int chunkX, int chunkZ) {
        return watch(request(chunkX, chunkZ));
    }

    private CompletableFuture<Void> request(int chunkX, int chunkZ) {
        // A stopped server runs what it is given on the calling thread, which must not touch the world.
        if (!runtime.isRunning()) {
            return CompletableFuture.failedFuture(new IllegalStateException("The server is stopping"));
        }
        return chunks.computeIfAbsent((long) chunkX << 32 | chunkZ & 0xFFFFFFFFL, ignored -> runtime.loadChunk(chunkX, chunkZ).thenAccept(load -> {
            if (!load.successful()) {
                throw new IllegalStateException("Chunk " + chunkX + ", " + chunkZ + ": " + load.error());
            }
            arrived.incrementAndGet();
        }));
    }

    private CompletableFuture<Void> watch(CompletableFuture<Void> loading) {
        return loading.isDone() ? loading : new GenerationStall(arrived::get, () -> engine, nanos).watch(loading);
    }

    @Override
    public void close() {
        if (!runtime.isRunning()) {
            return;
        }
        chunks.keySet().forEach(chunk -> runtime.releaseChunk((int) (chunk >> 32), chunk.intValue()));
    }
}
