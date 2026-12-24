package art.arcane.iris.generation.procedural.part;

import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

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
    Map<Long, Integer> blocks(PartCanvas canvas) {
        if (joinedTo.size() == 1) {
            return Map.of();
        }
        int[] lowest = new int[joinedTo.size()];
        Arrays.fill(lowest, Integer.MAX_VALUE);
        canvas.cells().forEach((key, cell) -> lowest[cell.stand()] = Math.min(lowest[cell.stand()], PartCanvas.y(key)));
        for (int stand = lowest.length - 1; stand > 0; stand--) {
            if (lowest[stand] > LOWEST_LAYERS) {
                join(stand, hosts.getInt(stand));
            }
        }
        Map<Long, Integer> blocks = new HashMap<>();
        canvas.cells().forEach((key, cell) -> {
            int stand = root(cell.stand());
            if (stand != 0) {
                blocks.put(key, stand);
            }
        });
        return blocks;
    }
}
