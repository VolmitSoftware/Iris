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

/** A rectangle of columns in world positions, both corners included. */
public record LayoutBounds(int minX, int minZ, int maxX, int maxZ) {
    public LayoutBounds {
        if (maxX < minX || maxZ < minZ) {
            throw new IllegalArgumentException("Bounds corners are out of order");
        }
    }

    public int width() {
        return maxX - minX + 1;
    }

    public int depth() {
        return maxZ - minZ + 1;
    }

    public boolean contains(int x, int z) {
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
    }

    public boolean contains(LayoutBounds other) {
        return other.minX >= minX && other.maxX <= maxX && other.minZ >= minZ && other.maxZ <= maxZ;
    }

    /** Whether the two share a column or come closer than {@code gap} columns to each other. */
    public boolean intersects(LayoutBounds other, int gap) {
        return minX - gap <= other.maxX && maxX + gap >= other.minX && minZ - gap <= other.maxZ && maxZ + gap >= other.minZ;
    }

    /** How many blocks one walks along x and z from the edge of one to the edge of the other; 0 when they share a column. */
    public int apart(LayoutBounds other) {
        return Math.max(0, Math.max(other.minX - maxX, minX - other.maxX)) + Math.max(0, Math.max(other.minZ - maxZ, minZ - other.maxZ));
    }

    /** Below 0 it shrinks, at most to its middle. */
    public LayoutBounds grown(int blocks) {
        int added = Math.max(blocks, -(Math.min(width(), depth()) - 1) / 2);
        return new LayoutBounds(minX - added, minZ - added, maxX + added, maxZ + added);
    }

    /** The columns both have; null when there are none. */
    public LayoutBounds shared(LayoutBounds other) {
        return !intersects(other, 0) ? null : new LayoutBounds(Math.max(minX, other.minX), Math.max(minZ, other.minZ), Math.min(maxX, other.maxX), Math.min(maxZ, other.maxZ));
    }

    public LayoutBounds union(LayoutBounds other) {
        return new LayoutBounds(Math.min(minX, other.minX), Math.min(minZ, other.minZ), Math.max(maxX, other.maxX), Math.max(maxZ, other.maxZ));
    }
}
