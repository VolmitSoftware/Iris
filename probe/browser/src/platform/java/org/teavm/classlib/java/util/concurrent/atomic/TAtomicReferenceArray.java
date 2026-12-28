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
public class TAtomicReferenceArray<E> {
    private final Object[] values;

    public TAtomicReferenceArray(int length) {
        values = new Object[length];
    }

    public final int length() {
        return values.length;
    }

    @SuppressWarnings("unchecked")
    public final E get(int index) {
        return (E) values[index];
    }

    public final E getAcquire(int index) {
        return get(index);
    }

    public final E getPlain(int index) {
        return get(index);
    }

    public final E getOpaque(int index) {
        return get(index);
    }

    public final void set(int index, E value) {
        values[index] = value;
    }

    public final void lazySet(int index, E value) {
        values[index] = value;
    }

    public final void setRelease(int index, E value) {
        values[index] = value;
    }

    public final void setPlain(int index, E value) {
        values[index] = value;
    }

    public final void setOpaque(int index, E value) {
        values[index] = value;
    }

    public final E getAndSet(int index, E value) {
        E old = get(index);
        values[index] = value;
        return old;
    }

    public final E compareAndExchange(int index, E expected, E value) {
        E old = get(index);
        if (old == expected) {
            values[index] = value;
        }
        return old;
    }

    public final boolean compareAndSet(int index, E expected, E value) {
        if (values[index] != expected) {
            return false;
        }
        values[index] = value;
        return true;
    }
}
