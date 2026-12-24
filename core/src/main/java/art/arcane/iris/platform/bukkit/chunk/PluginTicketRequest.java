package art.arcane.iris.platform.bukkit.chunk;

import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.world.task.J;
import art.arcane.volmlib.nativelib.terrain.NativeChunkRequest;
import org.bukkit.Chunk;
import org.bukkit.World;

import java.util.concurrent.CompletableFuture;

/** Holds a chunk with a plugin ticket, for servers without {@link NativeChunkRequest} support. */
final class PluginTicketRequest implements NativeChunkRequest {
    private final World world;
    private final TicketHolder tickets;
    private final int chunkX;
    private final int chunkZ;
    private final CompletableFuture<Chunk> chunk;
    private boolean closed;
    private boolean held;

    PluginTicketRequest(World world, TicketHolder tickets, int chunkX, int chunkZ) {
        this.world = world;
        this.tickets = tickets;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        // A ticket for a chunk that is not loaded yet would load it at once and hold up the server.
        chunk = BukkitPlatform.chunkAtAsync(world, chunkX, chunkZ, true).thenApply(this::hold);
    }

    private synchronized Chunk hold(Chunk loaded) {
        if (!closed && loaded != null) {
            tickets.addTicket(chunkX, chunkZ);
            held = true;
        }
        return loaded;
    }

    @Override
    public CompletableFuture<Chunk> chunk() {
        return chunk;
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (held) {
            J.runRegion(world, chunkX, chunkZ, () -> tickets.removeTicket(chunkX, chunkZ));
        }
    }
}
