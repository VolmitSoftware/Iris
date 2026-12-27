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
package art.arcane.iris.generation.procedural.part;

/** Numbers the places of a box one after the other, with one place more to every side, so that a block's neighbours have numbers too. */
final class BlockGrid {
    private final int lowX;
    private final int lowY;
    private final int lowZ;
    private final int wide;
    private final int deep;
    private final int size;

    BlockGrid(ReachedBox box) {
        lowX = box.minX() - 1;
        lowY = box.minY() - 1;
        lowZ = box.minZ() - 1;
        wide = box.width() + 2;
        deep = box.depth() + 2;
        size = box.isEmpty() ? 0 : Math.multiplyExact(Math.multiplyExact(wide, deep), box.height() + 2);
    }

    int size() {
        return size;
    }

    int index(long key) {
        return ((PartCanvas.y(key) - lowY) * deep + PartCanvas.z(key) - lowZ) * wide + PartCanvas.x(key) - lowX;
    }

    long key(int index) {
        int layer = index / wide;
        return PartCanvas.key(index % wide + lowX, layer / deep + lowY, layer % deep + lowZ);
    }

    /** How far the number changes with this step. */
    int step(int x, int y, int z) {
        return (y * deep + z) * wide + x;
    }
}
