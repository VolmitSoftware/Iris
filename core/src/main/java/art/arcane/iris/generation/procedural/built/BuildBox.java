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

/** A block-aligned box, both corners included. */
public record BuildBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    public BuildBox {
        if (maxX < minX || maxY < minY || maxZ < minZ) {
            throw new IllegalArgumentException("Box corners are out of order");
        }
    }

    /** The box {@code width} by {@code height} by {@code depth} standing on y = 0, centered on x and z. */
    public static BuildBox standing(int width, int height, int depth) {
        int minX = -(width / 2);
        int minZ = -(depth / 2);
        return new BuildBox(minX, 0, minZ, minX + width - 1, height - 1, minZ + depth - 1);
    }

    public int width() {
        return maxX - minX + 1;
    }

    public int height() {
        return maxY - minY + 1;
    }

    public int depth() {
        return maxZ - minZ + 1;
    }

    public boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    /** The box turned clockwise by quarter turns about the origin, seen from above. */
    public BuildBox turned(int quarters) {
        BuildBox turned = this;
        for (int turn = 0; turn < Math.floorMod(quarters, 4); turn++) {
            turned = new BuildBox(-turned.maxZ, minY, turned.minX, -turned.minZ, maxY, turned.maxX);
        }
        return turned;
    }

    /** The box with left and right swapped about the origin. */
    public BuildBox mirrored() {
        return new BuildBox(-maxX, minY, minZ, -minX, maxY, maxZ);
    }

    public BuildBox grown(int blocks) {
        return new BuildBox(minX - blocks, minY, minZ - blocks, maxX + blocks, maxY, maxZ + blocks);
    }
}
