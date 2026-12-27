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

import java.util.List;

/** What a plan needs to know about the objects it may place, without placing them. */
public interface PieceCatalog {
    /** The size of an object as it is placed unturned; null when the pack has no such object or this server cannot place it. */
    PieceSize size(String key);

    /** The range a recipe rolls a param in; null when it does not declare it, as a saved object never does. */
    ParamRange param(String key, String name);

    /** The doors listed for a saved object, as it is placed unturned; empty for one without a list. */
    List<PieceDoor> doors(String key);

    /**
     * Where the object meets the ground when it is placed on ground of height 0. Unlike the rest it may take baking the object.
     *
     * @param objects the objects of the site, which keep what is baked
     */
    default PieceOutline outline(PlannedPiece piece, SiteObjects objects) {
        return PieceOutline.whole(piece.plot());
    }

    /** Whether {@link #outline} knows where an object meets the ground, and not only the plot it lies in. */
    default boolean knowsOutlines() {
        return true;
    }

    /**
     * How much room an object needs, whichever variant is drawn. A side of even length has its middle one block past the
     * half, like a saved object's.
     *
     * @param width  blocks from side to side, seen from the front
     * @param depth  blocks from front to back
     * @param height blocks above the ground
     * @param below  blocks under the ground
     */
    record PieceSize(int width, int depth, int height, int below) {
        /** The columns it covers with its middle at the position and its front to {@code front}. */
        public LayoutBounds footprint(int x, int z, BlockFace front) {
            int west = -(width / 2);
            int north = -(depth / 2);
            int east = west + width - 1;
            int south = north + depth - 1;
            return switch (front) {
                case NORTH -> new LayoutBounds(x - east, z - south, x - west, z - north);
                case EAST -> new LayoutBounds(x + north, z - east, x + south, z - west);
                case WEST -> new LayoutBounds(x - south, z + west, x - north, z + east);
                default -> new LayoutBounds(x + west, z + north, x + east, z + south);
            };
        }
    }

    record ParamRange(double min, double max) {
    }
}
