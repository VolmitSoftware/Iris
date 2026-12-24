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

package org.teavm.classlib.java.util;

/** SplitMix64 as java.util.SplittableRandom specifies it, for the methods that the noise calls. */
public final class TSplittableRandom {
    private static final long GAMMA = 0x9E3779B97F4A7C15L;
    private long seed;

    public TSplittableRandom(long seed) {
        this.seed = seed;
    }

    public long nextLong() {
        long mixed = seed += GAMMA;
        mixed = (mixed ^ mixed >>> 30) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ mixed >>> 27) * 0x94D049BB133111EBL;
        return mixed ^ mixed >>> 31;
    }

    public int nextInt() {
        long mixed = seed += GAMMA;
        mixed = (mixed ^ mixed >>> 33) * 0x62A9D9ED799705F5L;
        return (int) ((mixed ^ mixed >>> 28) * 0xCB24D0A5C88C35B3L >>> 32);
    }

    public int nextInt(int origin, int bound) {
        int value = nextInt();
        int range = bound - origin, mask = range - 1;
        if ((range & mask) == 0) {
            return (value & mask) + origin;
        }
        if (range > 0) {
            for (int half = value >>> 1; half + mask - (value = half % range) < 0; half = nextInt() >>> 1) {
            }
            return value + origin;
        }
        while (value < origin || value >= bound) {
            value = nextInt();
        }
        return value;
    }

    public double nextDouble() {
        return (nextLong() >>> 11) * 0x1.0p-53;
    }

    public double nextDouble(double bound) {
        double value = nextDouble() * bound;
        return value >= bound ? Math.nextDown(bound) : value;
    }

    public double nextDouble(double origin, double bound) {
        double value = nextDouble() * (bound - origin) + origin;
        return value >= bound ? Math.nextDown(bound) : value;
    }
}
