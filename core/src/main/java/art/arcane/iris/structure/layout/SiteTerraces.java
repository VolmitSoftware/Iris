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

import java.util.Arrays;

/**
 * The heights of a LEVEL site: one for all of it, or one for every terrace it steps down through on the way to its entrance.
 *
 * @param edges  how far ahead of the middle each terrace ends, from the far end on; one fewer than there are levels
 * @param levels the height of each, never lower than the next
 * @param cut    the most any of the land is dug away or built up
 */
record SiteTerraces(double[] edges, int[] levels, int cut) {
    /** The tallest step between two terraces. */
    private static final int MAX_STEP = 6;
    /** What another terrace costs against one more block dug away. */
    private static final double TERRACE_COST = 0.7D;

    int level(double ahead) {
        int terrace = 0;
        while (terrace < edges.length && ahead > edges[terrace]) {
            terrace++;
        }
        return levels[terrace];
    }

    /**
     * The terraces that move the least land.
     *
     * @param rows   the land, one row for each block from the far end to the entrance
     * @param breaks where a terrace may end, ascending
     * @param most   how many terraces there may be
     */
    static SiteTerraces of(Rows rows, double[] breaks, int most) {
        Split split = new Split(rows, breaks, Math.min(most, breaks.length + 1));
        SiteTerraces best = null;
        for (int count = 1; count <= split.most; count++) {
            SiteTerraces found = split.into(count);
            if (found != null && (best == null || found.cost() < best.cost())) {
                best = found;
            }
        }
        return best;
    }

    double cost() {
        return cut + TERRACE_COST * edges.length;
    }

    /**
     * All terraces there could be: each lies between two of the ends, which are the far end of the site, the breaks and the
     * entrance. For every one of them it knows how much land has to be moved from there to the entrance at least.
     */
    private static final class Split {
        private static final int NEVER = Integer.MAX_VALUE;

        private final double[] breaks;
        private final int most;
        private final int ends;
        private final int[] levels;
        private final int[] cuts;
        /** The least cut of a terrace and the ones after it, by how many follow and the terrace. */
        private final int[][] least;

        private Split(Rows rows, double[] breaks, int most) {
            this.breaks = breaks;
            this.most = most;
            this.ends = breaks.length + 2;
            this.levels = new int[ends * ends];
            this.cuts = new int[ends * ends];
            for (int from = 0; from < ends - 1; from++) {
                measure(rows, from);
            }
            this.least = new int[most][];
            for (int following = 0; following < most; following++) {
                least[following] = following(following);
            }
        }

        private int row(Rows rows, int end) {
            return end == 0 ? 0 : end == ends - 1 ? rows.lowest.length : (int) Math.floor(breaks[end - 1]) + rows.along + 1;
        }

        /** The level and the cut of every terrace that starts at an end. */
        private void measure(Rows rows, int from) {
            int lowest = Integer.MAX_VALUE;
            int highest = Integer.MIN_VALUE;
            int water = Integer.MIN_VALUE;
            for (int to = from + 1; to < ends; to++) {
                for (int row = row(rows, to - 1); row < row(rows, to); row++) {
                    lowest = Math.min(lowest, rows.lowest[row]);
                    highest = Math.max(highest, rows.highest[row]);
                    water = Math.max(water, rows.water[row]);
                }
                int terrace = from * ends + to;
                levels[terrace] = lowest > highest ? 0 : Math.max(water, Math.floorDiv(lowest + highest, 2));
                cuts[terrace] = lowest > highest ? NEVER : Math.max(highest - levels[terrace], levels[terrace] - lowest);
            }
        }

        private int[] following(int count) {
            int[] found = new int[ends * ends];
            Arrays.fill(found, NEVER);
            for (int from = 0; from < ends - 1; from++) {
                if (count == 0) {
                    found[from * ends + ends - 1] = cuts[from * ends + ends - 1];
                }
                for (int to = from + 1; to < ends - 1 && count > 0; to++) {
                    int terrace = from * ends + to;
                    for (int next = to + 1; next < ends && cuts[terrace] != NEVER; next++) {
                        if (stepsDown(terrace, to * ends + next)) {
                            found[terrace] = Math.min(found[terrace], Math.max(cuts[terrace], least[count - 1][to * ends + next]));
                        }
                    }
                }
            }
            return found;
        }

        /** Whether the second of two terraces lies lower than the first, but not too far. */
        private boolean stepsDown(int terrace, int next) {
            return levels[next] < levels[terrace] && levels[terrace] - levels[next] <= MAX_STEP;
        }

        /** The terraces of the least cut, ending as far back as they can; null when the land has none. */
        private SiteTerraces into(int count) {
            int cut = Arrays.stream(least[count - 1], 0, ends).min().orElse(NEVER);
            if (cut == NEVER) {
                return null;
            }
            double[] edges = new double[count - 1];
            int[] heights = new int[count];
            int terrace = -1;
            int from = 0;
            for (int index = 0; index < count; index++) {
                int to = from + 1;
                while (least[count - 1 - index][from * ends + to] > cut || terrace >= 0 && !stepsDown(terrace, from * ends + to)) {
                    to++;
                }
                terrace = from * ends + to;
                heights[index] = levels[terrace];
                if (index < edges.length) {
                    edges[index] = breaks[to - 1];
                }
                from = to;
            }
            return new SiteTerraces(edges, heights, cut);
        }
    }

    /** How high the land lies across a site, by how far ahead of its middle. */
    static final class Rows {
        private final int along;
        private final int[] lowest;
        private final int[] highest;
        private final int[] water;

        Rows(int along) {
            this.along = along;
            this.lowest = new int[2 * along + 1];
            this.highest = new int[2 * along + 1];
            this.water = new int[2 * along + 1];
            Arrays.fill(lowest, Integer.MAX_VALUE);
            Arrays.fill(highest, Integer.MIN_VALUE);
            Arrays.fill(water, Integer.MIN_VALUE);
        }

        void land(int ahead, int height) {
            lowest[ahead + along] = Math.min(lowest[ahead + along], height);
            highest[ahead + along] = Math.max(highest[ahead + along], height);
        }

        void water(int ahead, int surface) {
            water[ahead + along] = Math.max(water[ahead + along], surface);
        }
    }
}
