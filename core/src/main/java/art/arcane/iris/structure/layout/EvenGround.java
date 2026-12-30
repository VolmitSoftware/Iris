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

import art.arcane.iris.structure.layout.GroundColumn.Kind;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.Arrays;

/** Evens out the ground of a draft: no single column stands up or lies low, and a path lies level with what is beside it. */
final class EvenGround {
    /** How far around shaped ground single columns are evened out, in blocks. */
    private static final int BUMP_REACH = 4;
    private static final int PASSES = 8;
    /** How many columns a hollow or a hump on a path may have to be taken out. */
    private static final int HOLLOW = 48;
    private static final int HOLLOW_PASSES = 3;
    /** How far from a path the ground is brought to its height, in blocks. */
    private static final int BED_REACH = 8;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final LayoutDraft draft;
    private final GroundWorks ground;
    private final LayoutTerrain terrain;
    private final LayoutBounds reach;
    private final LongOpenHashSet ways;

    EvenGround(LayoutDraft draft, GroundWorks ground, LayoutTerrain terrain, LayoutBounds reach, LongOpenHashSet ways) {
        this.draft = draft;
        this.ground = ground;
        this.terrain = terrain;
        this.reach = reach;
        this.ways = ways;
    }

    /** Takes away the bumps and holes of a single column, on shaped ground and on the land close to it. */
    void removeBumps() {
        LongLinkedOpenHashSet near = new LongLinkedOpenHashSet();
        ground.forEach((key, column) -> near.add(key.longValue()));
        LongArrayList edge = new LongArrayList(near);
        for (int distance = 0; distance < BUMP_REACH; distance++) {
            LongArrayList next = new LongArrayList();
            for (int index = 0; index < edge.size(); index++) {
                for (int[] side : SIDES) {
                    long beside = beside(edge.getLong(index), side);
                    if (near.add(beside)) {
                        next.add(beside);
                    }
                }
            }
            edge = next;
        }
        boolean moved = true;
        for (int pass = 0; pass < PASSES && moved; pass++) {
            moved = false;
            for (LongIterator columns = near.iterator(); columns.hasNext(); ) {
                long key = columns.nextLong();
                moved |= removeBump(GroundWorks.x(key), GroundWorks.z(key));
            }
        }
    }

    /** Moves a column that stands over or lies under all four beside it to the nearest of them; open land under three of them already. */
    private boolean removeBump(int x, int z) {
        if (!isFree(x, z)) {
            return false;
        }
        GroundColumn column = ground.at(x, z);
        int[] beside = new int[SIDES.length];
        for (int side = 0; side < beside.length; side++) {
            int besideX = x + SIDES[side][0];
            int besideZ = z + SIDES[side][1];
            beside[side] = Math.max(draft.ground(besideX, besideZ), terrain.waterSurface(besideX, besideZ));
        }
        Arrays.sort(beside);
        boolean open = !draft.isWay(x, z) && (column == null || column.surface().top() == null && column.fence() == null);
        int y = draft.ground(x, z);
        int even = y > beside[3] ? beside[3] : y < beside[0] ? beside[0]
                : open && y > beside[2] && beside[3] - beside[2] <= 1 ? beside[2]
                : open && y < beside[1] && beside[1] - beside[0] <= 1 ? beside[1] : y;
        return even != y && move(x, z, even);
    }

    /**
     * Moves the columns of the slopes by a block where that takes away more of the steps of two blocks and more than it makes.
     *
     * @param made the columns that were shaped on purpose, which stay
     */
    void easeSteps(LongOpenHashSet made) {
        LongArrayList slopes = new LongArrayList();
        ground.forEach((key, column) -> {
            if (!made.contains(key.longValue()) && column.kind() == Kind.GROUND && column.fence() == null) {
                slopes.add(key.longValue());
            }
        });
        boolean moved = true;
        for (int pass = 0; pass < PASSES && moved; pass++) {
            moved = false;
            for (int index = 0; index < slopes.size(); index++) {
                moved |= easeStep(GroundWorks.x(slopes.getLong(index)), GroundWorks.z(slopes.getLong(index)));
            }
        }
    }

    private boolean easeStep(int x, int z) {
        int y = draft.ground(x, z);
        int steps = steps(x, z, y);
        if (steps == 0 || terrain.isWater(x, z) || !ground.raised(x, z).isEmpty()) {
            return false;
        }
        int higher = steps(x, z, y + 1);
        int lower = steps(x, z, y - 1);
        return Math.min(higher, lower) < steps && move(x, z, higher < lower ? y + 1 : y - 1);
    }

    /** How much the steps to the four columns beside it would exceed one block, with the column at a height. */
    private int steps(int x, int z, int y) {
        int steps = 0;
        for (int[] side : SIDES) {
            steps += Math.max(0, Math.abs(draft.ground(x + side[0], z + side[1]) - y) - 1);
        }
        return steps;
    }

    /**
     * Fills the hollows a path would drop into, takes down the humps it would climb over and its tall steps, and brings the ground on both sides
     * to its height. From there shaped ground rises or falls a block per column; other ground is left to the {@link EarthSlopes}.
     */
    void bedWays() {
        boolean filled = true;
        for (int pass = 0; pass < HOLLOW_PASSES && filled; pass++) {
            filled = fillHollows();
        }
        easeWays();
        LongOpenHashSet laid = new LongOpenHashSet();
        LongArrayList front = new LongArrayList();
        for (long way : ways.toLongArray()) {
            GroundColumn column = ground.at(GroundWorks.x(way), GroundWorks.z(way));
            if (column == null || column.kind() == Kind.GROUND) {
                laid.add(way);
                front.add(way);
            }
        }
        for (int distance = 1; distance <= BED_REACH && !front.isEmpty(); distance++) {
            front = bed(front, laid, distance == 1 ? 0 : 1);
        }
    }

