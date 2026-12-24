package art.arcane.iris.world.pregen;

import art.arcane.volmlib.nativelib.terrain.NativeChunkRequest;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** The chunks a pregen waits for. A request that leaves this map lets go of its chunk. */
public final class PregenInFlightRequests {
    private final ConcurrentHashMap<Long, Request> requests = new ConcurrentHashMap<>();

    public static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    public static int chunkX(long key) {
        return (int) (key >> 32);
    }

    public static int chunkZ(long key) {
        return (int) key;
    }

    public boolean add(long key, PregenListener listener) {
        return requests.putIfAbsent(key, new Request(listener)) == null;
    }

    /** Closes the chunk at once when its request has already left. */
    public void hold(long key, NativeChunkRequest chunk) {
        Request request = requests.get(key);
        if (request == null) {
            chunk.close();
        } else {
            request.hold(chunk);
        }
    }

    public PregenListener settle(long key) {
        Request request = requests.remove(key);
        return request == null ? null : request.release();
    }

    public Map<Long, PregenListener> drain() {
        HashMap<Long, PregenListener> drained = new HashMap<>();
        Iterator<Map.Entry<Long, Request>> iterator = requests.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Long, Request> entry = iterator.next();
            if (requests.remove(entry.getKey(), entry.getValue())) {
                drained.put(entry.getKey(), entry.getValue().release());
            }
        }
        return drained;
    }

    public int size() {
        return requests.size();
    }

    private static final class Request {
        private final PregenListener listener;
        private NativeChunkRequest chunk;
        private boolean released;

        private Request(PregenListener listener) {
            this.listener = Objects.requireNonNull(listener, "listener");
        }

        private synchronized void hold(NativeChunkRequest requested) {
            if (released) {
                requested.close();
            } else {
                chunk = requested;
            }
        }

        private synchronized PregenListener release() {
            released = true;
            if (chunk != null) {
                chunk.close();
            }
            return listener;
        }
    }
}
