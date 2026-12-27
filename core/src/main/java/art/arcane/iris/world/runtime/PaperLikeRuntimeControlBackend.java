package art.arcane.iris.world.runtime;

import art.arcane.iris.world.lifecycle.CapabilitySnapshot;
import art.arcane.iris.spi.IrisLogging;
import io.papermc.lib.PaperLib;
import org.bukkit.Chunk;
import org.bukkit.World;

import java.util.concurrent.CompletableFuture;

final class PaperLikeRuntimeControlBackend implements WorldRuntimeControlBackend {
    private final CapabilitySnapshot capabilities;

    PaperLikeRuntimeControlBackend(CapabilitySnapshot capabilities) {
        this.capabilities = capabilities;
    }

    public String backendName() {
        return "paper_like_runtime";
    }

    public String describeCapabilities() {
        String chunkAsync = capabilities.chunkAtAsyncMethod() != null ? "world#getChunkAtAsync" : "paperlib";
        return "chunkAsync=" + chunkAsync + ", teleport=entity_scheduler";
    }

    @Override
    public CompletableFuture<Chunk> requestChunkAsync(World world, int chunkX, int chunkZ, boolean generate) {
        if (world == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("World is null."));
        }

        if (capabilities.chunkAtAsyncMethod() != null) {
            try {
                Object result = capabilities.chunkAtAsyncMethod().invoke(world, chunkX, chunkZ, generate);
                if (result instanceof CompletableFuture<?>) {
                    @SuppressWarnings("unchecked")
                    CompletableFuture<Chunk> future = (CompletableFuture<Chunk>) result;
                    return future;
                }
            } catch (Throwable e) {
                return CompletableFuture.failedFuture(e);
            }
        }

        CompletableFuture<Chunk> future = PaperLib.getChunkAtAsync(world, chunkX, chunkZ, generate);
        if (future == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("PaperLib did not return a chunk future."));
        }

        return future;
    }

}
