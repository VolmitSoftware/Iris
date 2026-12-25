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
import java.util.ArrayList;
import java.util.List;

/** A corridor, a stair or a shaft, from one room to another. */
final class DungeonLink {
    /** What {@link #shaftTop()} returns for a link that is no shaft. */
    static final int NO_SHAFT = Integer.MIN_VALUE;
    /** Rows before each end of a CANAL that have no channel. */
    private static final int CANAL_END = 2;
    /** One row in this many of a CANAL is a bridge. */
    private static final int BRIDGES = 9;

    enum Kind {
        /** The way down from the surface; it starts at no room. */
        ENTRANCE,
        /** Part of the only way to some room, so it stays open. */
        WAY,
        /** Joins rooms that are connected without it. */
        LOOP,
        /** Leads nowhere since it fell in. */
        DEAD_END
    }

    /**
     * One column of the middle line.
     *
     * @param floor the world height of the floor block, or of the stair
     * @param ahead the way the line got here
     */
    record Step(int x, int z, int floor, BlockFace ahead, boolean stair) {
    }

    /**
     * A hand-built piece of a way.
     *
     * @param in  which of its doors one comes in through
     * @param out which one leads on
     */
    record Part(FittedPiece piece, int in, int out) {
        private PieceDoor entry() {
            return piece.doors().get(in);
        }

        private PieceDoor exit() {
            return piece.doors().get(out);
        }

        /** The middle of a door where it meets what is before it. */
        private Step step(PieceDoor door, BlockFace ahead) {
            LayoutBounds edge = door.outward(door.recess(piece.box().columns()));
            Spread spread = Spread.of(door.width(), false);
            boolean isAlongX = door.side().stepX() == 0;
            return new Step(edge.minX() + (isAlongX ? spread.low() : 0), edge.minZ() + (isAlongX ? 0 : spread.low()), door.y() - 1, ahead, false);
        }
    }

    private final Kind kind;
    private final DungeonRoom from;
    private final DungeonRoom to;
    private final List<Step> steps;
    private final CorridorKind corridor;
    private final Spread spread;
    private final int height;
    private final int shaftTop;
    private final double zone;
    private final Chasm chasm;
    /** What it leads through in place of a corridor; empty for one that is dug. */
    private final List<Part> parts;
    /** How it meets the room it leads to. */
    private final Spread arrival;
    private final int arrivalHeight;
    private boolean railed;
    private boolean collapsed;
    private boolean doorFrom;
    private boolean doorTo;

    /**
     * @param from     null for the entrance
     * @param to       null for a dead end
     * @param steps    the middle line, never going up; the first column lies right outside the wall of {@code from}
     * @param shaftTop the ground over the first column when that is a shaft
     * @param chasm    the cleft it crosses; null for none
     */
    DungeonLink(Kind kind, DungeonRoom from, DungeonRoom to, List<Step> steps, CorridorKind corridor, int shaftTop, double zone, Chasm chasm) {
        this.kind = kind;
        this.from = from;
        this.to = to;
        this.steps = List.copyOf(steps);
        this.corridor = corridor;
        this.spread = corridor.spread();
        this.height = corridor.height();
        this.shaftTop = shaftTop;
        this.zone = zone;
        this.chasm = chasm;
        this.parts = List.of();
        this.arrival = spread;
        this.arrivalHeight = height;
    }

    private DungeonLink(DungeonRoom from, DungeonRoom to, List<Part> parts, List<Step> steps, double zone) {
        PieceDoor first = parts.getFirst().entry();
        PieceDoor last = parts.getLast().exit();
        this.kind = Kind.WAY;
        this.from = from;
        this.to = to;
        this.steps = steps;
        this.spread = Spread.of(first.width(), false);
        this.height = first.height();
        this.corridor = new CorridorKind(new IrisDungeonCorridor(), DungeonCorridorStyle.VAULT, spread, height);
        this.shaftTop = NO_SHAFT;
        this.zone = zone;
        this.chasm = null;
        this.parts = List.copyOf(parts);
        this.arrival = Spread.of(last.width(), false);
        this.arrivalHeight = last.height();
    }