    /**
     * Brings the free columns beside some others to their height.
     *
     * @param step how much higher or lower they may be
     * @return the ones that had to move
     */
    private LongArrayList bed(LongArrayList front, LongOpenHashSet laid, int step) {
        LongLinkedOpenHashSet next = new LongLinkedOpenHashSet();
        for (int index = 0; index < front.size(); index++) {
            for (int[] side : SIDES) {
                long beside = beside(front.getLong(index), side);
                int x = GroundWorks.x(beside);
                int z = GroundWorks.z(beside);
                if (!laid.contains(beside) && isFree(x, z) && (step == 0 || draft.isHeld(x, z))) {
                    next.add(beside);
                }
            }
        }
        LongArrayList moved = new LongArrayList();
        LongArrayList heights = new LongArrayList();
        for (LongIterator columns = next.iterator(); columns.hasNext(); ) {
            long key = columns.nextLong();
            int y = draft.ground(GroundWorks.x(key), GroundWorks.z(key));
            int bedded = bedded(key, y, laid, step);
            if (bedded != y) {
                moved.add(key);
                heights.add(bedded);
            }
        }
        for (int index = 0; index < moved.size(); index++) {
            move(GroundWorks.x(moved.getLong(index)), GroundWorks.z(moved.getLong(index)), (int) heights.getLong(index));
        }
        laid.addAll(next);
        return moved;
    }

    private int bedded(long key, int y, LongOpenHashSet laid, int step) {
        int lowest = Integer.MIN_VALUE;
        int highest = Integer.MAX_VALUE;
        for (int[] side : SIDES) {
            long beside = beside(key, side);
            int x = GroundWorks.x(beside);
            int z = GroundWorks.z(beside);
            boolean held = !laid.contains(beside);
            if (held && !(draft.isHeld(x, z) && draft.isOccupied(x, z)) && ground.raised(x, z).isEmpty()) {
                continue;
            }
            lowest = Math.max(lowest, draft.ground(x, z) - (held ? 1 : step));
            highest = Math.min(highest, draft.ground(x, z) + (held ? 1 : step));
        }
        return lowest <= highest ? Math.clamp(y, lowest, highest) : Math.floorDiv(lowest + highest, 2);
    }

    /** Lowers a path until it nowhere rises more than a block from one column to the next. */
    private void easeWays() {
        LongArrayList open = new LongArrayList(ways);
        while (!open.isEmpty()) {
            long key = open.removeLong(open.size() - 1);
            int next = draft.ground(GroundWorks.x(key), GroundWorks.z(key)) + 1;
            for (int[] side : SIDES) {
                long beside = beside(key, side);
                int x = GroundWorks.x(beside);
                int z = GroundWorks.z(beside);
                if (ways.contains(beside) && isFree(x, z) && draft.ground(x, z) > next && move(x, z, next)) {
                    open.add(beside);
                }
            }
        }
    }

    private boolean fillHollows() {
        LongOpenHashSet seen = new LongOpenHashSet();
        boolean filled = false;
        for (long way : ways.toLongArray()) {
            filled |= !seen.contains(way) && fillHollow(way, seen);
        }
        return filled;
    }

    /** Levels the columns of one height around a path's with the nearest one beside them, when all of those are higher or all are lower. */
    private boolean fillHollow(long way, LongOpenHashSet seen) {
        int y = draft.ground(GroundWorks.x(way), GroundWorks.z(way));
        LongLinkedOpenHashSet flat = new LongLinkedOpenHashSet();
        LongArrayList open = new LongArrayList();
        open.add(way);
        flat.add(way);
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        boolean free = true;
        while (free && !open.isEmpty()) {
            long key = open.removeLong(open.size() - 1);
            seen.add(key);
            free = flat.size() <= HOLLOW && isFree(GroundWorks.x(key), GroundWorks.z(key));
            for (int[] side : SIDES) {
                long beside = beside(key, side);
                int height = Math.max(draft.ground(GroundWorks.x(beside), GroundWorks.z(beside)), terrain.waterSurface(GroundWorks.x(beside), GroundWorks.z(beside)));
                if (height != y) {
                    lowest = Math.min(lowest, height);
                    highest = Math.max(highest, height);
                } else if (flat.add(beside)) {
                    open.add(beside);
                }
            }
        }
        if (!free || lowest <= y && highest >= y) {
            return false;
        }
        int level = lowest > y ? lowest : highest;
        flat.forEach(key -> move(GroundWorks.x(key), GroundWorks.z(key), level));
        return true;
    }

    /** Whether nothing holds the column at its height. */
    private boolean isFree(int x, int z) {
        if (!reach.contains(x, z) || draft.isOccupied(x, z) || draft.isDeck(x, z) || terrain.isWater(x, z) || !ground.raised(x, z).isEmpty()) {
            return false;
        }
        GroundColumn column = ground.at(x, z);
        return column == null || column.fence() == null;
    }

    private boolean move(int x, int z, int y) {
        GroundColumn column = ground.at(x, z);
        int before = draft.ground(x, z);
        draft.shape(x, z, column == null ? new GroundColumn(y, Kind.GROUND, GroundSurface.NATURAL, 0)
                : new GroundColumn(y, column.kind(), column.surface(), column.headroom(), column.fence()));
        return draft.ground(x, z) != before;
    }

    private static long beside(long key, int[] side) {
        return GroundWorks.key(GroundWorks.x(key) + side[0], GroundWorks.z(key) + side[1]);
    }
}
