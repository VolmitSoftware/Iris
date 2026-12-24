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
 * The outline of a site: a circle, or a rectangle turned to its entrance.
 *
 * @param front   the side the entrance is on
 * @param across  how far it reaches from the middle to either side of the entrance, in blocks; a circle's radius
 * @param along   how far it reaches from the middle to the entrance and away from it
 */
record SiteArea(int x, int z, BlockFace front, int across, int along, boolean round) {
    SiteArea moved(int newX, int newZ, BlockFace newFront) {
        return new SiteArea(newX, newZ, newFront, across, along, round);
    }

    /** The world position {@code sideways} blocks to the side and {@code ahead} blocks toward the entrance from the middle. */
    int worldX(double sideways, double ahead) {
        return x + (int) Math.round(sideways * front.turned(1).stepX() + ahead * front.stepX());
    }

    int worldZ(double sideways, double ahead) {
        return z + (int) Math.round(sideways * front.turned(1).stepZ() + ahead * front.stepZ());
    }

    int sideways(int worldX, int worldZ) {
        return (worldX - x) * front.turned(1).stepX() + (worldZ - z) * front.turned(1).stepZ();
    }

    int ahead(int worldX, int worldZ) {
        return (worldX - x) * front.stepX() + (worldZ - z) * front.stepZ();
    }

    /** How many blocks the column lies inside the outline; negative outside. */
    double depth(int worldX, int worldZ) {
        return round ? across + 0.5D - Math.hypot(worldX - x, worldZ - z)
                : Math.min(across - Math.abs(sideways(worldX, worldZ)), along - Math.abs(ahead(worldX, worldZ)));
    }

    boolean contains(int worldX, int worldZ) {
        return depth(worldX, worldZ) >= 0;
    }

    LayoutBounds bounds() {
        int reachX = front.stepX() == 0 ? across : along;
        int reachZ = front.stepX() == 0 ? along : across;
        return new LayoutBounds(x - reachX, z - reachZ, x + reachX, z + reachZ);
    }
}