    /** A way through hand-built pieces, whose doors are open from now on. Its steps are the middles of those doors. */
    static DungeonLink through(DungeonRoom from, DungeonRoom to, List<Part> parts, double zone) {
        List<Step> steps = new ArrayList<>();
        for (Part part : parts) {
            part.piece.use(part.in);
            part.piece.use(part.out);
            steps.add(part.step(part.entry(), part.entry().side().opposite()));
            steps.add(part.step(part.exit(), part.exit().side()));
        }
        return new DungeonLink(from, to, parts, List.copyOf(steps), zone);
    }

    /**
     * The space each straight stretch takes, with its walls, floor and ceiling.
     *
     * @param starts whether the first column lies at the wall of a room, so nothing is taken behind it
     * @param ends   whether the last one does
     */
    static List<LayoutBox> boxes(List<Step> steps, CorridorKind corridor, boolean starts, boolean ends) {
        Spread spread = corridor.spread();
        List<LayoutBox> boxes = new ArrayList<>();
        int extra = spread.margin() - 1;
        int first = 0;
        for (int index = 1; index <= steps.size(); index++) {
            if (index < steps.size() && steps.get(index).ahead() == steps.get(first).ahead() && steps.get(index).stair() == steps.get(first).stair()) {
                continue;
            }
            Step start = steps.get(first);
            Step last = steps.get(index - 1);
            LayoutBounds columns = spread.around(start.x(), start.z());
            for (Step step : steps.subList(first, index)) {
                columns = columns.union(spread.around(step.x(), step.z()));
            }
            columns = columns.grown(spread.margin());
            columns = starts && first == 0 ? cut(columns, start, start.ahead().opposite()) : columns;
            columns = ends && index == steps.size() ? cut(columns, last, last.ahead()) : columns;
            boxes.add(new LayoutBox(columns, last.floor() - (start.stair() ? 1 : corridor.below()), start.floor() + corridor.height() + 1 + extra));
            first = index;
        }
        return boxes;
    }

    /** The columns up to and with the one of the step. */
    private static LayoutBounds cut(LayoutBounds columns, Step at, BlockFace side) {
        return new LayoutBounds(side.stepX() < 0 ? at.x() : columns.minX(), side.stepZ() < 0 ? at.z() : columns.minZ(),
                side.stepX() > 0 ? at.x() : columns.maxX(), side.stepZ() > 0 ? at.z() : columns.maxZ());
    }

    List<LayoutBox> boxes() {
        if (!parts.isEmpty()) {
            return parts.stream().map(part -> part.piece.box()).toList();
        }
        List<LayoutBox> boxes = boxes(steps, corridor, from != null, to != null);
        if (shaftTop != NO_SHAFT) {
            Step foot = steps.getFirst();
            boxes.add(new LayoutBox(spread.around(foot.x(), foot.z()).grown(spread.margin()), foot.floor(), Math.max(foot.floor(), shaftTop)));
        }
        if (chasm != null) {
            boxes.add(chasm.box());
        }
        return boxes;
    }

    /** Which of the {@link #boxes} meets the room it leads to. */
    int arrival() {
        return boxes().size() - 1 - (isShaft() ? 1 : 0) - (chasm == null ? 0 : 1);
    }

    boolean isCorner(int index) {
        return index + 1 < steps.size() && steps.get(index + 1).ahead() != steps.get(index).ahead();
    }

    /** The columns one step takes: a row, a square where the corridor turns, or a wider row where it strays to a side. */
    LayoutBounds columns(int index) {
        return columns(index, spread);
    }

    private LayoutBounds columns(int index, Spread wide) {
        Step step = steps.get(index);
        if (isCorner(index)) {
            return wide.around(step.x(), step.z());
        }
        LayoutBounds row = wide.across(step.x(), step.z(), step.ahead());
        if (index == 0 || steps.get(index - 1).ahead() != step.ahead()) {
            return row;
        }
        Step before = steps.get(index - 1);
        return row.union(wide.across(before.x() + step.ahead().stepX(), before.z() + step.ahead().stepZ(), step.ahead()));
    }

