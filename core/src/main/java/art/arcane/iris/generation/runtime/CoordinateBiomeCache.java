/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.generation.runtime;

import java.util.Arrays;

/**
 * Bounded biome memo keyed on the packed coordinate bits, replacing a linear scan that was
 * quadratic in the number of columns a wide starcast touches. Single threaded by contract.
 */
final class CoordinateBiomeCache {
    private final long[] xBits;
    private final long[] zBits;
    private final Object[] values;
    private final int mask;

    CoordinateBiomeCache(int capacity) {
        xBits = new long[capacity];
        zBits = new long[capacity];
        values = new Object[capacity];
        mask = capacity - 1;
    }

    void clear() {
        Arrays.fill(values, null);
    }

    Object get(double x, double z) {
        long xb = Double.doubleToLongBits(x);
        long zb = Double.doubleToLongBits(z);
        int slot = mix(xb, zb) & mask;
        return xBits[slot] == xb && zBits[slot] == zb ? values[slot] : null;
    }

    void put(double x, double z, Object sample) {
        long xb = Double.doubleToLongBits(x);
        long zb = Double.doubleToLongBits(z);
        int slot = mix(xb, zb) & mask;
        xBits[slot] = xb;
        zBits[slot] = zb;
        values[slot] = sample;
    }

    private int mix(long xb, long zb) {
        long hash = xb * 0x9E3779B97F4A7C15L;
        hash ^= Long.rotateLeft(zb * 0xC2B2AE3D27D4EB4FL, 32);
        hash ^= (hash >>> 33);
        hash *= 0xff51afd7ed558ccdL;
        hash ^= (hash >>> 33);
        return (int) hash;
    }
}
