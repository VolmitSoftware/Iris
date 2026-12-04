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

package art.arcane.iris.studio.map;

/** Converts between the map canvas's pixels and world blocks for one view and canvas size. */
record MapProjection(double centerX, double centerZ, double blocksPerPixel, int width, int height) {
    double worldX(double screenX) {
        return centerX + (screenX - width * 0.5D) * blocksPerPixel;
    }

    double worldZ(double screenY) {
        return centerZ + (screenY - height * 0.5D) * blocksPerPixel;
    }

    double screenX(double worldX) {
        return width * 0.5D + (worldX - centerX) / blocksPerPixel;
    }

    double screenZ(double worldZ) {
        return height * 0.5D + (worldZ - centerZ) / blocksPerPixel;
    }
}
