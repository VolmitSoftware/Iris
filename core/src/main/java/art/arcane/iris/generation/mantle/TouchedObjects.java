package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.iris.world.storage.matter.CoveredObjects;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The trees and objects a structure touches, each removed whole. Where they cover another one, that one shows again. */
final class TouchedObjects {
    private final MantleWriter writer;
    private final Map<String, LongOpenHashSet> touched = new HashMap<>();
    /** What a building met, touched only if it is a tree. */
    private final Map<String, LongOpenHashSet> met = new HashMap<>();
    private final Long2ObjectOpenHashMap<Map<String, LongList>> blocks = new Long2ObjectOpenHashMap<>();

    TouchedObjects(MantleWriter writer) {
        this.writer = writer;
    }

    /**
     * Touches every object that has a block here, shown or covered: what a structure clears must not depend on what
     * the structures before it removed.
     *
     * @param y counted from the bottom of the world
     */
    void touch(int x, int y, int z) {
        alone(x >> 4, z >> 4, () -> {
            String owner = owner(x, y, z);
            if (owner == null) {
                return;
            }
            touch(touched, owner, x, z);
            for (CoveredObjects.Block block : covered(x, y, z)) {
                touch(touched, block.owner(), x, z);
            }
        });
    }

    /**
     * Touches the objects that have a block here and are trees or other plants: those with logs, leaves or a block
     * of a giant mushroom or cactus, whatever else they are made of.
     *
     * @param y counted from the bottom of the world
     */
    void touchTrees(int x, int y, int z) {
        alone(x >> 4, z >> 4, () -> {
            String owner = owner(x, y, z);
            if (owner == null) {
                return;
            }
            touch(met, owner, x, z);
            for (CoveredObjects.Block block : covered(x, y, z)) {
                touch(met, block.owner(), x, z);
            }
        });
    }

    private static void touch(Map<String, LongOpenHashSet> objects, String owner, int x, int z) {
        if (objects.containsKey(owner) || isObjectMarker(owner)) {
            objects.computeIfAbsent(owner, ignored -> new LongOpenHashSet()).add(key(x >> 4, z >> 4));
        }
    }

    void clear() {
        met.forEach((owner, chunks) -> {
            if (!touched.containsKey(owner) && isTree(owner, chunks)) {
                touched.put(owner, chunks);
            }
        });
        touched.forEach((owner, chunks) -> follow(chunks, (chunkX, chunkZ) -> remove(owner, chunkX, chunkZ)));
    }

    private boolean isTree(String owner, LongOpenHashSet chunks) {
        boolean[] tree = new boolean[1];
        follow(new LongOpenHashSet(chunks), (chunkX, chunkZ) -> {
            boolean[] found = new boolean[1];
            alone(chunkX, chunkZ, () -> {
                MantleChunk<Matter> chunk = writer.acquireChunk(chunkX, chunkZ);
                chunk.iterate(String.class, (x, y, z, marker) -> {
                    if (owner.equals(StructurePlacementMarker.withoutLoot(marker))) {
                        found[0] = true;
                        tree[0] |= B.isSolidPlant(chunk.get(x, y, z, NativeBlockState.class));
                    }
                });
                chunk.iterate(CoveredObjects.class, (x, y, z, covered) -> covered.blocks().forEach(block -> {
                    if (owner.equals(block.owner())) {
                        found[0] = true;
                        tree[0] |= B.isSolidPlant(block.state());
                    }
                }));
            });
            return found[0] && !tree[0];
        });
        return tree[0];
    }

