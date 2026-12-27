package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongHeapPriorityQueue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Leads streams of lava over the cave floor down into a lake. The floor is searched upwards from the shore, lowest ground
 * first, so every spot knows the way lava would take from it, the dips it has to fill and the ledges it drops from.
 */
final class LavaRuns {
    private static final int NOWHERE = -1;
    private static final int HIGHEST_LEDGE = 20;
    private static final int DEEPEST_DIP = 6;
    private static final int LARGEST_POND = 420;
    private static final int LONGEST = 90;
    private static final int SHORTEST = 9;
    private static final int LEAST_RISE = 2;
    private static final int APART = 22;
    private static final int TRIES = 24;
    private static final double WANDER = 6D;
    private static final long SALT_WANDER = 0x4c57414e444552L;
    private static final long SALT_WIDTH = 0x4c5749445448L;
    private static final long SALT_HEAD = 0x4c48454144L;

    private record Head(int index, double worth) {
    }

    private final DeepCaves caves;
    private final LavaWorks works;
    private final long seed;
    private final int level;
    private final Int2IntOpenHashMap heads = new Int2IntOpenHashMap();
    private final Int2IntOpenHashMap next = new Int2IntOpenHashMap();
    private final Int2IntOpenHashMap steps = new Int2IntOpenHashMap();
    private final LongHeapPriorityQueue waiting = new LongHeapPriorityQueue();

    /** @param level height of the lake surface */
    LavaRuns(DeepCaves caves, LavaWorks works, long seed, int level) {
        this.caves = caves;
        this.works = works;
        this.seed = seed;
        this.level = level;
        heads.defaultReturnValue(Integer.MAX_VALUE);
        next.defaultReturnValue(NOWHERE);
    }

    /** Adds up to {@code count} streams and returns the block above the start of each. */
    IntArrayList add(IntArrayList lake, int count) {
        IntArrayList starts = new IntArrayList();
        if (count <= 0) {
            return starts;
        }
        search(lake);
        List<Head> found = sources();
        for (int tried = 0; tried < Math.min(TRIES, found.size()) && starts.size() < count; tried++) {
            int source = found.get(tried).index();
            if (apart(source, starts)) {
                int saved = caves.saved();
                if (lay(source)) {
                    starts.add(source);
                } else {
                    caves.restore(saved);
                }
            }
        }
        return starts;
    }

    private void search(IntArrayList lake) {
        for (int index : lake) {
            if (caves.y(index) == level && caves.open(index + caves.layer)) {
                offer(index + caves.layer, level + 1, NOWHERE, 0);
            }
        }
        IntOpenHashSet settled = new IntOpenHashSet();
        while (!waiting.isEmpty()) {
            int index = (int) waiting.dequeueLong();
            if (settled.add(index) && steps.get(index) < LONGEST) {
                climb(index);
            }
        }
    }

    private void climb(int index) {
        int head = heads.get(index);
        int walked = steps.get(index) + 1;
        int surface = index + (head - caves.y(index)) * caves.layer;
        for (int side = 0; side < 4; side++) {
            int beside = surface + caves.side(side);
            int here = surface;
            for (int rise = 0; rise <= HIGHEST_LEDGE && head + rise < caves.height - 2 && caves.open(here); rise++) {
                if (caves.floor(beside)) {
                    offer(beside, head + rise, index, walked);
                }
                here += caves.layer;
                beside += caves.layer;
            }
            int bottom = surface + caves.side(side);
            int depth = 0;
            while (caves.open(bottom) && caves.open(bottom - caves.layer) && depth < DEEPEST_DIP) {
                bottom -= caves.layer;
                depth++;
            }
            if (depth > 0 && caves.open(surface) && caves.floor(bottom)) {
                offer(bottom, head, index, walked);
            }
        }
    }

