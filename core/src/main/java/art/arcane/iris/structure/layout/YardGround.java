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

import art.arcane.iris.structure.layout.CompoundYard.Use;

import java.util.Arrays;
import java.util.List;

/** The heights of the ground inside a compound: evened out, level under every building, and nowhere steeper than a step per block. */
final class YardGround {
    private static final int SMOOTH_PASSES = 4;
    /** How much of a slope is left in a yard that is evened out. The rest is dug off uphill and filled in behind the wall downhill. */
    private static final double SLOPE_LEFT = 0.5D;
    private static final int MAX_MOVED = 6;
    private static final int FAR = 1 << 20;

    private final CompoundYard yard;
    private final LayoutBounds area;
    private final int depth;
    private final double[] even;
    private final int[] heights;
    /** The number of the fixed height every column has; 0 where the land decides. */
    private final int[] levels;
    private int fixed;

    YardGround(CompoundYard yard, SiteGround ground) {
        this.yard = yard;
        this.area = yard.area();
        this.depth = area.depth();
        this.heights = new int[area.width() * depth];
        this.levels = new int[heights.length];
        this.even = switch (ground) {
            case FOLLOW, KEEP -> natural();
            case SMOOTH -> evened(natural());
            case LEVEL -> levelled(natural());
        };
        for (int index = 0; index < heights.length; index++) {
            heights[index] = (int) Math.round(even[index]);
        }
    }

    private int index(int x, int z) {
        return (x - area.minX()) * depth + z - area.minZ();
    }

    private boolean isYard(int index) {
        Use use = yard.use(area.minX() + index / depth, area.minZ() + index % depth);
        return use != Use.OUTSIDE && use != Use.WET;
    }

    private double[] natural() {
        double[] natural = new double[heights.length];
        for (int index = 0; index < natural.length; index++) {
            natural[index] = yard.natural(area.minX() + index / depth, area.minZ() + index % depth);
        }
        return natural;
    }

    private double[] evened(double[] natural) {
        double[] evened = natural;
        for (int pass = 0; pass < SMOOTH_PASSES; pass++) {
            evened = SitePlanner.averaged(SitePlanner.averaged(evened, area.width(), depth, depth), area.width(), depth, 1);
        }
        double sum = 0;
        int columns = 0;
        for (int index = 0; index < evened.length; index++) {
            sum += isYard(index) ? evened[index] : 0;
            columns += isYard(index) ? 1 : 0;
        }
        double middle = columns == 0 ? 0 : sum / columns;
        double[] moved = new double[evened.length];
        for (int index = 0; index < evened.length; index++) {
            moved[index] = Math.clamp(middle + (evened[index] - middle) * SLOPE_LEFT, natural[index] - MAX_MOVED, natural[index] + MAX_MOVED);
        }
        return moved;
    }

    private double[] levelled(double[] natural) {
        double[] sorted = new double[natural.length];
        int columns = 0;
        for (int index = 0; index < natural.length; index++) {
            if (isYard(index)) {
                sorted[columns++] = natural[index];
            }
        }
        Arrays.sort(sorted, 0, columns);
        double[] level = new double[natural.length];
        Arrays.fill(level, columns == 0 ? 0 : sorted[columns / 2]);
        return level;
    }

    int at(int x, int z) {
        return heights[index(x, z)];
    }

    /** The height that levels the columns with the least digging. */
    int level(LayoutBounds columns) {
        double[] sorted = new double[columns.width() * columns.depth()];
        int index = 0;
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                sorted[index++] = even[index(x, z)];
            }
        }
        Arrays.sort(sorted);
        return (int) Math.round(sorted[sorted.length / 2]);
    }

    /** Holds some columns at one height that {@link #settle} may still change; the ground around them comes to meet it. */
    void fix(int y, List<LayoutBounds> columns) {
        fixed++;
        for (LayoutBounds part : columns) {
            for (int x = Math.max(area.minX(), part.minX()); x <= Math.min(area.maxX(), part.maxX()); x++) {
                for (int z = Math.max(area.minZ(), part.minZ()); z <= Math.min(area.maxZ(), part.maxZ()); z++) {
                    heights[index(x, z)] = y;
                    levels[index(x, z)] = fixed;
                }
            }
        }
    }

    /**
     * Brings every column within a step of the ones beside it. Where the land drops further between two fixed heights than
     * one can climb on the way, both give way.
     *
     * @param gate columns with a fixed height that stays as it is
     */
    void settle(LayoutBounds gate) {
        int entrance = at(gate.minX(), gate.minZ());
        int[] away = new int[heights.length];
        Arrays.fill(away, FAR);
        for (int index = 0; index < away.length; index++) {
            away[index] = levels[index] == levels[index(gate.minX(), gate.minZ())] ? 0 : FAR;
        }
        spread(away);
        int[] near = new int[heights.length];
        for (int index = 0; index < near.length; index++) {
            near[index] = Math.clamp(heights[index], entrance - away[index], entrance + away[index]);
        }
        int[][] range = range(near);
        for (int index = 0; index < heights.length; index++) {
            heights[index] = levels[index] > 0 && isYard(index) ? Math.floorDiv(range[0][index] + range[1][index], 2) : heights[index];
        }
        range = range(heights);
        for (int index = 0; index < heights.length; index++) {
            heights[index] = isYard(index) ? Math.clamp(heights[index], range[0][index], range[1][index]) : heights[index];
        }
        spread(heights);
    }

    /** The lowest and the highest every column can be to stay within a step per block of all fixed ones. */
    private int[][] range(int[] values) {
        int[] lowest = new int[values.length];
        int[] highest = new int[values.length];
        for (int index = 0; index < values.length; index++) {
            lowest[index] = levels[index] > 0 ? -values[index] : FAR;
            highest[index] = levels[index] > 0 ? values[index] : FAR;
        }
        spread(lowest);
        spread(highest);
        return new int[][]{Arrays.stream(lowest).map(low -> -low).toArray(), highest};
    }

    /** Lowers every column to at most one more than each one beside it, and all of one fixed height alike. */
    private void spread(int[] values) {
        boolean changed = true;
        for (int pass = 0; changed; pass++) {
            changed = false;
            for (int step = 0; step < values.length; step++) {
                int index = pass % 2 == 0 ? step : values.length - 1 - step;
                if (!isYard(index)) {
                    continue;
                }
                int least = Integer.MAX_VALUE;
                if (index >= depth && isYard(index - depth)) {
                    least = Math.min(least, values[index - depth]);
                }
                if (index + depth < values.length && isYard(index + depth)) {
                    least = Math.min(least, values[index + depth]);
                }
                if (index % depth > 0 && isYard(index - 1)) {
                    least = Math.min(least, values[index - 1]);
                }
                if (index % depth < depth - 1 && isYard(index + 1)) {
                    least = Math.min(least, values[index + 1]);
                }
                if (least < Integer.MAX_VALUE && values[index] > least + 1) {
                    values[index] = least + 1;
                    changed = true;
                }
            }
            int[] level = new int[fixed + 1];
            Arrays.fill(level, FAR);
            for (int index = 0; index < values.length; index++) {
                level[levels[index]] = Math.min(level[levels[index]], values[index]);
            }
            for (int index = 0; index < values.length; index++) {
                if (levels[index] > 0 && values[index] > level[levels[index]]) {
                    values[index] = level[levels[index]];
                    changed = true;
                }
            }
        }
    }
}
