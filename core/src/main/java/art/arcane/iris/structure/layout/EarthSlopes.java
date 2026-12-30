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
 * gently, with an uneven edge. It rises and falls a block per block at most, and faster only where it would not meet a hillside otherwise.
 */
final class EarthSlopes {
    /** How far a bank runs out at most, in blocks. */
    private static final int REACH = 24;
    /** Over how many blocks a bank makes up for its height where there is room. */
    private static final int LENGTH = 12;
    /** How far out two banks still meet each other where the land has met one of them already. */
    private static final int NEAR = 4;
    /** How far ahead the land is looked at to see where it leads. */
    private static final int AHEAD = 3;
    /** From how many blocks of fall per block on a hillside is a cliff, which no bank runs down. */
    private static final double CLIFF = 2D;
    /** How much more than the land a bank falls per block where it runs out. */
    private static final double GENTLE = 0.35D;
    /** How much gentler a bank is in some places than in others, and how large those are. */
    private static final double UNEVEN = 0.7D;
    private static final int PATCH = 3;
    /** How deep the dents in a level bank are, how large, and how far out they get that deep. A bank of a block per block has none. */
    private static final double DENT = 3D;
    private static final int DENT_SIZE = 6;
    private static final double DENT_AWAY = 6D;
    /** How many blocks of a walled foundation a high bank leaves in sight. */
    private static final int FOUNDATION = 2;
    /** How many columns between two pads are too few for a bank from each. */
    private static final int GAP = 3;
    private static final int UNIT = 64;
    private static final int UNKNOWN = Integer.MIN_VALUE;
    private static final double DIAGONAL = Math.sqrt(2);

    private final LayoutDraft draft;
    private final GroundWorks ground;
    private final LayoutTerrain terrain;
    private final LayoutBounds reach;
    private final LongOpenHashSet loose;
    private final LayoutNoise noise;
    private final boolean isWalled;
    private final LayoutBounds area;
    private final int[] land;
    private final boolean[] open;

    /**
     * @param loose    the shaped columns whose height may still change
     * @param isWalled whether a wall holds the ground objects stand on
     */
    EarthSlopes(LayoutDraft draft, GroundWorks ground, LayoutTerrain terrain, LayoutBounds reach, LongOpenHashSet loose, LayoutNoise noise, boolean isWalled) {
        this.draft = draft;
        this.ground = ground;
        this.terrain = terrain;
        this.reach = reach;
        this.loose = loose;
        this.noise = noise;
        this.isWalled = isWalled;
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
        Bank cut = new Bank(-1, cliff, null);
        Bank fill = new Bank(1, cliff, cut);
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

    /** Whether the column's ground is shaped and stays as it is. */
    private boolean isPad(int index) {
        GroundColumn column = open[index] || !reach.contains(x(index), z(index)) ? null : ground.at(x(index), z(index));
        return column != null && column.kind() == Kind.GROUND;
    }

    /** The column's ground before any bank reaches it. */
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
        /** What is dug off the land before these banks are laid on it; null for nothing. */
        private final Bank dug;
        /** The height each column is held at, in parts of a block and turned over for a cut. */
        private final int[] height = new int[land.length];
        private final float[] away = new float[land.length];
        /** How far the bank falls per block at the column. */
        private final float[] pace = new float[land.length];
        /** Whether the bank has met the land on its way to the column. From there it falls with the land, which may drop away again. */
        private final boolean[] met = new boolean[land.length];
        /** How far the ground a bank starts at lies from the land. */
        private final int[] moved = new int[land.length];
        private final LongHeapPriorityQueue next = new LongHeapPriorityQueue();

        private Bank(int side, int cliff, Bank dug) {
            this.side = side;
            this.cliff = cliff;
            this.dug = dug;
            Arrays.fill(height, UNKNOWN);
            ground.forEach((key, column) -> {
                int index = index(GroundWorks.x(key), GroundWorks.z(key));
                if (isPad(index)) {
                    start(index, column.y());
                }
            });
            ground.forEach((key, column) -> {
                int index = index(GroundWorks.x(key), GroundWorks.z(key));
                if (isPad(index)) {
                    closeGap(index, area.depth());
                    closeGap(index, 1);
                }
            });
            while (!next.isEmpty()) {
                long first = next.dequeueLong();
                int index = (int) first;
                if (-(int) (first >> 32) == height[index]) {
                    spread(index);
                }
            }
            for (int index = 0; index < height.length; index++) {
                if (away[index] > 0) {
                    double level = Math.min(1, away[index] / DENT_AWAY) * Math.max(0, 1 - pace[index]);
                    height[index] -= (int) (DENT * UNIT * level * noise.smooth(x(index), z(index), DENT_SIZE));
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

        /** Fills the columns between a pad and the next one along x or z up to the lower of them when they are too few for two banks. */
        private void closeGap(int from, int stride) {
            int width = 0;
            while (width <= GAP && open[from + (width + 1) * stride]) {
                width++;
            }
            int other = from + (width + 1) * stride;
            if (width == 0 || width > GAP || !isPad(other)) {
                return;
            }
            int least = Math.min(side * ground.at(x(from), z(from)).y(), side * ground.at(x(other), z(other)).y());
            for (int column = 1; column <= width; column++) {
                int index = from + column * stride;
                if (least * UNIT > height[index] && !terrain.isWater(x(index), z(index))) {
                    height[index] = least * UNIT;
                    away[index] = 1;
                    moved[index] = Math.abs(side * least - land(index));
                    enqueue(index);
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
                int natural = side * below(to) * UNIT;
                double falls = step(from, to, beside, length);
                int reached = height[from] - (int) Math.round(falls * UNIT);
                boolean hasMet = met[from] || reached - natural < UNIT / 2;
                reached = hasMet ? Math.min(reached, natural) : reached;
                if (reached <= height[to] || reached - natural > (long) (cliff + (long) moved[from]) * UNIT || hasMet && away[from] >= NEAR) {
                    continue;
                }
                height[to] = reached;
                met[to] = hasMet;
                away[to] = (float) (away[from] + length);
                pace[to] = (float) (falls / length);
                moved[to] = moved[from];
                enqueue(to);
            }
        }

        /** How far the bank falls from one column to the next. */
        private double step(int from, int to, int[] beside, double length) {
            double over = Math.max(0, (double) height[from] / UNIT - side * below(to));
            boolean first = away[from] == 0;
            if (first && isPaved(from)) {
                return 0;
            }
            double falls = Math.clamp(side * (below(to) - below(to + AHEAD * (beside[0] * area.depth() + beside[1]))) / (AHEAD * length), 0, CLIFF);
            // What it takes to meet the land in time.
            double needed = falls + over / Math.max(1, REACH - away[from]);
            double gentler = 1 - UNEVEN * noise.patch(x(to), z(to), PATCH);
            double steep = Math.min(1, falls + gentler * (GENTLE + over / Math.max(1, LENGTH - away[from])));
            double step = (needed > 1 ? Math.max(needed, falls + GENTLE) : Math.max(steep, needed)) * length;
            return first && isWalled && side > 0 && draft.isOccupied(x(from), z(from)) ? Math.max(step, Math.min(FOUNDATION, over / 2)) : step;
        }

        /** The height of the land these banks lie on. */
        private int below(int index) {
            return dug == null || dug.height[index] == UNKNOWN ? land(index) : Math.min(land(index), Math.floorDiv(UNIT / 2 - dug.height[index], UNIT));
        }

        private boolean isPaved(int index) {
            GroundColumn column = ground.at(x(index), z(index));
            return column != null && column.surface().top() != null;
        }
    }
}
