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

    private final Kind kind;
    private final DungeonRoom from;
    private final DungeonRoom to;
    private final List<Step> steps;
    private final Spread spread;
    private final int height;
    private final int shaftTop;
    private final double zone;
    private boolean railed;
    private boolean collapsed;
    private boolean doorFrom;
    private boolean doorTo;

    /**
     * @param from     null for the entrance
     * @param to       null for a dead end
     * @param steps    the middle line, never going up; the first column lies right outside the wall of {@code from}
     * @param shaftTop the ground over the first column when that is a shaft
     */
    DungeonLink(Kind kind, DungeonRoom from, DungeonRoom to, List<Step> steps, Spread spread, int height, int shaftTop, double zone) {
        this.kind = kind;
        this.from = from;
        this.to = to;
        this.steps = List.copyOf(steps);
        this.spread = spread;
        this.height = height;
        this.shaftTop = shaftTop;
        this.zone = zone;
    }

    /**
     * The space each straight stretch takes, with its walls, floor and ceiling.
     *
     * @param starts whether the first column lies at the wall of a room, so nothing is taken behind it
     * @param ends   whether the last one does
     */
    static List<LayoutBox> boxes(List<Step> steps, Spread spread, int height, boolean starts, boolean ends) {
        List<LayoutBox> boxes = new ArrayList<>();
        int extra = spread.margin() - 1;
        int first = 0;
        for (int index = 1; index <= steps.size(); index++) {
            if (index < steps.size() && steps.get(index).ahead() == steps.get(first).ahead() && steps.get(index).stair() == steps.get(first).stair()) {
                continue;
            }
            Step start = steps.get(first);
            Step last = steps.get(index - 1);
            LayoutBounds columns = spread.around(start.x(), start.z()).union(spread.around(last.x(), last.z())).grown(spread.margin());
            columns = starts && first == 0 ? cut(columns, start, start.ahead().opposite()) : columns;
            columns = ends && index == steps.size() ? cut(columns, last, last.ahead()) : columns;
            boxes.add(new LayoutBox(columns, last.floor() - (start.stair() ? 1 : 0), start.floor() + height + 1 + extra));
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
        List<LayoutBox> boxes = boxes(steps, spread, height, from != null, to != null);
        if (shaftTop != NO_SHAFT) {
            Step foot = steps.getFirst();
            boxes.add(new LayoutBox(spread.around(foot.x(), foot.z()).grown(spread.margin()), foot.floor(), Math.max(foot.floor(), shaftTop)));
        }
        return boxes;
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

    int height() {
        return height;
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
