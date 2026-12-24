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
 * A piece of land beside a road or the square.
 *
 * @param x      the middle, where an object's origin goes
 * @param y      the height its ground is levelled at
 * @param front  the side the road is on
 * @param doorX  the column before the middle of its front
 * @param steps  how many columns lead from there to the road, itself counted
 * @param roadY  the height of the road they lead to
 */
record TownPlot(LayoutBounds bounds, int x, int y, int z, BlockFace front, int doorX, int doorZ, int steps, int roadY) {
    /** The same land levelled at another height. */
    TownPlot at(int level) {
        return new TownPlot(bounds, x, level, z, front, doorX, doorZ, steps, roadY);
    }

    /** The column {@code away} blocks from the doorstep toward the road. */
    int pathX(int away) {
        return doorX + front.stepX() * away;
    }

    int pathZ(int away) {
        return doorZ + front.stepZ() * away;
    }

    /** The height of the path there: level with the plot at the door and with the road at its end. */
    int pathY(int away) {
        int left = steps - away;
        return Math.clamp(y, roadY - left, roadY + left);
    }
}
