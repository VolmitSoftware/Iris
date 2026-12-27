package art.arcane.iris.world.history;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;

/** Holds the chunks around the current turn and lets the others go, so only a few are loaded at a time. */
final class RegenerationHold implements AutoCloseable {
    /** A piece of a neighbour can reach in, and looks one chunk further itself. */
    private static final int REACH = 2;
    /** Light goes into the next chunk and no further. */
    private static final int LIGHT_REACH = 1;
    private static final long TIMEOUT_SECONDS = 60;

    private final Loader loader;
    private final Map<RegenerationPosition, RegenerationPass.Held> held = new HashMap<>();
    private final Map<RegenerationPosition, Future<?>> light = new HashMap<>();

    interface Loader {
        RegenerationPass.Held hold(int x, int z);
    }

    RegenerationHold(Loader loader) {
        this.loader = loader;
    }

    /** Gives false for a chunk that was never finished. */
    boolean moveTo(int x, int z) throws Exception {
        letGo(x, z);
        if (!await(hold(x, z).loaded())) {
            return false;
        }
        List<RegenerationPass.Held> around = new ArrayList<>();
        for (int offsetX = -REACH; offsetX <= REACH; offsetX++) {
            for (int offsetZ = -REACH; offsetZ <= REACH; offsetZ++) {
                around.add(hold(x + offsetX, z + offsetZ));
            }
        }
        for (RegenerationPass.Held near : around) {
            await(near.loaded());
        }
        return true;
    }

    /** Call after a chunk was written. It and those beside it then stay until their light is right. */
    void written(int x, int z) {
        light.put(new RegenerationPosition(x, z), hold(x, z).light());
    }

    private RegenerationPass.Held hold(int x, int z) {
        return held.computeIfAbsent(new RegenerationPosition(x, z), position -> loader.hold(x, z));
    }

    private void letGo(int x, int z) throws Exception {
        Iterator<Map.Entry<RegenerationPosition, RegenerationPass.Held>> chunks = held.entrySet().iterator();
        while (chunks.hasNext()) {
            Map.Entry<RegenerationPosition, RegenerationPass.Held> chunk = chunks.next();
            RegenerationPosition position = chunk.getKey();
            if (!position.isWithin(REACH, x, z)) {
                awaitLight(position.x(), position.z());
                chunk.getValue().close();
                chunks.remove();
            }
        }
        light.values().removeIf(Future::isDone);
    }

    private void awaitLight(int x, int z) throws Exception {
        for (Map.Entry<RegenerationPosition, Future<?>> written : light.entrySet()) {
            if (written.getKey().isWithin(LIGHT_REACH, x, z)) {
                await(written.getValue());
            }
        }
    }

    private static <T> T await(Future<T> pending) throws Exception {
        return pending.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    @Override
    public void close() throws Exception {
        try {
            for (Future<?> written : light.values()) {
                await(written);
            }
        } finally {
            held.values().forEach(RegenerationPass.Held::close);
            held.clear();
        }
    }
}
