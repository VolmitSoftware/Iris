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
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;

import java.util.Comparator;
import java.util.List;

/**
 * A doorway of an object, in blocks from where the object is placed: the middle of its lowest layer.
 *
 * @param side    the side it leads out of; the opening lies flat when that is up or down
 * @param columns the columns of the opening, one deep unless it lies flat
 * @param y       its lowest layer
 * @param height  its layers, one when it lies flat
 * @param leadsTo the kinds of door others may go on by; empty when nothing goes on from it
 * @param turns   whether what goes on up or down may be turned any way
 * @param cuts    whether it is opened when it is used and filled when it is not
 */
public record PieceDoor(BlockFace side, LayoutBounds columns, int y, int height, String kind, List<String> leadsTo, boolean turns, boolean cuts) {
    /** A doorway that leads to its own kind. */
    PieceDoor(BlockFace side, LayoutBounds columns, int y, int height, String kind) {
        this(side, columns, y, height, kind, List.of(kind), true, true);
    }

    /** The doorway of an object that is placed unturned. */
    public static PieceDoor of(IrisObjectDoor door, PieceSize size) {
        BlockFace side = door.getSide().face();
        int x = door.getPosition().getX() - size.width() / 2;
        int z = door.getPosition().getZ() - size.depth() / 2;
        int along = door.getWidth() - 1;
        LayoutBounds columns = side.isVertical() ? new LayoutBounds(x, z, x + along, z + door.getHeight() - 1)
                : side.stepX() == 0 ? new LayoutBounds(x, z, x + along, z) : new LayoutBounds(x, z, x, z + along);
        List<String> leadsTo = door.getLeadsTo().isEmpty() ? List.of(door.getKind())
                : door.getLeadsTo().stream().filter(kind -> !IrisObjectDoor.NOWHERE.equals(kind)).toList();
        return new PieceDoor(side, columns, door.getPosition().getY(), side.isVertical() ? 1 : door.getHeight(), door.getKind(), leadsTo, door.isTurns(), door.isCuts());
    }

    /** The doorway once the object's front, which faces south, faces {@code front}. */
    PieceDoor turned(BlockFace front) {
        LayoutBounds turned = switch (front) {
            case NORTH -> new LayoutBounds(-columns.maxX(), -columns.maxZ(), -columns.minX(), -columns.minZ());
            case EAST -> new LayoutBounds(columns.minZ(), -columns.maxX(), columns.maxZ(), -columns.minX());
            case WEST -> new LayoutBounds(-columns.maxZ(), columns.minX(), -columns.minZ(), columns.maxX());
            default -> columns;
        };
        return at(side.turned(front.quartersFrom(BlockFace.SOUTH)), turned, y);
    }

    PieceDoor movedBy(int x, int y, int z) {
        return at(side, new LayoutBounds(columns.minX() + x, columns.minZ() + z, columns.maxX() + x, columns.maxZ() + z), this.y + y);
    }

    private PieceDoor at(BlockFace side, LayoutBounds columns, int y) {
        return new PieceDoor(side, columns, y, height, kind, leadsTo, turns, cuts);
    }

    /** Whether it opens the top or the bottom of the object instead of a wall. */
    public boolean isFlat() {
        return side.isVertical();
    }

    /** Whether something may go on from it. */
    boolean leadsOn() {
        return !leadsTo.isEmpty();
    }

    /** The door moved so many blocks out of the object, or into it below 0. */
    PieceDoor movedOut(int blocks) {
        return movedBy(blocks * side.stepX(), blocks * side.stepY(), blocks * side.stepZ());
    }

    /** The columns of a door in a wall moved the same way. */
    LayoutBounds outward(int blocks) {
        return movedOut(blocks).columns;
    }

    /** From side to side in a wall, from west to east where it lies flat. */
    int width() {
        return side.stepX() == 0 ? columns.width() : columns.depth();
    }

    /** From its lowest to its highest block in a wall, from north to south where it lies flat. */
    int length() {
        return isFlat() ? columns.depth() : height;
    }

    int middleX() {
        return Math.floorDiv(columns.minX() + columns.maxX(), 2);
    }

    int middleZ() {
        return Math.floorDiv(columns.minZ() + columns.maxZ(), 2);
    }

    /** How many blocks lie between the opening and the outermost row or layer of the object on its side. */
    int recess(LayoutBox box) {
        return switch (side) {
            case UP -> box.maxY() - y;
            case DOWN -> y - box.minY();
            default -> recess(box.columns());
        };
    }

    /** The same for a door in a wall. */
    int recess(LayoutBounds plot) {
        return switch (side) {
            case NORTH -> columns.minZ() - plot.minZ();
            case EAST -> plot.maxX() - columns.maxX();
            case WEST -> columns.minX() - plot.minX();
            default -> plot.maxZ() - columns.maxZ();
        };
    }

    /** Whether the two are of one kind and size, on whatever side. */
    boolean isLike(PieceDoor other) {
        return width() == other.width() && length() == other.length() && kind.equals(other.kind) && isFlat() == other.isFlat();
    }

    /** Whether an object can go on by this door where the other ends, once it is turned the right way. */
    public boolean matches(PieceDoor exit) {
        if (isFlat() != exit.isFlat() || isFlat() && side != exit.side.opposite() || !exit.leadsTo.contains(kind)) {
            return false;
        }
        return width() == exit.width() && length() == exit.length() || isFlat() && width() == exit.length() && length() == exit.width();
    }

    /** Whether a door that lies flat covers the other one block by block. */
    boolean fills(PieceDoor exit) {
        return width() == exit.width() && length() == exit.length();
    }

    /** Whether the whole opening lies in an unturned object of this size. */
    public boolean isInside(PieceSize size) {
        return size.footprint(0, 0, BlockFace.SOUTH).contains(columns) && y >= 0 && y + height <= size.height();
    }

    /** Whether the two share a block, or lie behind each other on one side. */
    public boolean overlaps(PieceDoor other) {
        if (isFlat() && side == other.side) {
            return columns.intersects(other.columns, 0);
        }
        if (y > other.y + other.height - 1 || other.y > y + height - 1) {
            return false;
        }
        boolean isBehind = side == other.side && (side.stepX() == 0
                ? columns.minX() <= other.columns.maxX() && other.columns.minX() <= columns.maxX()
                : columns.minZ() <= other.columns.maxZ() && other.columns.minZ() <= columns.maxZ());
        return isBehind || columns.intersects(other.columns, 0);
    }

    /** The door in the front of an unturned object that lies nearest to {@code level}, then nearest to its middle; null when it has none there. */
    static PieceDoor front(List<PieceDoor> doors, int level) {
        return doors.stream().filter(door -> door.side == BlockFace.SOUTH)
                .min(Comparator.<PieceDoor>comparingInt(door -> Math.abs(door.y - level)).thenComparingInt(door -> Math.abs(door.middleX()))).orElse(null);
    }
}
