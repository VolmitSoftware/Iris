package art.arcane.iris.platform.bukkit.nms;

import art.arcane.iris.world.task.J;
import art.arcane.volmlib.nativelib.terrain.NativeTerrainSnapshots;
import art.arcane.volmlib.nativelib.terrain.SnapshotPolicy;
import org.bukkit.World;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

/** On CraftBukkit, checkpoint the world on its tick thread before reading its region files. */
final class CraftBukkitTerrainSnapshots implements NativeTerrainSnapshots {
    private final Consumer<World> chunkFlush;

    CraftBukkitTerrainSnapshots(Consumer<World> chunkFlush) {
        this.chunkFlush = chunkFlush;
    }

    @Override
    public CompletableFuture<Void> flush(World world, SnapshotPolicy<?> policy) {
        // The save only queues the chunks. The region files are complete once the queue is written.
        return J.sfut(() -> world.save()).thenRunAsync(() -> chunkFlush.accept(world));
    }

    @Override
    public <T> CompletableFuture<T> capture(CaptureRequest request, SnapshotPolicy<T> policy) {
        var target = new SnapshotPolicy.CaptureTarget(request.world().getWorldFolder().toPath(),
                request.chunkX(), request.chunkZ(), request.minimumY(), request.height());
        return CompletableFuture.supplyAsync(() -> {
            try {
                return policy.readPersisted(target);
            } catch (IOException failure) {
                throw new CompletionException(failure);
            }
        });
    }
}
