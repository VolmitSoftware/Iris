package art.arcane.iris.platform.bukkit.chunk;

import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.volmlib.nativelib.terrain.NativeChunkRequest;
import art.arcane.volmlib.nativelib.terrain.NativeSavedChunkRequest;
import art.arcane.volmlib.util.collection.KMap;
import lombok.NonNull;
import org.bukkit.Chunk;
import org.bukkit.World;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public class TicketHolder {
    private final World world;
    private final KMap<Long, Long> tickets = new KMap<>();
    private final Set<NativeChunkRequest> requests = ConcurrentHashMap.newKeySet();

    public TicketHolder(@NonNull World world) {
        this.world = world;
    }

    /** Loads a chunk and holds it until the request is closed. */
    public NativeChunkRequest request(int x, int z) {
        INMSBinding binding = INMS.get();
        return binding.holdsRequestedChunks() ? new OpenRequest(binding.requestChunk(world, x, z)) : new PluginTicketRequest(world, this, x, z);
    }

    /** Loads a finished chunk and holds it until the request is closed. Never makes one. */
    public NativeSavedChunkRequest requestSaved(int x, int z) {
        return new OpenSavedRequest(INMS.get().requestSavedChunk(world, x, z));
    }

    public void addTicket(int x, int z) {
        tickets.compute(Cache.key(x, z), ($, ref) -> {
            if (ref == null) {
                world.addPluginChunkTicket(x, z, BukkitPlatform.plugin());
                return 1L;
            }
            return ++ref;
        });
    }

    public boolean removeTicket(int x, int z) {
        return tickets.compute(Cache.key(x, z), ($, ref) -> {
            if (ref == null) return null;
            if (--ref <= 0) {
                world.removePluginChunkTicket(x, z, BukkitPlatform.plugin());
                return null;
            }
            return ref;
        }) == null;
    }

    public void releaseAll() {
        requests.forEach(NativeChunkRequest::close);
        tickets.forEach((key, refs) -> {
            int x = Cache.keyX(key);
            int z = Cache.keyZ(key);
            try {
                world.removePluginChunkTicket(x, z, BukkitPlatform.plugin());
            } catch (Throwable ignored) {
            }
        });
        tickets.clear();
    }

    /** The server forgets plugin tickets when the plugin ends, but not these. */
    private class OpenRequest implements NativeChunkRequest {
        private final NativeChunkRequest request;

        private OpenRequest(NativeChunkRequest request) {
            this.request = request;
            requests.add(this);
        }

        @Override
        public CompletableFuture<Chunk> chunk() {
            return request.chunk();
        }

        @Override
        public void close() {
            requests.remove(this);
            request.close();
        }
    }

    private final class OpenSavedRequest extends OpenRequest implements NativeSavedChunkRequest {
        private final NativeSavedChunkRequest request;

        private OpenSavedRequest(NativeSavedChunkRequest request) {
            super(request);
            this.request = request;
        }

        @Override
        public CompletableFuture<?> light() {
            return request.light();
        }
    }
}
