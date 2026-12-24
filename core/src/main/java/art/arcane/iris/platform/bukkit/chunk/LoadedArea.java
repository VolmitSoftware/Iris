package art.arcane.iris.platform.bukkit.chunk;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.world.GenerationStall;
import art.arcane.volmlib.nativelib.terrain.NativeChunkRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Chunks that are generated while the server keeps ticking, and stay loaded until the area is closed. */
public final class LoadedArea implements AutoCloseable {
    private final Requests requests;
    private final Supplier<Engine> engine;
    private final LongSupplier nanos;
    private final AtomicLong arrived = new AtomicLong();
    private final Map<Long, Held> chunks = new ConcurrentHashMap<>();

    private LoadedArea(Requests requests, Supplier<Engine> engine, LongSupplier nanos) {
        this.requests = requests;
        this.engine = engine;
        this.nanos = nanos;
    }

    /**
     * Done once every chunk up to {@code radius} chunks away is loaded. Fails when one can not be, or when generation
     * stands still before all have arrived, and then holds none.
     *
     * @param engine generates the world; may give null
     */
    public static CompletableFuture<LoadedArea> load(TicketHolder tickets, int chunkX, int chunkZ, int radius, Supplier<Engine> engine) {
        return load(tickets::request, chunkX, chunkZ, radius, engine, System::nanoTime);
    }

    static CompletableFuture<LoadedArea> load(Requests requests, int chunkX, int chunkZ, int radius, Supplier<Engine> engine,
                                              LongSupplier nanos) {
        LoadedArea area = new LoadedArea(requests, engine, nanos);
        List<CompletableFuture<?>> loading = new ArrayList<>();
        try {
            for (int x = chunkX - radius; x <= chunkX + radius; x++) {
                for (int z = chunkZ - radius; z <= chunkZ + radius; z++) {
                    loading.add(area.request(x, z));
                }
            }
        } catch (RuntimeException failure) {
            // Spigot loads the chunk inside the request, so a broken one fails here.
            loading.add(CompletableFuture.failedFuture(failure));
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
    public CompletableFuture<Void> include(int chunkX, int chunkZ) {
        return watch(request(chunkX, chunkZ));
    }

    /** Whether the chunk is loaded and stays so until the area is closed. */
    public boolean holds(int chunkX, int chunkZ) {
        Held chunk = chunks.get(key(chunkX, chunkZ));
        return chunk != null && chunk.loaded().isDone() && !chunk.loaded().isCompletedExceptionally();
    }

    private CompletableFuture<Void> request(int chunkX, int chunkZ) {
        return chunks.computeIfAbsent(key(chunkX, chunkZ), ignored -> {
            NativeChunkRequest request = requests.request(chunkX, chunkZ);
            return new Held(request, request.chunk().thenAccept(chunk -> {
                if (chunk == null) {
                    throw new IllegalStateException("The server gave up on chunk " + chunkX + ", " + chunkZ);
                }
                arrived.incrementAndGet();
            }));
        }).loaded();
    }

    private CompletableFuture<Void> watch(CompletableFuture<Void> loading) {
        return loading.isDone() ? loading : new GenerationStall(arrived::get, engine, nanos).watch(loading);
    }

    @Override
    public void close() {
        chunks.values().forEach(chunk -> chunk.request().close());
    }

    private static long key(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | chunkZ & 0xFFFFFFFFL;
    }

    interface Requests {
        NativeChunkRequest request(int chunkX, int chunkZ);
    }

    private record Held(NativeChunkRequest request, CompletableFuture<Void> loaded) {
    }
}
