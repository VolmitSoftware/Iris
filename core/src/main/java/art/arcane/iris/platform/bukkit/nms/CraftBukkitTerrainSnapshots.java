package art.arcane.iris.platform.bukkit.nms;

import art.arcane.iris.world.task.J;
import art.arcane.volmlib.nativelib.terrain.NativeTerrainSnapshots;
import art.arcane.volmlib.nativelib.terrain.SnapshotPolicy;
import org.bukkit.World;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** On CraftBukkit, checkpoint the world on its tick thread before reading its region files. */
final class CraftBukkitTerrainSnapshots implements NativeTerrainSnapshots {
    @Override
    public CompletableFuture<Void> flush(World world, SnapshotPolicy<?> policy) {
        return J.sfut(() -> world.save());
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
