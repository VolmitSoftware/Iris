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

package art.arcane.iris.generation.procedural.built;

import java.util.Arrays;

/** A number for each column of a rectangle of ground. Columns outside it read as {@code outside} and ignore writes. */
final class FloorGrid {
    private final int minX;
    private final int minZ;
    private final int width;
    private final int depth;
    private final int outside;
    private final int[] values;

    FloorGrid(int minX, int minZ, int maxX, int maxZ, int outside) {
        this.minX = minX;
        this.minZ = minZ;
        this.width = maxX - minX + 1;
        this.depth = maxZ - minZ + 1;
        this.outside = outside;
        this.values = new int[width * depth];
        Arrays.fill(values, outside);
    }

    static FloorGrid over(BuildBox box, int outside) {
        return new FloorGrid(box.minX(), box.minZ(), box.maxX(), box.maxZ(), outside);
    }

    /** An empty grid on the same ground as another. */
    static FloorGrid over(FloorGrid other, int outside) {
        return new FloorGrid(other.minX(), other.minZ(), other.maxX(), other.maxZ(), outside);
    }

    int get(int x, int z) {
        return covers(x, z) ? values[(z - minZ) * width + x - minX] : outside;
    }

    void set(int x, int z, int value) {
        if (covers(x, z)) {
            values[(z - minZ) * width + x - minX] = value;
        }
    }

    boolean covers(int x, int z) {
        return x >= minX && x < minX + width && z >= minZ && z < minZ + depth;
    }

    int minX() {
        return minX;
    }

    int minZ() {
        return minZ;
    }

    int maxX() {
        return minX + width - 1;
    }

    int maxZ() {
        return minZ + depth - 1;
    }

    /** Calls back for every column, west to east, then north to south. */
    void each(Column column) {
        for (int index = 0; index < values.length; index++) {
            column.at(minX + index % width, minZ + index / width, values[index]);
        }
    }

    interface Column {
        void at(int x, int z, int value);
    }
}
