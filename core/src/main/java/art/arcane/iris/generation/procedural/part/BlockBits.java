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

import it.unimi.dsi.fastutil.longs.LongCollection;

/** Which positions of a box are taken, a bit each and split into cubes so that a wide, sparse object stays small. */
final class BlockBits {
    private static final int CUBE_BITS = 4;
    private static final int CUBE_MASK = (1 << CUBE_BITS) - 1;
    private static final int LONGS_PER_CUBE = 64;

    private final int lowX;
    private final int lowY;
    private final int lowZ;
    private final int wide;
    private final int tall;
    private final int deep;
    private final long[][] cubes;

    /** Empty, with room for every position of the box that holds {@code positions}. */
    BlockBits(LongCollection positions) {
        ReachedBox box = ReachedBox.around(positions);
        lowX = box.isEmpty() ? 0 : box.minX() >> CUBE_BITS;
        lowY = box.isEmpty() ? 0 : box.minY() >> CUBE_BITS;
        lowZ = box.isEmpty() ? 0 : box.minZ() >> CUBE_BITS;
        wide = box.isEmpty() ? 0 : (box.maxX() >> CUBE_BITS) - lowX + 1;
        tall = box.isEmpty() ? 0 : (box.maxY() >> CUBE_BITS) - lowY + 1;
        deep = box.isEmpty() ? 0 : (box.maxZ() >> CUBE_BITS) - lowZ + 1;
        cubes = new long[wide * tall * deep][];
    }

    private int cube(int x, int y, int z) {
        int cubeX = (x >> CUBE_BITS) - lowX;
        int cubeY = (y >> CUBE_BITS) - lowY;
        int cubeZ = (z >> CUBE_BITS) - lowZ;
        boolean inside = cubeX >= 0 && cubeX < wide && cubeY >= 0 && cubeY < tall && cubeZ >= 0 && cubeZ < deep;
        return inside ? (cubeY * deep + cubeZ) * wide + cubeX : -1;
    }

    private static int inCube(int x, int y, int z) {
        return ((y & CUBE_MASK) << CUBE_BITS | z & CUBE_MASK) << CUBE_BITS | x & CUBE_MASK;
    }

    /** False outside the box too. */
    boolean has(int x, int y, int z) {
        int cube = cube(x, y, z);
        if (cube < 0 || cubes[cube] == null) {
            return false;
        }
        int bit = inCube(x, y, z);
        return (cubes[cube][bit >> 6] & 1L << bit) != 0;
    }

    /** Whether it was there. */
    boolean remove(int x, int y, int z) {
        boolean was = has(x, y, z);
        if (was) {
            int bit = inCube(x, y, z);
            cubes[cube(x, y, z)][bit >> 6] &= ~(1L << bit);
        }
        return was;
    }

    void add(int x, int y, int z) {
        int cube = cube(x, y, z);
        if (cubes[cube] == null) {
            cubes[cube] = new long[LONGS_PER_CUBE];
        }
        int bit = inCube(x, y, z);
        cubes[cube][bit >> 6] |= 1L << bit;
    }
}
