package art.arcane.iris.world.history;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** Keeps the ground of a chunk for as long as a coming turn can look at it, so each one is made once in a pass. */
final class RegenerationSurroundings<B, G> implements RegenerationPass.Surroundings<G> {
    /** The features of a neighbour look at the chunk behind it, and the biomes of that one mix with those beside it. */
    private static final int REACH = 3;

    private final Map<RegenerationPosition, G> grounds = new HashMap<>();
    private final Set<RegenerationPosition> remaining;
    private final Maker<B, G> maker;
    private RegenerationPosition replaced;
    private B replacement;

    interface Maker<B, G> {
        G ground(int x, int z, Supplier<B> terrain);

        B terrain(int x, int z);

        void within(int x, int z, Runnable work);
    }

    RegenerationSurroundings(Collection<RegenerationPosition> area, Maker<B, G> maker) {
        this.remaining = new HashSet<>(area);
        this.maker = maker;
    }

    /** Names the chunk that is replaced now. Its terrain is there already. */
    void replace(int x, int z, B terrain) {
        replaced = new RegenerationPosition(x, z);
        replacement = terrain;
    }

    /** Ends the turn of a chunk and drops what no other turn can reach. */
    void leave(int x, int z) {
        remaining.remove(new RegenerationPosition(x, z));
        replaced = null;
        replacement = null;
        for (int offsetX = -REACH; offsetX <= REACH; offsetX++) {
            for (int offsetZ = -REACH; offsetZ <= REACH; offsetZ++) {
                if (!isNeeded(x + offsetX, z + offsetZ)) {
                    grounds.remove(new RegenerationPosition(x + offsetX, z + offsetZ));
                }
            }
        }
    }

    private boolean isNeeded(int x, int z) {
        for (int offsetX = -REACH; offsetX <= REACH; offsetX++) {
            for (int offsetZ = -REACH; offsetZ <= REACH; offsetZ++) {
                if (remaining.contains(new RegenerationPosition(x + offsetX, z + offsetZ))) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public G at(int x, int z) {
        return grounds.computeIfAbsent(new RegenerationPosition(x, z), position -> maker.ground(x, z, () -> terrain(position)));
    }

    private B terrain(RegenerationPosition position) {
        return position.equals(replaced) ? replacement : maker.terrain(position.x(), position.z());
    }

    @Override
    public void within(int x, int z, Runnable work) {
        maker.within(x, z, work);
    }
}
