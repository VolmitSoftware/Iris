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

package art.arcane.iris.generation.procedural;

import java.util.Locale;

/** The six sides of a block; the lower-cased name is the block state property value that faces that way. */
public enum BlockFace {
    UP(0, 1, 0),
    DOWN(0, -1, 0),
    NORTH(0, 0, -1),
    SOUTH(0, 0, 1),
    EAST(1, 0, 0),
    WEST(-1, 0, 0);

    private static final BlockFace[] CLOCKWISE = {NORTH, EAST, SOUTH, WEST};

    private final int stepX;
    private final int stepY;
    private final int stepZ;

    BlockFace(int stepX, int stepY, int stepZ) {
        this.stepX = stepX;
        this.stepY = stepY;
        this.stepZ = stepZ;
    }

    public int stepX() {
        return stepX;
    }

    public int stepY() {
        return stepY;
    }

    public int stepZ() {
        return stepZ;
    }

    public boolean isVertical() {
        return stepY != 0;
    }

    public BlockFace opposite() {
        return switch (this) {
            case UP -> DOWN;
            case DOWN -> UP;
            case NORTH -> SOUTH;
            case SOUTH -> NORTH;
            case EAST -> WEST;
            case WEST -> EAST;
        };
    }

    /** This side after {@code quarters} clockwise quarter turns seen from above; up and down stay. */
    public BlockFace turned(int quarters) {
        if (isVertical()) {
            return this;
        }
        int index = switch (this) {
            case NORTH -> 0;
            case EAST -> 1;
            case SOUTH -> 2;
            default -> 3;
        };
        return CLOCKWISE[Math.floorMod(index + quarters, CLOCKWISE.length)];
    }

    /** This side with left and right swapped: east is west, the others stay. */
    public BlockFace mirrored() {
        return this == EAST || this == WEST ? opposite() : this;
    }

    /** The clockwise quarter turns seen from above that bring {@code from} to this side; both are horizontal. */
    public int quartersFrom(BlockFace from) {
        for (int quarters = 0; quarters < CLOCKWISE.length; quarters++) {
            if (from.turned(quarters) == this) {
                return quarters;
            }
        }
        throw new IllegalArgumentException("No quarter turn from " + from + " to " + this);
    }

    /** As a block state writes it, like {@code north}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
