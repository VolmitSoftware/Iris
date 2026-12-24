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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.math.RNG;

/**
 * A kind of window with its ranges rolled.
 *
 * @param slanted whether it is a single column of glass in a wall that runs at an angle
 */
record WindowLook(BuildingWindows kind, int width, int height, boolean shutters, boolean slanted) {
    static WindowLook of(BuildingWindows kind, RNG rng) {
        int width = Rolled.blocks(kind.width(), 1, 1, PackLimits.MAX_BAY, rng);
        int height = Rolled.blocks(kind.height(), 2, 1, PackLimits.MAX_STOREY_HEIGHT, rng);
        return new WindowLook(kind, width, height, Rolled.happens(kind.shutters(), rng), false);
    }

    WindowLook onSlant(int rows) {
        return new WindowLook(kind, 1, rows, false, true);
    }
}
