package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import it.unimi.dsi.fastutil.ints.Int2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;

/** Raises rock out of the middle of a lake and lets crust drift on it, thickest along the shore. */
final class LavaIslands {
    private static final int AREA_PER_ISLAND = 330;
    private static final int MOST = 5;
    private static final int DEEPEST = 12;
    private static final int TRIES = 60;
    private static final long SALT_SPOT = 0x4c49534cL;
    private static final long SALT_SHAPE = 0x4c4953485045L;
    private static final long SALT_CRUST = 0x4c43525553L;

    private final DeepCaves caves;
    private final long seed;
    private final int level;
    private final IntArrayList surface = new IntArrayList();
    /** How far a surface block lies from the shore. */
    private final Int2IntLinkedOpenHashMap offshore = new Int2IntLinkedOpenHashMap();

    LavaIslands(DeepCaves caves, long seed, IntArrayList lake, int level) {
        this.caves = caves;
        this.seed = seed;
        this.level = level;
        for (int index : lake) {
            if (caves.y(index) == level) {
                surface.add(index);
            }
        }
        measure();
    }

    private void measure() {
        IntArrayList queue = new IntArrayList();
        for (int index : surface) {
            for (int side = 0; side < 4; side++) {
                if (caves.at(index + caves.side(side)) != DeepCaves.SOURCE) {
                    offshore.put(index, 1);
                    queue.add(index);
                    break;
                }
            }
        }
        for (int next = 0; next < queue.size(); next++) {
            int index = queue.getInt(next);
            for (int side = 0; side < 4; side++) {
                int beside = index + caves.side(side);
                if (caves.at(beside) == DeepCaves.SOURCE && !offshore.containsKey(beside)) {
                    offshore.put(beside, offshore.get(index) + 1);
                    queue.add(beside);
                }
            }
        }
    }

    void raise() {
        int count = Math.min(MOST, surface.size() / AREA_PER_ISLAND);
        for (int trial = 0; trial < TRIES && count > 0; trial++) {
            long roll = CellHash.mix(seed, SALT_SPOT, trial, level);
            int index = surface.getInt((int) (CellHash.unit(roll) * surface.size()));
            int room = offshore.get(index);
            if (room >= 5 && caves.at(index) == DeepCaves.SOURCE) {
                double size = CellHash.unit(CellHash.mix(roll, SALT_SHAPE, 0, 0));
                raise(index, Math.min(1.6D + 3.4D * size, room - 2.5D));
                count--;
            }
        }
    }

    private void raise(int center, double radius) {
        int reach = (int) Math.ceil(radius * 1.6D);
        for (int offsetZ = -reach; offsetZ <= reach; offsetZ++) {
            for (int offsetX = -reach; offsetX <= reach; offsetX++) {
                int index = center + offsetZ * caves.span + offsetX;
                if (caves.at(index) != DeepCaves.SOURCE || caves.flowing(index + caves.layer) || offshore.get(index) < 2) {
                    continue;
                }
                double shape = CaveNoise.at(seed ^ SALT_SHAPE, blockX(index), blockZ(index), 4.5D);
                double inside = 1D - Math.hypot(offsetX, offsetZ) / (radius * (1D + 0.55D * shape));
                if (inside > 0D) {
                    build(index, inside > 0.45D ? 1 : 0);
                }
            }
        }
    }

    /** A column from the lake bed up, so that no island floats. */
    private void build(int index, int above) {
        int bed = index;
        while (caves.at(bed) == DeepCaves.SOURCE && index - bed <= DEEPEST * caves.layer) {
            bed -= caves.layer;
        }
        if (!caves.solid(bed)) {
            return;
        }
        int top = above > 0 && caves.open(index + caves.layer) && caves.open(index + 3 * caves.layer) ? index + caves.layer : index;
        for (int block = bed + caves.layer; block <= top; block += caves.layer) {
            caves.set(block, DeepCaves.BLOCK);
        }
    }

    /** @param cover share of the lake under crust */
    void crust(double cover) {
        double shore = CaveNoise.threshold(Math.min(1D, 1.9D * cover));
        double middle = CaveNoise.threshold(0.45D * cover);
        for (int index : surface) {
            if (caves.at(index) != DeepCaves.SOURCE || caves.flowing(index + caves.layer) || besideFall(index)) {
                continue;
            }
            double drift = CaveNoise.at(seed ^ SALT_CRUST, blockX(index), blockZ(index), 5.5D);
            if (drift < (offshore.get(index) <= 3 ? shore : middle)) {
                caves.set(index, DeepCaves.CRUST);
            }
        }
    }

    private boolean besideFall(int index) {
        for (int side = 0; side < 4; side++) {
            if (caves.flowing(index + caves.side(side) + caves.layer)) {
                return true;
            }
        }
        return false;
    }

    private int blockX(int index) {
        return caves.minX + caves.x(index);
    }

    private int blockZ(int index) {
        return caves.minZ + caves.z(index);
    }
}
