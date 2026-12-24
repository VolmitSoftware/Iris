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

package art.arcane.iris.generation.runtime;

/** The latest answers by block column, as many as fit. */
final class PlaceMemory<T> {
    private static final int BITS = 17;

    private final int[] xs = new int[1 << BITS];
    private final int[] zs = new int[1 << BITS];
    private final Object[] answers = new Object[1 << BITS];

    @SuppressWarnings("unchecked")
    T get(int x, int z) {
        int slot = slot(x, z);
        return xs[slot] == x && zs[slot] == z ? (T) answers[slot] : null;
    }

    <S extends T> S put(int x, int z, S answer) {
        int slot = slot(x, z);
        xs[slot] = x;
        zs[slot] = z;
        answers[slot] = answer;
        return answer;
    }

    private static int slot(int x, int z) {
        return (x * 0x9E3779B1 ^ z * 0x85EBCA77) >>> 32 - BITS;
    }
}
