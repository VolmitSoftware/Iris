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

package art.arcane.iris.structure.layout;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

/** The blocks ground works are written to. Heights are world y. */
public interface GroundSpace {
    /** The terrain block here before the works, as the biome painted it; null where a cave or the sky is. */
    NativeBlockState terrain(int x, int y, int z);

    /** What the biome lays here where no cave takes it away; the terrain that is left when that is not known any more. */
    default NativeBlockState uncarved(int x, int y, int z) {
        return terrain(x, y, z);
    }

    /** Whether a cave opened the terrain here. */
    boolean isOpen(int x, int y, int z);

    /** Whether water or lava stands in the cave here. */
    boolean isFlooded(int x, int y, int z);

    void put(int x, int y, int z, NativeBlockState block);

    /** Digs out terrain, and whatever objects left there. */
    void dig(int x, int y, int z);

    /** Removes what trees and objects left above the terrain. */
    void clear(int x, int y, int z);

    /** Tells what the works made of the column, once its blocks are written. */
    default void finish(int x, int y, int z, GroundFinish finish) {
    }
}
