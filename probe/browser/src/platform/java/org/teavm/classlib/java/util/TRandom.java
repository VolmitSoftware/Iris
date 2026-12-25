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

import org.teavm.classlib.java.io.TSerializable;
import org.teavm.classlib.java.util.random.TRandomGenerator;

/** Bounded numbers as java.util.Random draws them. The one of TeaVM 0.17.1 draws them another way. */
public class TRandom implements TRandomGenerator, TSerializable {
    private long seed;
    private double gaussian;
    private boolean hasGaussian;

    public TRandom() {
        this(System.nanoTime());
    }

    public TRandom(long seed) {
        setSeed(seed);
    }

    public void setSeed(long seed) {
        this.seed = (seed ^ 0x5DEECE66DL) & (1L << 48) - 1L;
        hasGaussian = false;
    }

    protected int next(int bits) {
        seed = seed * 0x5DEECE66DL + 0xBL & (1L << 48) - 1L;
        return (int) (seed >>> 48 - bits);
    }

    @Override
    public int nextInt() {
        return next(32);
    }

    @Override
    public int nextInt(int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound must be positive");
        }
        int value = next(31);
        int last = bound - 1;
        if ((bound & last) == 0) {
            return (int) (bound * (long) value >> 31);
        }
        for (int drawn = value; drawn - (value = drawn % bound) + last < 0; drawn = next(31)) {
        }
        return value;
    }

    @Override
    public int nextInt(int origin, int bound) {
        if (origin >= bound) {
            throw new IllegalArgumentException("bound must be greater than origin");
        }
        int value = nextInt();
        int size = bound - origin;
        int last = size - 1;
        if ((size & last) == 0) {
            return (value & last) + origin;
        }
        if (size > 0) {
            for (int drawn = value >>> 1; drawn + last - (value = drawn % size) < 0; drawn = nextInt() >>> 1) {
            }
            return value + origin;
        }
        while (value < origin || value >= bound) {
            value = nextInt();
        }
        return value;
    }

    @Override
    public long nextLong() {
        return ((long) next(32) << 32) + next(32);
    }

    @Override
    public long nextLong(long bound) {
        if (bound <= 0L) {
            throw new IllegalArgumentException("bound must be positive");
        }
        long value = nextLong();
        long last = bound - 1L;
        if ((bound & last) == 0L) {
            return value & last;
        }
        for (long drawn = value >>> 1; drawn + last - (value = drawn % bound) < 0L; drawn = nextLong() >>> 1) {
        }
        return value;
    }

    @Override
    public boolean nextBoolean() {
        return next(1) != 0;
    }

    @Override
    public float nextFloat() {
        return next(24) * 0x1.0p-24F;
    }

    @Override
    public double nextDouble() {
        return (((long) next(26) << 27) + next(27)) * 0x1.0p-53;
    }

    @Override
    public double nextGaussian() {
        if (hasGaussian) {
            hasGaussian = false;
            return gaussian;
        }
        double first;
        double second;
        double length;
        do {
            first = 2D * nextDouble() - 1D;
            second = 2D * nextDouble() - 1D;
            length = first * first + second * second;
        } while (length >= 1D || length == 0D);
        double factor = StrictMath.sqrt(-2D * StrictMath.log(length) / length);
        gaussian = second * factor;
        hasGaussian = true;
        return first * factor;
    }
}