    /** Goes from the chunks to the ones beside them for as long as the visitor finds something there. */
    private static void follow(LongOpenHashSet chunks, ChunkVisitor visitor) {
        LongArrayFIFOQueue next = new LongArrayFIFOQueue();
        chunks.forEach(next::enqueue);
        while (!next.isEmpty()) {
            long chunk = next.dequeueLong();
            int chunkX = (int) (chunk >> 32);
            int chunkZ = (int) chunk;
            if (!visitor.visit(chunkX, chunkZ)) {
                continue;
            }
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    long beside = key(chunkX + x, chunkZ + z);
                    if (chunks.add(beside)) {
                        next.enqueue(beside);
                    }
                }
            }
        }
    }

    /** False when the object has no block in the chunk. */
    private boolean remove(String owner, int chunkX, int chunkZ) {
        boolean[] found = new boolean[1];
        alone(chunkX, chunkZ, () -> {
            LongList owned = blocks.computeIfAbsent(key(chunkX, chunkZ), ignored -> blocksOf(chunkX, chunkZ)).get(owner);
            if (owned == null) {
                return;
            }
            found[0] = true;
            for (long block : owned) {
                remove((chunkX << 4) + (int) (block & 15), (int) (block >> 8), (chunkZ << 4) + (int) (block >> 4 & 15));
            }
        });
        return found[0];
    }

    /** Another structure may clear the same objects or build here on another thread, so nothing else writes the chunk meanwhile. */
    private void alone(int chunkX, int chunkZ, Runnable task) {
        if (writer.acquireChunk(chunkX, chunkZ) != null) {
            writer.withChunkFence(chunkX, chunkZ, task);
        }
    }

    private void remove(int x, int y, int z) {
        List<CoveredObjects.Block> covered = covered(x, y, z);
        List<CoveredObjects.Block> left = covered.stream().filter(block -> !touched.containsKey(block.owner())).toList();
        if (touched.containsKey(owner(x, y, z))) {
            MantleGroundSpace.removeObjectBlock(writer, x, y, z);
            if (!left.isEmpty()) {
                show(left.getFirst(), x, y, z);
                left = left.subList(1, left.size());
            }
        } else if (left.size() == covered.size()) {
            return;
        }
        if (left.isEmpty()) {
            writer.clearData(x, y, z, CoveredObjects.class);
        } else {
            writer.setData(x, y, z, new CoveredObjects(left));
        }
    }

    private void show(CoveredObjects.Block block, int x, int y, int z) {
        writer.setData(x, y, z, block.state());
        writer.setData(x, y, z, block.custom());
        writer.setData(x, y, z, block.marker());
        writer.setData(x, y, z, block.material());
        writer.setData(x, y, z, block.tile());
    }

    private Map<String, LongList> blocksOf(int chunkX, int chunkZ) {
        Map<String, LongList> owned = new HashMap<>();
        MantleChunk<Matter> chunk = writer.acquireChunk(chunkX, chunkZ);
        chunk.iterate(String.class, (x, y, z, marker) ->
                collect(owned, StructurePlacementMarker.withoutLoot(marker), x, y, z));
        chunk.iterate(CoveredObjects.class, (x, y, z, covered) ->
                covered.blocks().forEach(block -> collect(owned, block.owner(), x, y, z)));
        return owned;
    }

    private void collect(Map<String, LongList> owned, String owner, int x, int y, int z) {
        if (touched.containsKey(owner)) {
            owned.computeIfAbsent(owner, ignored -> new LongArrayList()).add((long) y << 8 | z << 4 | x);
        }
    }

    private String owner(int x, int y, int z) {
        return StructurePlacementMarker.withoutLoot(writer.getDataIfPresent(x, y, z, String.class));
    }

    private List<CoveredObjects.Block> covered(int x, int y, int z) {
        CoveredObjects covered = writer.getDataIfPresent(x, y, z, CoveredObjects.class);
        return covered == null ? List.of() : covered.blocks();
    }

    static boolean isObjectMarker(String marker) {
        StructurePlacementMarker.Decoded decoded = StructurePlacementMarker.decode(marker);
        return decoded != null && !decoded.structureAware();
    }

    private static long key(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | chunkZ & 0xFFFFFFFFL;
    }

    @FunctionalInterface
    private interface ChunkVisitor {
        /** @return whether the object has a block in the chunk */
        boolean visit(int chunkX, int chunkZ);
    }
}
