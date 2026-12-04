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

/** Slot choice for reservoir sampling (algorithm R) over a stream of unknown length. */
final class ReservoirSampling {
    private ReservoirSampling() {
    }

    /**
     * Algorithm R slot for the item at {@code index}: fill the reservoir first, then keep the item only when
     * {@code roll} (uniform over 0..index) lands inside the reservoir. Negative means drop the item.
     */
    static int slot(int index, int capacity, int roll) {
        if (index < capacity) {
            return index;
        }
        return roll < capacity ? roll : -1;
    }
}
