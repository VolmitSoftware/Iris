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

package art.arcane.iris.generation.mantle;

import art.arcane.volmlib.util.matter.MatterCavern;

/** The carved blocks of a chunk, by their place in it and their height from the dimension's bottom. */
interface CaveCellSink {
    void set(int localX, int y, int localZ, MatterCavern cell);

    /** What was carved out of the block, here or by a cave before, or null where it is rock. */
    MatterCavern cell(int localX, int y, int localZ);

    default boolean isOpen(int localX, int y, int localZ) {
        MatterCavern cell = cell(localX, y, localZ);
        return cell != null && cell.isCavern();
    }

    /** Puts the rock of a carved block back. */
    void fill(int localX, int y, int localZ);
}
