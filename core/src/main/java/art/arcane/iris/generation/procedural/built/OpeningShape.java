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

import art.arcane.volmlib.util.documentation.Description;

@Description("The outline of a window or a doorway.")
public enum OpeningShape {
    @Description("Straight corners.")
    SQUARE,
    @Description("The two top corners rounded off by stairs, from two blocks wide on.")
    ARCHED,
    @Description("Narrowing to a tip of stairs, like the windows of a church. Needs three blocks from side to side and from bottom to top, a wide one more; smaller ones are ARCHED.")
    POINTED,
    @Description("All corners closed by stairs, so that it reads as a circle. Needs three blocks from side to side and from bottom to top; smaller ones are ARCHED.")
    ROUND;

    /** What fills one block of the box around an opening. */
    enum Cell {
        OPEN,
        WALL,
        /** Stairs upside down, their tall side to the side of the opening they are on. */
        UPPER_STAIRS,
        LOWER_STAIRS
    }

    private static final int SMALLEST = 3;
    /** How many times the corners of a circle fit into its width. */
    private static final double CORNERS = 2.5;

    /** The shape an opening of this size can have. */
    OpeningShape fitting(int width, int height) {
        boolean fits = switch (this) {
            case SQUARE -> true;
            case ARCHED -> width > 1 && height > 1;
            case POINTED -> width >= SMALLEST && height >= (width - 1) / 2 + 2;
            case ROUND -> width >= SMALLEST && height >= SMALLEST;
        };
        return fits ? this : this == ARCHED ? SQUARE : ARCHED.fitting(width, height);
    }

    /** What is at a spot of an opening that has this shape, counted from its lower left block. */
    Cell cell(int across, int up, int width, int height) {
        int in = Math.min(across, width - 1 - across);
        int down = height - 1 - up;
        return switch (this) {
            case SQUARE -> Cell.OPEN;
            case ARCHED -> in == 0 && down == 0 ? Cell.UPPER_STAIRS : Cell.OPEN;
            case POINTED -> {
                int fromMiddle = (width - 1) / 2 - in;
                boolean tip = fromMiddle == 0 && width % 2 == 1;
                yield tip || fromMiddle < down ? Cell.OPEN : fromMiddle == down ? Cell.UPPER_STAIRS : Cell.WALL;
            }
            case ROUND -> {
                int corner = Math.max(1, (int) (Math.min(width, height) / CORNERS)) - 1;
                int fromCorner = in + Math.min(up, down);
                yield fromCorner > corner ? Cell.OPEN : fromCorner < corner ? Cell.WALL : up < down ? Cell.LOWER_STAIRS : Cell.UPPER_STAIRS;
            }
        };
    }

    /** Whether an opening of this shape fills the spot; stairs on its edge count as filled. */
    boolean covers(int across, int up, int width, int height) {
        return across >= 0 && across < width && up >= 0 && up < height && cell(across, up, width, height) != Cell.WALL;
    }
}
