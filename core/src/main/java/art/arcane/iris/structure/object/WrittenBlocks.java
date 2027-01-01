package art.arcane.iris.structure.object;

import art.arcane.iris.generation.cache.Cache;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/** The positions a placement wrote to, by height, so that a layer's whole x and z fit into one key. */
final class WrittenBlocks {
    private final Int2ObjectOpenHashMap<LongOpenHashSet> layers = new Int2ObjectOpenHashMap<>();

    void add(int x, int y, int z) {
        LongOpenHashSet layer = layers.get(y);
        if (layer == null) {
            layer = new LongOpenHashSet(8);
            layers.put(y, layer);
        }
        layer.add(Cache.key(x, z));
    }

    boolean contains(int x, int y, int z) {
        LongOpenHashSet layer = layers.get(y);
        return layer != null && layer.contains(Cache.key(x, z));
    }
}
