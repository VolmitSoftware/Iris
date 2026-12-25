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
 * @param side    the side it leads out of
 * @param columns the columns of the opening, one deep
 * @param y       its lowest layer
 */
public record PieceDoor(BlockFace side, LayoutBounds columns, int y, int height, String kind) {
    /** The doorway of an object that is placed unturned. */
    public static PieceDoor of(IrisObjectDoor door, PieceSize size) {
        BlockFace side = door.getSide().face();
        int x = door.getPosition().getX() - size.width() / 2;
        int z = door.getPosition().getZ() - size.depth() / 2;
        int along = door.getWidth() - 1;
        LayoutBounds columns = side.stepX() == 0 ? new LayoutBounds(x, z, x + along, z) : new LayoutBounds(x, z, x, z + along);
        return new PieceDoor(side, columns, door.getPosition().getY(), door.getHeight(), door.getKind());
    }

    /** The doorway once the object's front, which faces south, faces {@code front}. */
    PieceDoor turned(BlockFace front) {
        LayoutBounds turned = switch (front) {
            case NORTH -> new LayoutBounds(-columns.maxX(), -columns.maxZ(), -columns.minX(), -columns.minZ());
            case EAST -> new LayoutBounds(columns.minZ(), -columns.maxX(), columns.maxZ(), -columns.minX());
            case WEST -> new LayoutBounds(-columns.maxZ(), columns.minX(), -columns.minZ(), columns.maxX());
            default -> columns;
        };
        return new PieceDoor(side.turned(front.quartersFrom(BlockFace.SOUTH)), turned, y, height, kind);
    }

    PieceDoor movedBy(int x, int y, int z) {
        return new PieceDoor(side, new LayoutBounds(columns.minX() + x, columns.minZ() + z, columns.maxX() + x, columns.maxZ() + z), this.y + y, height, kind);
    }

    /** Its columns moved so many blocks out of the object, or into it below 0. */
    LayoutBounds outward(int blocks) {
        int x = blocks * side.stepX();
        int z = blocks * side.stepZ();
        return new LayoutBounds(columns.minX() + x, columns.minZ() + z, columns.maxX() + x, columns.maxZ() + z);
    }

    int width() {
        return side.stepX() == 0 ? columns.width() : columns.depth();
    }

    int middleX() {
        return Math.floorDiv(columns.minX() + columns.maxX(), 2);
    }

    int middleZ() {
        return Math.floorDiv(columns.minZ() + columns.maxZ(), 2);
    }

    /** How many blocks lie between the opening and the outermost row of the object on its side. */
    int recess(LayoutBounds plot) {
        return switch (side) {
            case NORTH -> columns.minZ() - plot.minZ();
            case EAST -> plot.maxX() - columns.maxX();
            case WEST -> columns.minX() - plot.minX();
            default -> plot.maxZ() - columns.maxZ();
        };
    }

    /** Whether the two are of one kind and size, so that an object can go on where the other ends. */
    boolean matches(PieceDoor other) {
        return width() == other.width() && height == other.height && kind.equals(other.kind);
    }

    /** Whether the whole opening lies in an unturned object of this size. */
    public boolean isInside(PieceSize size) {
        return size.footprint(0, 0, BlockFace.SOUTH).contains(columns) && y >= 0 && y + height <= size.height();
    }

    /** Whether the two share a block, or lie behind each other on one side. */
    public boolean overlaps(PieceDoor other) {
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
