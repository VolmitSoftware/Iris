package art.arcane.iris.platform.bukkit.chunk;

import art.arcane.volmlib.nativelib.terrain.NativeChunkRequest;

/** Holds the chunk a scan stands in, one at a time. */
public final class HeldChunk implements AutoCloseable {
    private final TicketHolder tickets;
    private NativeChunkRequest request;
    private int chunkX;
    private int chunkZ;

    public HeldChunk(TicketHolder tickets) {
        this.tickets = tickets;
    }

    public void moveTo(int x, int z) {
        if (request != null && x == chunkX && z == chunkZ) {
            return;
        }
        NativeChunkRequest next = tickets.request(x, z);
        close();
        request = next;
        chunkX = x;
        chunkZ = z;
    }

    @Override
    public void close() {
        if (request != null) {
            request.close();
            request = null;
        }
    }
}
