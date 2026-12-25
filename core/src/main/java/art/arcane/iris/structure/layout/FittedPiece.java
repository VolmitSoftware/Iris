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

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntBinaryOperator;

/** A hand-built object where a plan put it, with its doors in world positions and what became of each of them. */
final class FittedPiece {
    /** How far nothing is built before a way in, in blocks. */
    private static final int DOORSTEP = 4;
    /** How far the doors of a piece that follows the ground may lie above or below those they meet. */
    private static final int STEP = 1;

    private final PieceDraw.Option option;
    private final int x;
    private final int y;
    private final int z;
    private final BlockFace front;
    private final LayoutBounds columns;
    private final IntBinaryOperator land;
    private final List<PieceDoor> listed;
    private final boolean[] used;
    private List<PieceDoor> doors;
    private LayoutBox box;
    private LayoutBox doorstep;
    private Footing footing;
    private FittedPiece roof;

    /** What a piece of an assembly rests on. */
    enum Footing {
        /** Land that is levelled for it. */
        GROUND,
        /** The land as it is: each of its columns goes up and down with the ground. */
        FOLLOWS,
        /** Nothing but the piece it goes on from. */
        FREE,
        /** Rock on all sides. */
        BURIED
    }

    /** @param y the world height of its lowest layer */
    FittedPiece(PieceDraw.Option option, List<PieceDoor> listed, int x, int y, int z, BlockFace front) {
        this(option, listed, x, y, z, front, null);
    }

    /** @param land the ground of a column when each of the piece's columns takes its own; null keeps it in one piece */
    private FittedPiece(PieceDraw.Option option, List<PieceDoor> listed, int x, int y, int z, BlockFace front, IntBinaryOperator land) {
        this.option = option;
        this.x = x;
        this.y = y;
        this.z = z;
        this.front = front;
        this.land = land;
        this.columns = option.size().footprint(x, z, front);
        this.box = land == null ? new LayoutBox(columns, y, y + option.size().height() - 1) : null;
        this.listed = listed;
        this.used = new boolean[listed.size()];
    }

    /** An object whose columns go up and down with the ground, set down with its middle at the column. */
    static FittedPiece following(PieceDraw.Option option, List<PieceDoor> listed, int x, int z, BlockFace front, IntBinaryOperator land) {
        return new FittedPiece(option, listed, x, lowestLayer(option, land.applyAsInt(x, z)), z, front, land);
    }

    private static int lowestLayer(PieceDraw.Option option, int ground) {
        return ground + 1 - option.entry().getSink();
    }

    /**
     * The object turned and set down so that its door meets the one it goes on from, wall to wall or floor to ceiling.
     *
     * @param front the side its front faces; only looked at when the door lies flat
     */
    static FittedPiece joined(PieceDraw.Option option, List<PieceDoor> listed, int through, JoinDraw.Exit at, BlockFace front) {
        PieceDoor to = at.door();
        BlockFace facing = to.isFlat() ? front : front(listed.get(through), to.side());
        PieceDoor door = listed.get(through).turned(facing);
        int x = to.columns().minX() - door.columns().minX();
        int z = to.columns().minZ() - door.columns().minZ();
        return switch (to.side()) {
            case UP -> new FittedPiece(option, listed, x, at.box().maxY() + 1, z, facing);
            case DOWN -> new FittedPiece(option, listed, x, at.box().minY() - option.size().height(), z, facing);
            default -> against(option, listed, facing, to.side(), to.side().stepX() == 0 ? x : z, at.box().columns(), to.y() - door.y(),
                    option.entry().isFollowGround() ? at.land() : null);
        };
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
        return against(option, listed, front, out, (isAlongX ? x : z) - middle, new LayoutBounds(x, z, x, z), floor + 1 - door.y(), null);
    }

    /** The front an object needs for its door to face what one comes from, walking {@code out}. */
    private static BlockFace front(PieceDoor door, BlockFace out) {
        return BlockFace.SOUTH.turned(out.opposite().quartersFrom(door.side()));
    }

