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

package art.arcane.iris.modded;

/** Packs a chunk position into one long for the spawn queues. */
final class ChunkKeys {
    private static final long INT_MASK = 0xFFFFFFFFL;

    private ChunkKeys() {
    }

    static long pack(int x, int z) {
        return (((long) x) & INT_MASK) | ((((long) z) & INT_MASK) << 32);
    }

    static int x(long key) {
        return (int) (key & INT_MASK);
    }

    static int z(long key) {
        return (int) ((key >> 32) & INT_MASK);
    }
}
