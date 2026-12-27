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
import it.unimi.dsi.fastutil.longs.LongHeapPriorityQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.Arrays;

/**
 * Slopes the land around the shaped ground of a draft up or down to it. The bank is steepest where it is highest and runs out
 * gently, keeps up with a hillside that falls away under it, and has an uneven edge.
 */
final class EarthSlopes {
    /** How far a bank runs out at most, in blocks. */
    private static final int REACH = 12;
    /** How far out two banks still meet each other where the land has met one of them already. */
    private static final int NEAR = 4;
    /** How far ahead the land is looked at to see where it leads. */
    private static final int AHEAD = 3;
    /** How much a bank falls per block where it runs out. */
    private static final double GENTLE = 0.35D;
    private static final double UNEVEN = 0.4D;
    private static final int PATCH = 3;
    /** How many blocks of a foundation a high bank leaves in sight. */
    private static final int FOUNDATION = 2;
    /** After how many blocks a bank that has not met the land yet may get a block steeper. */
    private static final int STEEPER = 6;
    private static final int UNIT = 64;
    private static final int UNKNOWN = Integer.MIN_VALUE;
    private static final double DIAGONAL = Math.sqrt(2);

    private final LayoutDraft draft;
    private final GroundWorks ground;
    private final LayoutTerrain terrain;
    private final LayoutBounds reach;
    private final LongOpenHashSet loose;
    private final LayoutNoise noise;
    private final LayoutBounds area;
    private final int[] land;
    private final boolean[] open;

    /** @param loose the shaped columns whose height may still change */
    EarthSlopes(LayoutDraft draft, GroundWorks ground, LayoutTerrain terrain, LayoutBounds reach, LongOpenHashSet loose, LayoutNoise noise) {
        this.draft = draft;
        this.ground = ground;
        this.terrain = terrain;
        this.reach = reach;
        this.loose = loose;
        this.noise = noise;
        this.area = ground.bounds().grown(REACH + AHEAD + 2);
        this.land = new int[area.width() * area.depth()];
        this.open = new boolean[land.length];
        Arrays.fill(land, UNKNOWN);
        for (int index = 0; index < open.length; index++) {
            open[index] = reach.contains(x(index), z(index));
        }
        ground.forEach((key, column) -> open[index(GroundWorks.x(key), GroundWorks.z(key))] &= loose.contains(key.longValue()));
    }

    /** @param cliff how much further the land may get from a bank than it is from the ground that bank starts at */
    void lay(int cliff) {
        Bank fill = new Bank(1, cliff);
        Bank cut = new Bank(-1, cliff);
        for (int index = 0; index < land.length; index++) {
            if (!open[index] || fill.height[index] == UNKNOWN && cut.height[index] == UNKNOWN) {
                continue;
            }
            int natural = land(index);
            int lowest = fill.height[index] == UNKNOWN ? UNKNOWN : fill.height[index];
            int highest = cut.height[index] == UNKNOWN ? Integer.MAX_VALUE : -cut.height[index];
            int y = Math.floorDiv((lowest <= highest ? Math.clamp(natural * UNIT, lowest, highest) : Math.floorDiv(lowest + highest, 2)) + UNIT / 2, UNIT);
            if (y != natural) {
                move(x(index), z(index), y);
            }
        }
    }

    private void move(int x, int z, int y) {
        GroundColumn column = ground.at(x, z);
        draft.shape(x, z, column == null ? new GroundColumn(y, Kind.GROUND, GroundSurface.NATURAL, 0)
                : new GroundColumn(y, column.kind(), column.surface(), column.headroom(), column.fence()));
    }

    private int index(int x, int z) {
        return (x - area.minX()) * area.depth() + z - area.minZ();
    }

    private int x(int index) {
        return area.minX() + index / area.depth();
    }

    private int z(int index) {
        return area.minZ() + index % area.depth();
    }

    private int land(int index) {
        if (land[index] == UNKNOWN) {
            GroundColumn planned = open[index] ? ground.at(x(index), z(index)) : null;
            land[index] = planned == null ? terrain.ground(x(index), z(index)) : planned.y();
        }
        return land[index];
    }

    /** The banks on one side of the land: those that fill it up, or those that cut into it, which are the same upside down. */
    private final class Bank {
        private final int side;
        private final int cliff;
        /** The height each column is held at, in parts of a block and turned over for a cut. */
        private final int[] height = new int[land.length];
        private final float[] away = new float[land.length];
        /** How far the ground a bank starts at lies from the land. */
        private final int[] moved = new int[land.length];
        private final LongHeapPriorityQueue next = new LongHeapPriorityQueue();

        private Bank(int side, int cliff) {
            this.side = side;
            this.cliff = cliff;
            Arrays.fill(height, UNKNOWN);
            ground.forEach((key, column) -> {
                int index = index(GroundWorks.x(key), GroundWorks.z(key));
                if (!open[index] && column.kind() == Kind.GROUND && reach.contains(x(index), z(index))) {
                    start(index, column.y());
                }
            });
            while (!next.isEmpty()) {
                long first = next.dequeueLong();
                int index = (int) first;
                if (-(int) (first >> 32) == height[index]) {
                    spread(index);
                }
            }
        }

        private void start(int index, int y) {
            for (int[] beside : LayoutDraft.BESIDE) {
                if (open[index + beside[0] * area.depth() + beside[1]]) {
                    height[index] = side * y * UNIT;
                    moved[index] = Math.abs(y - land(index));
                    enqueue(index);
                    return;
                }
            }
        }

        private void enqueue(int index) {
            next.enqueue((long) -height[index] << 32 | index);
        }

        private void spread(int from) {
            if (away[from] >= REACH) {
                return;
            }
            for (int[] beside : LayoutDraft.BESIDE) {
                int to = from + beside[0] * area.depth() + beside[1];
                if (!open[to] || terrain.isWater(x(to), z(to))) {
                    continue;
                }
                double length = beside[0] != 0 && beside[1] != 0 ? DIAGONAL : 1;
                int reached = height[from] - (int) Math.round(step(from, to, beside, length) * UNIT);
                int over = reached - side * land(to) * UNIT;
                if (reached <= height[to] || over > (long) (cliff + (long) moved[from]) * UNIT || over <= 0 && away[from] >= NEAR) {
                    continue;
                }
                height[to] = reached;
                away[to] = (float) (away[from] + length);
                moved[to] = moved[from];
                enqueue(to);
            }
        }

        /** How far the bank falls from one column to the next. */
        private double step(int from, int to, int[] beside, double length) {
            double over = Math.max(0, (double) height[from] / UNIT - side * land(to));
            boolean first = away[from] == 0;
            if (first && isPaved(from)) {
                return 0;
            }
            double falls = side * (land(to) - land(to + AHEAD * (beside[0] * area.depth() + beside[1]))) / (AHEAD * length);
            double most = 1 + (int) (away[from] / STEEPER);
            double steep = Math.clamp(GENTLE + over / Math.max(1, REACH - away[from]) + Math.max(0, falls), GENTLE, most);
            double rough = 1 - UNEVEN + 2 * UNEVEN * noise.patch(x(to), z(to), PATCH);
            double step = Math.min(most, steep * rough) * length;
            return first && side > 0 && draft.isOccupied(x(from), z(from)) ? Math.max(step, Math.min(FOUNDATION, over / 2)) : step;
        }

        private boolean isPaved(int index) {
            GroundColumn column = ground.at(x(index), z(index));
            return column != null && column.surface().top() != null;
        }
    }
}
