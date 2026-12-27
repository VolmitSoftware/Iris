package art.arcane.iris.generation.procedural.part;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntMaps;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;

import java.util.Arrays;

/** The copies of a cluster that stand on the ground side by side, each of which a slope may raise or lower alone. */
final class CanvasStands {
    /** The highest layer a copy may begin in to count as standing on the ground. */
    private static final int LOWEST_LAYERS = 1;

    private final IntArrayList joinedTo = new IntArrayList(new int[]{0});
    private final IntArrayList hosts = new IntArrayList(new int[]{0});
    private int current;

    int current() {
        return current;
    }

    /** What is placed from now on belongs to a new copy, which grows on what {@code host} is. */
    void begin(int host) {
        current = joinedTo.size();
        joinedTo.add(current);
        hosts.add(host);
    }

    void resume(int stand) {
        current = stand;
    }

    /** Copies that share a position are one from then on. */
    void join(int one, int other) {
        int first = root(one);
        int second = root(other);
        joinedTo.set(Math.max(first, second), Math.min(first, second));
    }

    private int root(int stand) {
        int root = stand;
        while (joinedTo.getInt(root) != root) {
            root = joinedTo.getInt(root);
        }
        return root;
    }

    /** The copy every block is part of, without those of the object itself. */
    Long2IntMap blocks(PartCanvas canvas) {
        if (joinedTo.size() == 1) {
            return Long2IntMaps.EMPTY_MAP;
        }
        int[] lowest = new int[joinedTo.size()];
        Arrays.fill(lowest, Integer.MAX_VALUE);
        for (Long2ObjectMap.Entry<PartCanvas.Cell> block : canvas.cells().long2ObjectEntrySet()) {
            int stand = block.getValue().stand();
            lowest[stand] = Math.min(lowest[stand], PartCanvas.y(block.getLongKey()));
        }
        for (int stand = lowest.length - 1; stand > 0; stand--) {
            if (lowest[stand] > LOWEST_LAYERS) {
                join(stand, hosts.getInt(stand));
            }
        }
        Long2IntOpenHashMap blocks = new Long2IntOpenHashMap();
        for (Long2ObjectMap.Entry<PartCanvas.Cell> block : canvas.cells().long2ObjectEntrySet()) {
            int stand = root(block.getValue().stand());
            if (stand != 0) {
                blocks.put(block.getLongKey(), stand);
            }
        }
        return blocks;
    }
}
