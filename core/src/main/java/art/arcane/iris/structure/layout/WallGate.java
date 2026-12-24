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
 * Where a road passes through a wall.
 *
 * @param x   the middle of the road; the wall is led to it if it does not run there
 * @param out the way the road leaves the site
 */
public record WallGate(int x, int z, BlockFace out) {
    /** The column {@code ahead} blocks out of the gate and {@code sideways} blocks to the right of its middle, looking out. */
    public int columnX(int ahead, int sideways) {
        return x + out.stepX() * ahead + out.turned(1).stepX() * sideways;
    }

    public int columnZ(int ahead, int sideways) {
        return z + out.stepZ() * ahead + out.turned(1).stepZ() * sideways;
    }

    int ahead(int columnX, int columnZ) {
        return (columnX - x) * out.stepX() + (columnZ - z) * out.stepZ();
    }

    int sideways(int columnX, int columnZ) {
        return (columnX - x) * out.turned(1).stepX() + (columnZ - z) * out.turned(1).stepZ();
    }
}