    /** @param wall what the object stands right against, on its {@code out} side */
    private static FittedPiece against(PieceDraw.Option option, List<PieceDoor> listed, BlockFace front, BlockFace out, int aside, LayoutBounds wall, int y,
                                       IntBinaryOperator land) {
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
        return land == null ? new FittedPiece(option, listed, x, y, z, front) : following(option, listed, x, z, front, land);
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

    LayoutBounds columns() {
        return columns;
    }

    /** All it may take of the world. One that follows the ground reaches from its lowest column to its highest. */
    LayoutBox box() {
        if (box == null) {
            int lowest = Integer.MAX_VALUE;
            int highest = Integer.MIN_VALUE;
            for (int column = columns.minX(); column <= columns.maxX(); column++) {
                for (int row = columns.minZ(); row <= columns.maxZ(); row++) {
                    int ground = land.applyAsInt(column, row);
                    lowest = Math.min(lowest, ground);
                    highest = Math.max(highest, ground);
                }
            }
            box = new LayoutBox(columns, lowestLayer(option, lowest), lowestLayer(option, highest) + option.size().height() - 1);
        }
        return box;
    }

    /** The world height of the ground it is meant to stand in. */
    int ground() {
        return y + option.entry().getSink() - 1;
    }

    boolean isFollowing() {
        return land != null;
    }

    Footing footing() {
        return footing;
    }

    void rest(Footing footing) {
        this.footing = footing;
    }

    /** Whether it stands on the land, levelled for it or not. */
    boolean isOnLand() {
        return footing == Footing.GROUND || footing == Footing.FOLLOWS;
    }

    /** Tells which piece on the surface lies right over it. */
    void cover(FittedPiece roof) {
        this.roof = roof;
    }

    /** The columns the piece on the surface right over it keeps covered; null when there is none. */
    LayoutBounds covered() {
        return roof == null ? null : roof.columns;
    }

    /** Its doors in world positions. Most pieces that are tried never get to be asked. */
    List<PieceDoor> doors() {
        if (doors == null) {
            List<PieceDoor> moved = new ArrayList<>(listed.size());
            for (PieceDoor door : listed) {
                PieceDoor turned = door.turned(front);
                moved.add(turned.movedBy(x, land == null ? y : lowestLayer(option, land.applyAsInt(x + turned.middleX(), z + turned.middleZ())), z));
            }
            doors = List.copyOf(moved);
        }
        return doors;
    }

    /** Whether one could go on from it, having come in by a door. */
    boolean leadsOn(int through) {
        for (int door = 0; door < listed.size(); door++) {
            if (door != through && listed.get(door).leadsOn()) {
                return true;
            }
        }
        return false;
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
        PieceDoor door = doors().get(index);
        int near = door.recess(columns) + 1;
        doorstep = new LayoutBox(door.outward(near).union(door.outward(near + DOORSTEP - 1)), ground() + 1, Math.max(ground() + 1, door.y() + door.height() - 1));
    }

    /**
     * The door in the front of an object one enters by when its lowest {@code sink} layers go into the ground; null when
     * it has none over that, or that one stays as saved and needs nobody to keep it open.
     */
    static PieceDoor wayIn(List<PieceDoor> listed, int sink) {
        PieceDoor way = PieceDoor.front(listed, sink);
        return way == null || way.y() < sink - 1 || !way.cuts() ? null : way;
    }

    /** The space before the way in that stays free; null when it has no such door. */
    LayoutBox doorstep() {
        return doorstep;
    }

    /** The lowest of the doors in its walls; the lowest layer when it has none there. */
    int lowestDoor() {
        return doors().stream().filter(door -> !door.isFlat()).mapToInt(PieceDoor::y).min().orElse(y);
    }

    /** The world height of the floor one stands on in it. */
    int floor() {
        return listed.stream().allMatch(PieceDoor::isFlat) ? y : lowestDoor() - 1;
    }

    /** Whether the two doors lie against each other, wall to wall or floor to ceiling, are of one size and one leads to the other. */
    boolean meets(int door, FittedPiece other, int otherDoor) {
        PieceDoor one = doors().get(door);
        PieceDoor two = other.doors().get(otherDoor);
        BlockFace side = one.side();
        if (two.side() != side.opposite() || one.columns().width() != two.columns().width() || one.columns().depth() != two.columns().depth() || one.height() != two.height()
                || !one.leadsTo().contains(two.kind()) && !two.leadsTo().contains(one.kind())) {
            return false;
        }
        boolean isInLine = side.stepX() != 0 || one.columns().minX() == two.columns().minX();
        isInLine &= side.stepZ() != 0 || one.columns().minZ() == two.columns().minZ();
        isInLine &= side.isVertical() || Math.abs(one.y() - two.y()) <= (isFollowing() || other.isFollowing() ? STEP : 0);
        return isInLine && switch (side) {
            case UP -> box().maxY() + 1 == other.box().minY();
            case DOWN -> box().minY() - 1 == other.box().maxY();
            case EAST -> columns.maxX() + 1 == other.columns.minX();
            case WEST -> columns.minX() - 1 == other.columns.maxX();
            case SOUTH -> columns.maxZ() + 1 == other.columns.minZ();
            case NORTH -> columns.minZ() - 1 == other.columns.maxZ();
        };
    }
}
