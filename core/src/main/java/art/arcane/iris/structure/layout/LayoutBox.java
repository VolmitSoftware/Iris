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

/** A block of space in world positions, all its corners included. */
public record LayoutBox(LayoutBounds columns, int minY, int maxY) {
    public LayoutBox {
        if (maxY < minY) {
            throw new IllegalArgumentException("Box corners are out of order");
        }
    }

    /** Whether the two share a block or come closer than {@code gap} blocks to each other. */
    boolean intersects(LayoutBox other, int gap) {
        return minY - gap <= other.maxY && maxY + gap >= other.minY && columns.intersects(other.columns, gap);
    }
}
