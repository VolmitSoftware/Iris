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

package art.arcane.iris.generation.procedural.built;

import java.util.List;
import java.util.TreeSet;

/**
 * The grid the posts of a building stand on. Both sides of a wing and every floor that stands straight over the ground floor
 * share it, so posts, windows and inside walls line up.
 */
final class BayLines {
    private final TreeSet<Integer> xLines = new TreeSet<>();
    private final TreeSet<Integer> zLines = new TreeSet<>();

    private BayLines() {
    }

    /** For a floor without posts. */
    static BayLines none() {
        return new BayLines();
    }

    /** @param bay blocks of wall wanted between two posts */
    static BayLines of(BuildingFootprint footprint, List<BuildingWing> wings, int bay) {
        BayLines lines = none();
        if (footprint == BuildingFootprint.ROUND) {
            return lines;
        }
        TreeSet<Integer> xEdges = new TreeSet<>();
        TreeSet<Integer> zEdges = new TreeSet<>();
        for (BuildingWing wing : wings) {
            xEdges.add(wing.minX());
            xEdges.add(wing.maxX());
            zEdges.add(wing.minZ());
            zEdges.add(wing.maxZ());
        }
        divide(xEdges, bay, lines.xLines);
        divide(zEdges, bay, lines.zLines);
        return lines;
    }

    private static void divide(TreeSet<Integer> edges, int bay, TreeSet<Integer> lines) {
        lines.addAll(edges);
        Integer from = null;
        for (int to : edges) {
            if (from != null) {
                int between = to - from - 1;
                int bays = bayCount(between, bay);
                int wall = between - (bays - 1);
                int at = from;
                for (int index = 0; index < bays - 1; index++) {
                    at += width(wall, bays, index) + 1;
                    lines.add(at);
                }
            }
            from = to;
        }
    }

    /** The bays that come closest to the wanted width and can be laid out the same from both ends. */
    private static int bayCount(int between, int bay) {
        int best = 1;
        double bestScore = Double.MAX_VALUE;
        for (int bays = 1; bays * 2 - 1 <= between; bays++) {
            int wall = between - (bays - 1);
            boolean even = wall % bays == 0 || bays % 2 == 1 && (wall % bays) % 2 == 1 || (wall % bays) % 2 == 0;
            double score = Math.abs(wall / (double) bays - bay) + (even ? 0 : 1.5);
            if (score < bestScore) {
                bestScore = score;
                best = bays;
            }
        }
        return best;
    }

    /** The width of one bay; the blocks left over go to the middle bay first, then to bays the same way in from both ends. */
    private static int width(int wall, int bays, int index) {
        int base = wall / bays;
        int left = wall % bays;
        boolean middle = bays % 2 == 1 && index == bays / 2;
        if (left % 2 == 1 && bays % 2 == 1) {
            if (middle) {
                return base + 1;
            }
            left--;
        }
        int fromEnd = Math.min(index, bays - 1 - index);
        return fromEnd < left / 2 || left % 2 == 1 && bays % 2 == 0 && index == bays / 2 ? base + 1 : base;
    }

    boolean hasX(int x) {
        return xLines.contains(x);
    }

    boolean hasZ(int z) {
        return zLines.contains(z);
    }
}