    private void offer(int index, int head, int from, int walked) {
        if (heads.get(index) <= head) {
            return;
        }
        heads.put(index, head);
        next.put(index, from);
        steps.put(index, walked);
        int wander = (int) Math.clamp(128D + 90D * CaveNoise.at(seed ^ SALT_WANDER, blockX(index), blockZ(index), WANDER), 0D, 255D);
        waiting.enqueue(((long) head << 8 | wander) << 32 | index);
    }

    /** Floor that lava could well up from, best first: high above the lake, a walk away from it and under a wall. */
    private List<Head> sources() {
        List<Head> found = new ArrayList<>();
        for (IntIterator iterator = heads.keySet().iterator(); iterator.hasNext(); ) {
            int index = iterator.nextInt();
            int rise = caves.y(index) - level - 1;
            int walked = steps.get(index);
            if (heads.get(index) != caves.y(index) || walked < SHORTEST || rise < LEAST_RISE || !underWall(index)) {
                continue;
            }
            double luck = CellHash.unit(CellHash.mix(seed ^ caves.y(index), SALT_HEAD, blockX(index), blockZ(index)));
            found.add(new Head(index, Math.min(rise, 16) + 0.45D * Math.min(walked, 50) + 9D * luck));
        }
        found.sort(Comparator.comparingDouble(Head::worth).reversed().thenComparingInt(Head::index));
        return found;
    }

    private boolean underWall(int index) {
        for (int side = 0; side < 4; side++) {
            int wall = index + caves.side(side);
            if (caves.solid(wall) && caves.solid(wall + caves.layer) && caves.solid(wall + 2 * caves.layer)) {
                return true;
            }
        }
        return false;
    }

    private boolean apart(int index, IntArrayList others) {
        for (int other : others) {
            if (Math.hypot(caves.x(index) - caves.x(other), caves.z(index) - caves.z(other)) < APART) {
                return false;
            }
        }
        return true;
    }

    private boolean lay(int source) {
        int saved = caves.saved();
        IntArrayList way = new IntArrayList();
        for (int at = source; at != NOWHERE; at = next.get(at)) {
            way.add(at);
        }
        for (int step = 0; step < way.size() - 1; step++) {
            int at = way.getInt(step);
            int head = heads.get(at);
            int channel = at + (head - 1 - caves.y(at)) * caves.layer;
            if (!(caves.y(at) == head ? works.dig(channel) : works.pond(channel, LARGEST_POND))) {
                return false;
            }
        }
        for (int step = 0; step < way.size() - 1; step++) {
            int from = heads.get(way.getInt(step));
            int down = way.getInt(step + 1);
            int to = heads.get(down);
            if (to < from && !works.pour(down + (from - 1 - caves.y(down)) * caves.layer)) {
                return false;
            }
            if (caves.y(way.getInt(step)) == from) {
                widen(way.getInt(step), step);
            }
            if (from - to >= 3 && caves.y(down) == to) {
                widen(down, 0);
            }
        }
        return works.contain(saved);
    }

    /** Takes in the floor beside a stream where it is as low as the stream. */
    private void widen(int index, int walked) {
        double room = 0.15D + 0.35D * CaveNoise.at(seed ^ SALT_WIDTH, blockX(index), blockZ(index), 7D) + Math.min(0.3D, walked * 0.01D);
        for (int side = 0; side < 4; side++) {
            int beside = index + caves.side(side);
            if (caves.floor(beside) && contained(beside - caves.layer)
                    && CellHash.unit(CellHash.mix(seed, SALT_WIDTH, blockX(beside), blockZ(beside))) < room) {
                works.dig(beside - caves.layer);
            }
        }
    }

    private boolean contained(int index) {
        for (int side = 0; side < 4; side++) {
            int beside = index + caves.side(side);
            if (!caves.solid(beside) && caves.at(beside) != DeepCaves.SOURCE) {
                return false;
            }
        }
        return caves.solid(index - caves.layer);
    }

    private int blockX(int index) {
        return caves.minX + caves.x(index);
    }

    private int blockZ(int index) {
        return caves.minZ + caves.z(index);
    }
}
