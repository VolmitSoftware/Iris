package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.iris.world.storage.matter.CoveredObjects;
import art.arcane.iris.world.storage.matter.TileWrapper;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

import java.util.ArrayList;
import java.util.List;

/** Keeps what the objects of one chunk take from each other, so that removing one uncovers the others whole. */
final class CoveredCells {
    private final MantleWriter writer;
    private final int baseX;
    private final int baseZ;
    private final Int2ObjectOpenHashMap<Cell> cells = new Int2ObjectOpenHashMap<>();

    CoveredCells(MantleWriter writer, int chunkX, int chunkZ) {
        this.writer = writer;
        baseX = chunkX << 4;
        baseZ = chunkZ << 4;
    }

    /** Call before a block replaces the one an earlier object wrote. */
    void replace(int x, int y, int z) {
        String marker = writer.getDataIfPresent(x, y, z, String.class);
        NativeBlockState state = writer.getDataIfPresent(x, y, z, NativeBlockState.class);
        if (marker == null || state == null) {
            return;
        }
        CoveredObjects.Block block = new CoveredObjects.Block(marker, state, writer.getDataIfPresent(x, y, z, Identifier.class),
                writer.getDataIfPresent(x, y, z, TreeBlockMaterial.class), writer.getDataIfPresent(x, y, z, TileWrapper.class));
        List<CoveredObjects.Block> replaced = cell(x, y, z).replaced;
        // An object that writes no marker left the one of the block below it.
        if (replaced.isEmpty() || !replaced.getFirst().owner().equals(block.owner())) {
            replaced.addFirst(block);
        }
    }

    /** Call after a block's marker is written; an object that replaces its own block covers nothing. */
    void own(int x, int y, int z, String marker) {
        Cell cell = cells.isEmpty() ? null : cells.get(index(x, y, z));
        if (cell != null && !cell.replaced.isEmpty() && cell.replaced.getFirst().owner().equals(StructurePlacementMarker.withoutLoot(marker))) {
            cell.replaced.removeFirst();
        }
    }

    /** Takes one value, its block first, of an object that gave way to the one standing there. */
    void giveWay(int x, int y, int z, Object value, boolean custom) {
        List<Yielded> yielded = cell(x, y, z).yielded;
        if (value instanceof NativeBlockState state) {
            yielded.add(new Yielded(custom ? state.placementBaseState() : state, custom ? Identifier.fromString(state.deferredPlacementKey()) : null));
        } else if (!yielded.isEmpty()) {
            yielded.getLast().take(value);
        }
    }

    void publish() {
        for (Int2ObjectMap.Entry<Cell> entry : cells.int2ObjectEntrySet()) {
            int index = entry.getIntKey();
            int x = baseX | index & 15;
            int y = index >> 8;
            int z = baseZ | index >> 4 & 15;
            String shown = StructurePlacementMarker.withoutLoot(writer.getDataIfPresent(x, y, z, String.class));
            if (shown == null) {
                continue;
            }
            List<CoveredObjects.Block> covered = entry.getValue().replaced;
            for (Yielded yielded : entry.getValue().yielded) {
                CoveredObjects.Block block = yielded.block();
                if (block != null && !block.owner().equals(shown) && covered.stream().noneMatch(known -> known.owner().equals(block.owner()))) {
                    covered.addLast(block);
                }
            }
            if (!covered.isEmpty()) {
                writer.setData(x, y, z, new CoveredObjects(covered));
            }
        }
    }

    private Cell cell(int x, int y, int z) {
        return cells.computeIfAbsent(index(x, y, z), ignored -> new Cell());
    }

    private static int index(int x, int y, int z) {
        return y << 8 | (z & 15) << 4 | x & 15;
    }

    private static final class Cell {
        private final List<CoveredObjects.Block> replaced = new ArrayList<>(2);
        private final List<Yielded> yielded = new ArrayList<>(1);
    }

    private static final class Yielded {
        private final NativeBlockState state;
        private final Identifier custom;
        private String marker;
        private TreeBlockMaterial material;
        private TileWrapper tile;

        private Yielded(NativeBlockState state, Identifier custom) {
            this.state = state;
            this.custom = custom;
        }

        private void take(Object value) {
            if (value instanceof String text) {
                marker = marker == null ? text : marker;
            } else if (value instanceof TreeBlockMaterial kind) {
                material = material == null ? kind : material;
            } else if (value instanceof TileWrapper data) {
                tile = tile == null ? data : tile;
            }
        }

        private CoveredObjects.Block block() {
            return marker == null ? null : new CoveredObjects.Block(marker, state, custom, material, tile);
        }
    }
}
