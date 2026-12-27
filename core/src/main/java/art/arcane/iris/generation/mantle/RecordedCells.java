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

import art.arcane.iris.structure.placement.StructurePlacementMarker;

import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;

/** Where in one chunk generation recorded a block of a tree or another object. */
public final class RecordedCells {
    public static final RecordedCells NONE = new RecordedCells(0, true, new BitSet());

    private final int minHeight;
    private final boolean isOlder;
    private final BitSet cells;

    private RecordedCells(int minHeight, boolean isOlder, BitSet cells) {
        this.minHeight = minHeight;
        this.isOlder = isOlder;
        this.cells = cells;
    }

    /** May load the chunk's records from disk. */
    public static RecordedCells of(RecordedMantles mantles, int minHeight, int chunkX, int chunkZ) {
        BitSet cells = new BitSet();
        Map<String, Boolean> objects = new HashMap<>();
        mantles.inChunk(chunkX, chunkZ, chunk -> chunk.iterate(String.class, (x, y, z, marker) -> {
            if (objects.computeIfAbsent(marker, StructurePlacementMarker::isObject)) {
                cells.set(index(x, y, z));
            }
        }));
        return new RecordedCells(minHeight, mantles.isOlder(chunkX, chunkZ), cells);
    }

    /** Whether the current version of the pack did not make the chunk, and its land says nothing about it. */
    public boolean isOlder() {
        return isOlder;
    }

    /** @param y the world height */
    public boolean has(int x, int y, int z) {
        return y >= minHeight && cells.get(index(x & 15, y - minHeight, z & 15));
    }

    private static int index(int x, int y, int z) {
        return y << 8 | z << 4 | x;
    }
}
