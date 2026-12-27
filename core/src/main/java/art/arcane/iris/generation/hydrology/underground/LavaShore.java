package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.ints.Int2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;

/** Picks the rock that the lava has baked: patches on the floor and walls around it that thin out into the cave. */
final class LavaShore {
    private static final int FURTHEST = 8;
    private static final double PATCH = 4.2D;
    private static final long SALT_REACH = 0x4c5245414348L;
    private static final long SALT_PATCH = 0x4c5041544348L;
    private static final long SALT_HOT = 0x4c484f54L;

    private final DeepCaves caves;
    private final HydrologySettings.LavaCaves config;
    private final CaveBlocks blocks;
    private final long seed;

    LavaShore(DeepCaves caves, HydrologySettings.LavaCaves config, CaveBlocks blocks, long seed) {
        this.caves = caves;
        this.config = config;
        this.blocks = blocks;
        this.seed = seed;
    }

    /** The blocks that replace rock of the cave around the planned lava. */
    Int2ObjectLinkedOpenHashMap<NativeBlockState> bake(IntArrayList planned) {
        Int2ObjectLinkedOpenHashMap<NativeBlockState> baked = new Int2ObjectLinkedOpenHashMap<>();
        double hot = CaveNoise.threshold(0.3D);
        for (Int2IntMap.Entry entry : distances(planned).int2IntEntrySet()) {
            int index = entry.getIntKey();
            int away = entry.getIntValue();
            int x = caves.minX + caves.x(index);
            int y = caves.y(index);
            int z = caves.minZ + caves.z(index);
            double reach = 4D + 5D * CaveNoise.at(seed ^ SALT_REACH, x + y, z - y, 12D);
            double share = reach <= 1D ? 0D : 0.92D * (1D - (away - 1) / reach);
            if (share <= 0D || CaveNoise.at(seed ^ SALT_PATCH, x + 2 * y, z + y, PATCH) >= CaveNoise.threshold(share)) {
                continue;
            }
            IrisMaterialPalette palette = away == 1 && CaveNoise.at(seed ^ SALT_HOT, x + y, z + 2 * y, 2.6D) < hot ? config.crust() : config.shore();
            NativeBlockState block = blocks.solid(palette, x, y, z);
            if (block != null) {
                baked.put(index, block);
            }
        }
        return baked;
    }

    /** Rock that faces open air, by how many blocks of such rock lie between it and lava. */
    private Int2IntLinkedOpenHashMap distances(IntArrayList planned) {
        Int2IntLinkedOpenHashMap distances = new Int2IntLinkedOpenHashMap();
        IntArrayList queue = new IntArrayList();
        for (int index : planned) {
            if (caves.flowing(index) || caves.at(index) == DeepCaves.CRUST
                    || caves.at(index) == DeepCaves.SOURCE && !caves.solid(index + caves.layer) && caves.at(index + caves.layer) != DeepCaves.SOURCE) {
                reach(index, 1, distances, queue);
            }
        }
        for (int next = 0; next < queue.size(); next++) {
            int index = queue.getInt(next);
            int away = distances.get(index);
            if (away < FURTHEST) {
                reach(index, away + 1, distances, queue);
            }
        }
        return distances;
    }

    private void reach(int from, int away, Int2IntLinkedOpenHashMap distances, IntArrayList queue) {
        for (int offsetY = -1; offsetY <= 1; offsetY++) {
            for (int offsetZ = -1; offsetZ <= 1; offsetZ++) {
                for (int offsetX = -1; offsetX <= 1; offsetX++) {
                    int index = from + offsetY * caves.layer + offsetZ * caves.span + offsetX;
                    if (index < caves.top && caves.at(index) == DeepCaves.ROCK && !distances.containsKey(index)
                            && caves.roomy(caves.x(index), caves.z(index)) && facesAir(index)) {
                        distances.put(index, away);
                        queue.add(index);
                    }
                }
            }
        }
    }

    private boolean facesAir(int index) {
        for (int side = 0; side < 6; side++) {
            int beside = index + (side < 4 ? caves.side(side) : side == 4 ? caves.layer : -caves.layer);
            if (caves.open(beside) || caves.flowing(beside)) {
                return true;
            }
        }
        return false;
    }
}