    /** How far a column is off the middle of the corridor at a step, all around where it turns. */
    double off(int index, int x, int z) {
        Step step = steps.get(index);
        double middle = (spread.high() - spread.low()) / 2D;
        double offX = Math.abs(x - step.x() - middle);
        double offZ = Math.abs(z - step.z() - middle);
        if (isCorner(index)) {
            return Math.hypot(offX, offZ);
        }
        boolean onX = step.ahead().stepX() == 0;
        double off = onX ? offX : offZ;
        if (index == 0 || steps.get(index - 1).ahead() != step.ahead()) {
            return off;
        }
        Step before = steps.get(index - 1);
        return Math.min(off, onX ? Math.abs(x - before.x() - middle) : Math.abs(z - before.z() - middle));
    }

    /** The filled columns of a CANAL at a step, bridges among them; null where the floor goes from wall to wall. */
    LayoutBounds channel(int index) {
        return corridor.isCanal() && index >= CANAL_END && index < steps.size() - CANAL_END ? columns(index, corridor.channel()) : null;
    }

    /** Whether one gets over the channel of a CANAL at the step. */
    boolean isBridge(int index) {
        int turn = spread.high() + 1;
        for (int near = Math.max(0, index - turn); near <= Math.min(steps.size() - 1, index + turn); near++) {
            if (isCorner(near)) {
                return false;
            }
        }
        return corridor.isCanal() && index % BRIDGES == BRIDGES / 2;
    }

    CorridorKind corridor() {
        return corridor;
    }

    /** The cleft it crosses; null for none. */
    Chasm chasm() {
        return chasm;
    }

    /** Whether it is out over the cleft at a step. */
    boolean isInCleft(int index) {
        return chasm != null && chasm.isAt(index);
    }

    /** Whether two stretches that do not follow each other take the same space. */
    boolean crossesItself() {
        int apart = 2 * spread.stretch();
        for (int one = 0; one < steps.size(); one++) {
            LayoutBox box = box(steps.get(one));
            for (int other = one + apart; other < steps.size(); other++) {
                if (box.intersects(box(steps.get(other)), 0)) {
                    return true;
                }
            }
        }
        return false;
    }

    private LayoutBox box(Step step) {
        return new LayoutBox(spread.around(step.x(), step.z()).grown(spread.margin()), step.floor() - (step.stair() ? 1 : 0), step.floor() + height + spread.margin());
    }

    Kind kind() {
        return kind;
    }

    DungeonRoom from() {
        return from;
    }

    DungeonRoom to() {
        return to;
    }

    List<Step> steps() {
        return steps;
    }

    Spread spread() {
        return spread;
    }

    /** How it meets a room at one of its ends. */
    Spread spread(DungeonRoom room) {
        return room == to ? arrival : spread;
    }

    int height() {
        return height;
    }

    int height(DungeonRoom room) {
        return room == to ? arrivalHeight : height;
    }

    /** The hand-built pieces it leads through, from room to room; empty for one that is dug. */
    List<Part> parts() {
        return parts;
    }

    int shaftTop() {
        return shaftTop;
    }

    double zone() {
        return zone;
    }

    /** The columns that are open to the sky or to the object over the way in. Only an entrance has them. */
    LayoutBounds opening() {
        Step first = steps.getFirst();
        Step last = steps.get(Math.min(height, steps.size() - 1));
        return isShaft() ? spread.around(first.x(), first.z())
                : spread.across(first.x(), first.z(), first.ahead()).union(spread.across(last.x(), last.z(), first.ahead()));
    }

    boolean joins(DungeonRoom one, DungeonRoom other) {
        return from == one && to == other || from == other && to == one;
    }

    boolean isShaft() {
        return shaftTop != NO_SHAFT;
    }

    boolean isFlat() {
        return steps.stream().noneMatch(Step::stair);
    }

    boolean isRailed() {
        return railed;
    }

    void railed(boolean laid) {
        railed = laid;
    }

    /** Whether it fell in and nobody gets through. */
    boolean isCollapsed() {
        return collapsed;
    }

    void collapse() {
        collapsed = true;
    }

    /** Whether the opening to the room it starts or ends at has a door. */
    boolean hasDoor(boolean atStart) {
        return atStart ? doorFrom : doorTo;
    }

    void doors(boolean atStart, boolean atEnd) {
        doorFrom = atStart;
        doorTo = atEnd;
    }
}
