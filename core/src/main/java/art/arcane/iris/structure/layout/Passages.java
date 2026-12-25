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
import art.arcane.iris.structure.layout.DungeonLink.Part;
import art.arcane.iris.structure.layout.DungeonLink.Step;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;

/** Leads from room to room through hand-built corridors and stairs, joined door to door. */
final class Passages {
    /** The longest way, in pieces. */
    static final int MOST = 12;

    private final DungeonDig dig;
    private final DungeonSetting set;
    private final DungeonMap map;
    private final RNG rng;
    private final JoinDraw draw;
    private final List<PieceDoor> openings;

    Passages(DungeonDig dig, DungeonSetting set, DungeonMap map, RNG rng) {
        this.dig = dig;
        this.set = set;
        this.map = map;
        this.rng = rng;
        this.draw = new JoinDraw(set.layout.getPassages(), set.context.pieces());
        this.openings = draw.openings();
    }

    boolean isEmpty() {
        return draw.isEmpty();
    }

    /**
     * A way to a new room, which is added nowhere yet; null when this try fits nothing.
     *
     * @param floor  the world height of the floor of the new room, or anything higher than the door for the same level
     * @param length how long the way is at least where it stays on its level, in blocks
     */
    DungeonLink lead(DungeonRoom from, RoomDoor exit, int floor, RoomDraw.Choice choice, boolean end, double zone, int length) {
        PieceDoor at = exit.listed() == null ? opening(from, exit.side()) : exit.listed();
        if (at == null) {
            return null;
        }
        LayoutBox wall = from.shell();
        List<Part> parts = new ArrayList<>();
        List<JoinDraw.Joined> drawn = new ArrayList<>();
        double between = (from.zone() + zone) / 2;
        int down = Math.max(0, at.y() - 1 - floor);
        int left = down > 0 ? 0 : length;
        DungeonRoom to = null;
        while (to == null && parts.size() < MOST) {
            Part part = join(from, at, wall, down, parts, drawn, between);
            if (part == null) {
                to = down == 0 && left > 0 && !parts.isEmpty() ? arrive(choice, at, wall, parts, end, zone) : null;
                break;
            }
            parts.add(part);
            PieceDoor in = part.piece().doors().get(part.in());
            at = part.piece().doors().get(part.out());
            wall = part.piece().box();
            down -= in.y() - at.y();
            left -= Math.abs(in.middleX() - at.middleX()) + Math.abs(in.middleZ() - at.middleZ()) + 1;
            to = down == 0 && left <= 0 ? arrive(choice, at, wall, parts, end, zone) : null;
        }
        if (to == null) {
            drawn.forEach(draw::takeBack);
            return null;
        }
        return DungeonLink.through(from, to, parts, between);
    }

    /** A door like that of some piece in the middle of a side, for a room that takes any. */
    private PieceDoor opening(DungeonRoom room, BlockFace side) {
        int width = (side.stepX() == 0 ? room.walls().width() : room.walls().depth()) - 2;
        List<PieceDoor> fitting = openings.stream().filter(door -> door.width() <= width).toList();
        if (fitting.isEmpty()) {
            return null;
        }
        PieceDoor like = fitting.get(rng.nextInt(fitting.size()));
        Spread spread = Spread.of(like.width(), false);
        LayoutBounds columns = spread.across(room.doorX(side, spread) - side.stepX(), room.doorZ(side, spread) - side.stepZ(), side);
        return new PieceDoor(side, columns, room.floor() + 1, like.height(), like.kind());
    }

    /** The next piece, going down where that is still needed. */
    private Part join(DungeonRoom from, PieceDoor at, LayoutBox wall, int down, List<Part> parts, List<JoinDraw.Joined> drawn, double zone) {
        for (boolean descends : down > 0 ? new boolean[]{true, false} : new boolean[]{false}) {
            JoinDraw.Joined next = draw.join(rng, zone, false, new JoinDraw.Exit(at, wall, at.side(), null),
                    (piece, through) -> exits(piece, through, down, descends, parts.size()).isEmpty() ? JoinRefusal.LAST_DOOR : refuses(piece, from, parts), JoinLog.NONE);
            if (next != null) {
                drawn.add(next);
                List<Integer> exits = exits(next.piece(), next.through(), down, descends, parts.size());
                return new Part(next.piece(), next.through(), exits.get(rng.nextInt(exits.size())));
            }
        }
        return null;
    }

    /** The doors from which the pieces that are left still reach the floor. */
    private List<Integer> exits(FittedPiece piece, int through, int down, boolean descends, int before) {
        List<Integer> exits = new ArrayList<>();
        for (int door = 0; door < piece.doors().size(); door++) {
            int drop = piece.doors().get(through).y() - piece.doors().get(door).y();
            if (door != through && drop >= (descends ? 1 : 0) && set.drops.reaches(down - drop, MOST - before - 1)) {
                exits.add(door);
            }
        }
        return exits;
    }

    private JoinRefusal refuses(FittedPiece piece, DungeonRoom from, List<Part> parts) {
        LayoutBox box = piece.box();
        boolean overlaps = parts.isEmpty() ? !map.isFree(box, 1, from) || box.intersects(from.shell(), 0)
                : !map.isFree(box, 1, null) || parts.stream().anyMatch(part -> part.piece().box().intersects(box, 0));
        return overlaps ? JoinRefusal.OVERLAP : !dig.isCovered(box) ? JoinRefusal.NO_COVER : box.minY() < set.lowest() ? JoinRefusal.TOO_DEEP : null;
    }

    /** The room behind the last door; null when it does not fit there. */
    private DungeonRoom arrive(RoomDraw.Choice choice, PieceDoor out, LayoutBox wall, List<Part> parts, boolean end, double zone) {
        DungeonRoom room = room(choice, out, wall, end, zone);
        if (room == null || !dig.isFree(room)) {
            return null;
        }
        for (Part part : parts) {
            boolean isLast = part == parts.getLast();
            if (part.piece().box().intersects(isLast ? room.shell() : room.box(), isLast ? 0 : 1)) {
                return null;
            }
        }
        return room;
    }

    private DungeonRoom room(RoomDraw.Choice choice, PieceDoor out, LayoutBox wall, boolean end, double zone) {
        List<PieceDoor> doors = choice.object() == null ? List.of() : set.context.pieces().doors(choice.object().key());
        if (doors.isEmpty()) {
            Spread spread = Spread.of(out.width(), false);
            LayoutBounds edge = out.outward(out.recess(wall));
            boolean isAlongX = out.side().stepX() == 0;
            return dig.room(choice, new Step(edge.minX() + (isAlongX ? spread.low() : 0), edge.minZ() + (isAlongX ? 0 : spread.low()), out.y() - 1, out.side(), false), spread, end, zone);
        }
        int first = rng.nextInt(doors.size());
        for (int index = 0; index < doors.size(); index++) {
            int through = (first + index) % doors.size();
            if (doors.get(through).matches(out)) {
                return DungeonRoom.fitted(FittedPiece.joined(choice.object(), doors, through, new JoinDraw.Exit(out, wall, out.side(), null), out.side()), through, out.y() - 1, out.side(), end, zone);
            }
        }
        return null;
    }
}
