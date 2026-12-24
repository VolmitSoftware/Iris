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

package art.arcane.iris.structure.layout;

/** Random numbers that belong to a position: the same whenever and in whatever order they are asked for. */
record LayoutNoise(long seed) {
    private static final double PATCH_SHARE = 0.65D;

    /** From 0 to 1, unrelated to the numbers beside it. */
    double grain(int x, int z) {
        return mixed(seed + x * 0x9E3779B97F4A7C15L + z * 0xC2B2AE3D27D4EB4FL);
    }

    double grain(int x, int y, int z) {
        return mixed(seed + x * 0x9E3779B97F4A7C15L + z * 0xC2B2AE3D27D4EB4FL + y * 0x165667B19E3779F9L);
    }

    /** From 0 to 1, changing smoothly over patches of {@code size} blocks. */
    double smooth(int x, int z, int size) {
        int cellX = Math.floorDiv(x, size);
        int cellZ = Math.floorDiv(z, size);
        double alongX = (double) Math.floorMod(x, size) / size;
        double alongZ = (double) Math.floorMod(z, size) / size;
        double near = grain(cellX, cellZ) + (grain(cellX + 1, cellZ) - grain(cellX, cellZ)) * alongX;
        double far = grain(cellX, cellZ + 1) + (grain(cellX + 1, cellZ + 1) - grain(cellX, cellZ + 1)) * alongX;
        return near + (far - near) * alongZ;
    }

    /** The same through space. */
    double smooth(int x, int y, int z, int size) {
        int layer = Math.floorDiv(y, size);
        double below = smooth(x + layer * 7_919, z - layer * 6_007, size);
        double above = smooth(x + (layer + 1) * 7_919, z - (layer + 1) * 6_007, size);
        return below + (above - below) * Math.floorMod(y, size) / size;
    }

    /** Patches of {@code size} blocks with ragged edges, from 0 to 1. */
    double patch(int x, int z, int size) {
        return smooth(x, z, size) * PATCH_SHARE + grain(x ^ 0x5A5A5A, z) * (1 - PATCH_SHARE);
    }

    private static double mixed(long value) {
        long mixed = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ mixed >>> 27) * 0x94D049BB133111EBL;
        return ((mixed ^ mixed >>> 31) >>> 11) * 0x1.0p-53;
    }
}
