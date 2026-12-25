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

import java.util.List;

/** A hand-built object where a plan put it, with its doors in world positions and what became of each of them. */
final class FittedPiece {
    /** How far nothing is built before a way in, in blocks. */
    private static final int DOORSTEP = 4;

    private final PieceDraw.Option option;
    private final int x;
    private final int y;
    private final int z;
    private final BlockFace front;
    private final LayoutBox box;
    private final List<PieceDoor> doors;
    private final boolean[] used;
    private LayoutBox doorstep;

    /** @param y the world height of its lowest layer */
    FittedPiece(PieceDraw.Option option, List<PieceDoor> listed, int x, int y, int z, BlockFace front) {
        this.option = option;
        this.x = x;
        this.y = y;
        this.z = z;
        this.front = front;
        this.box = new LayoutBox(option.size().footprint(x, z, front), y, y + option.size().height() - 1);
        this.doors = listed.stream().map(door -> door.turned(front).movedBy(x, y, z)).toList();
        this.used = new boolean[doors.size()];
    }

    /** The object turned and set down so that its door meets the one it goes on from, wall to wall. */
    static FittedPiece joined(PieceDraw.Option option, List<PieceDoor> listed, int through, PieceDoor to, LayoutBounds wall) {
        BlockFace front = front(listed.get(through), to.side());
        PieceDoor door = listed.get(through).turned(front);
        boolean isAlongX = to.side().stepX() == 0;
        int aside = isAlongX ? to.columns().minX() - door.columns().minX() : to.columns().minZ() - door.columns().minZ();
        return against(option, listed, front, to.side(), aside, wall, to.y() - door.y());
    }

    /**
     * The object turned and set down so that its door lies in line with a corridor that ends at a column.
     *
     * @param out   the way the corridor runs
     * @param floor the world height of the corridor's floor
     */
    static FittedPiece entered(PieceDraw.Option option, List<PieceDoor> listed, int through, int x, int z, int floor, BlockFace out, Spread spread) {
        BlockFace front = front(listed.get(through), out);
        PieceDoor door = listed.get(through).turned(front);
        boolean isAlongX = out.stepX() == 0;
        LayoutBounds columns = door.columns();
        int middle = Math.floorDiv((isAlongX ? columns.minX() + columns.maxX() : columns.minZ() + columns.maxZ()) + spread.low() - spread.high(), 2);
        return against(option, listed, front, out, (isAlongX ? x : z) - middle, new LayoutBounds(x, z, x, z), floor + 1 - door.y());
    }

    /** The front an object needs for its door to face what one comes from, walking {@code out}. */
    private static BlockFace front(PieceDoor door, BlockFace out) {
        return BlockFace.SOUTH.turned(out.opposite().quartersFrom(door.side()));
    }

    /** @param wall what the object stands right against, on its {@code out} side */
    private static FittedPiece against(PieceDraw.Option option, List<PieceDoor> listed, BlockFace front, BlockFace out, int aside, LayoutBounds wall, int y) {
        PieceSize size = option.size();
        LayoutBounds around = size.footprint(0, 0, front);
        int x = switch (out) {
            case EAST -> wall.maxX() + 1 - around.minX();
            case WEST -> wall.minX() - 1 - around.maxX();
            default -> aside;
        };
        int z = switch (out) {
            case SOUTH -> wall.maxZ() + 1 - around.minZ();
            case NORTH -> wall.minZ() - 1 - around.maxZ();
            default -> aside;
        };
        return new FittedPiece(option, listed, x, y, z, front);
    }

    PieceDraw.Option option() {
        return option;
    }

    int x() {
        return x;
    }

    int y() {
        return y;
    }

    int z() {
        return z;
    }

    BlockFace front() {
        return front;
    }

    LayoutBox box() {
        return box;
    }

    /** The world height of the ground it is meant to stand in. */
    int ground() {
        return y + option.entry().getSink() - 1;
    }

    List<PieceDoor> doors() {
        return doors;
    }

    /** Whether something goes on behind the door, so it is opened instead of filled. */
    boolean isUsed(int door) {
        return used[door];
    }

    void use(int door) {
        used[door] = true;
    }

    /**
     * Makes the door in its front the way in from the open, unless that lies in the ground.
     *
     * @param listed its doors as listed for the object
     */
    void enter(List<PieceDoor> listed) {
        PieceDoor way = wayIn(listed, option.entry().getSink());
        if (way == null) {
            return;
        }
        int index = listed.indexOf(way);
        used[index] = true;
        PieceDoor door = doors.get(index);
        int near = door.recess(box.columns()) + 1;
        doorstep = new LayoutBox(door.outward(near).union(door.outward(near + DOORSTEP - 1)), ground() + 1, Math.max(ground() + 1, door.y() + door.height() - 1));
    }

    /** The door in the front of an object one enters by when its lowest {@code sink} layers go into the ground; null when it has none over that. */
    static PieceDoor wayIn(List<PieceDoor> listed, int sink) {
        PieceDoor way = PieceDoor.front(listed, sink);
        return way == null || way.y() < sink - 1 ? null : way;
    }

    /** The space before the way in that stays free; null when it has no such door. */
    LayoutBox doorstep() {
        return doorstep;
    }

    /** The lowest of its doors; the lowest layer when it has none. */
    int lowestDoor() {
        return doors.stream().mapToInt(PieceDoor::y).min().orElse(y);
    }

    /** Whether the two doors lie against each other, wall to wall, and are alike. */
    boolean meets(int door, FittedPiece other, int otherDoor) {
        PieceDoor one = doors.get(door);
        PieceDoor two = other.doors.get(otherDoor);
        BlockFace side = one.side();
        if (two.side() != side.opposite() || one.y() != two.y() || !one.matches(two)) {
            return false;
        }
        LayoutBounds walls = box.columns();
        LayoutBounds against = other.box.columns();
        return switch (side) {
            case EAST -> walls.maxX() + 1 == against.minX();
            case WEST -> walls.minX() - 1 == against.maxX();
            case SOUTH -> walls.maxZ() + 1 == against.minZ();
            default -> walls.minZ() - 1 == against.maxZ();
        } && (side.stepX() == 0 ? one.columns().minX() == two.columns().minX() : one.columns().minZ() == two.columns().minZ());
    }
}
