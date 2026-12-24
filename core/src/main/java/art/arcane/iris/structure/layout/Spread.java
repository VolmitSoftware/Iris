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

import art.arcane.iris.generation.procedural.BlockFace;

/**
 * How a corridor lies around its middle line, which has no middle block when the width is even.
 *
 * @param low    blocks to the west or north of the line
 * @param high   blocks to the east or south of it
 * @param margin how thick the rock is that belongs to the corridor: its wall, and what an uneven one may take
 */
record Spread(int low, int high, int margin) {
    static Spread of(int width, boolean rough) {
        return new Spread((width - 1) / 2, width / 2, rough ? 2 : 1);
    }

    int width() {
        return low + high + 1;
    }

    /** How many blocks a corridor runs straight before it clears the wall it left. */
    int stub() {
        return high + margin + 2;
    }

    /** The shortest stretch between two turns that keeps its ends apart. */
    int stretch() {
        return width() + 2 * margin;
    }

    LayoutBounds around(int x, int z) {
        return new LayoutBounds(x - low, z - low, x + high, z + high);
    }

    /** The columns side by side at a point of the line, walking {@code ahead}. */
    LayoutBounds across(int x, int z, BlockFace ahead) {
        return ahead.stepX() == 0 ? new LayoutBounds(x - low, z, x + high, z) : new LayoutBounds(x, z - low, x, z + high);
    }
}
