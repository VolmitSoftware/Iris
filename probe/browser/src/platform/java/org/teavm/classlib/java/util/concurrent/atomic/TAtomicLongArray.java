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

package org.teavm.classlib.java.util.concurrent.atomic;

/** A browser worker has one thread, so every access mode is a plain access. */
public class TAtomicLongArray {
    private final long[] values;

    public TAtomicLongArray(int length) {
        values = new long[length];
    }

    public final long get(int index) {
        return values[index];
    }

    public final void lazySet(int index, long value) {
        values[index] = value;
    }

    public final boolean compareAndSet(int index, long expected, long value) {
        if (values[index] != expected) {
            return false;
        }
        values[index] = value;
        return true;
    }
}
