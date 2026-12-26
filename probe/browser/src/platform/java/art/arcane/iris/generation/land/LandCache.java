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

package art.arcane.iris.generation.land;

import art.arcane.iris.generation.memory.MemoryBudget;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToIntFunction;

/** Remembers what was used last, up to a fixed size. */
final class LandCache<T> implements AutoCloseable {
    private static final int MOST_BYTES = 24 << 20;
    private static final int ENTRY_BYTES = 96;

    private final ToIntFunction<T> bytes;
    private final Maker<T> maker;
    private final Map<Long, T> squares = new LinkedHashMap<>(16, 0.75F, true);
    private int size;

    LandCache(String name, MemoryBudget budget, ToIntFunction<T> bytes, Maker<T> maker) {
        this.bytes = bytes;
        this.maker = maker;
    }

    T get(int squareX, int squareZ) {
        long key = (long) squareX << 32 | squareZ & 0xFFFFFFFFL;
        T square = squares.get(key);
        if (square == null) {
            square = maker.make(squareX, squareZ);
            squares.put(key, square);
            size += ENTRY_BYTES + bytes.applyAsInt(square);
            trim();
        }
        return square;
    }

    private void trim() {
        Iterator<T> oldest = squares.values().iterator();
        while (size > MOST_BYTES && squares.size() > 1) {
            size -= ENTRY_BYTES + bytes.applyAsInt(oldest.next());
            oldest.remove();
        }
    }

    void clear() {
        squares.clear();
        size = 0;
    }

    @Override
    public void close() {
        clear();
    }

    @FunctionalInterface
    interface Maker<T> {
        T make(int squareX, int squareZ);
    }
}
