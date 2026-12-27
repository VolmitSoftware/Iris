/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What generation recorded of its objects in the chunks looked at so far, each read once. Heights are world y. */
final class RecordedChunks {
    private final int minHeight;
    private final Long2ObjectOpenHashMap<Map<String, List<Cell>>> chunks = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<String> owners = new Long2ObjectOpenHashMap<>();
    private final Map<String, Boolean> objects = new HashMap<>();
    private final LongOpenHashSet older = new LongOpenHashSet();

    RecordedChunks(Engine engine) {
        this.minHeight = engine.getMinHeight();
    }

    /** The blocks the object has in the chunk; none when it does not reach it. */
    List<Cell> blocks(RecordedMantles mantles, String owner, int chunkX, int chunkZ) {
        return chunks.computeIfAbsent(chunkKey(chunkX, chunkZ), ignored -> read(mantles, chunkX, chunkZ)).getOrDefault(owner, List.of());
    }

    /** The object that has a block here, in a chunk already looked at. */
    @Nullable String owner(int x, int y, int z) {
        return owners.get(cellKey(x, y, z));
    }

    /** Whether the current version of the pack knows what the land was before the object, in a chunk already looked at. */
    boolean isLandKnown(Cell cell) {
        return !older.contains(chunkKey(cell.x() >> 4, cell.z() >> 4));
    }

    private Map<String, List<Cell>> read(RecordedMantles mantles, int chunkX, int chunkZ) {
        Map<String, List<Cell>> found = new HashMap<>();
        if (mantles.isOlder(chunkX, chunkZ)) {
            older.add(chunkKey(chunkX, chunkZ));
        }
        mantles.inChunk(chunkX, chunkZ, chunk -> chunk.iterate(String.class, (x, y, z, marker) -> {
            String owner = StructurePlacementMarker.withoutLoot(marker);
            if (objects.computeIfAbsent(owner, StructurePlacementMarker::isObject)) {
                Cell cell = new Cell((chunkX << 4) + x, y + minHeight, (chunkZ << 4) + z, chunk.get(x, y, z, TreeBlockMaterial.class));
                found.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(cell);
                owners.put(cellKey(cell.x(), cell.y(), cell.z()), owner);
            }
        }));
        return found;
    }

    static long chunkKey(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | chunkZ & 0xFFFFFFFFL;
    }

    static long cellKey(int x, int y, int z) {
        return (x & 0x3FFFFFFL) << 38 | (z & 0x3FFFFFFL) << 12 | y & 0xFFFL;
    }

    /** @param material the log or leaves generation put here; null for any other block */
    record Cell(int x, int y, int z, @Nullable TreeBlockMaterial material) {
    }
}
