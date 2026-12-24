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

import java.util.ArrayList;
import java.util.IntSummaryStatistics;
import java.util.List;

/**
 * The columns a roof is highest at: its ridge, or the rim of its flat top.
 *
 * @param ends the ends of the ridge, or the corners of the top
 */
record RidgeLine(List<int[]> columns, List<int[]> ends) {
    private static final RidgeLine NONE = new RidgeLine(List.of(), List.of());
    /** A shorter ridge gets one post in its middle. */
    private static final int LEAST_LENGTH = 4;

    /** @param slopes the curved roof of the wing, which may have moved the ridge; null for a straight one */
    static RidgeLine of(RoofStyle style, RoofWing wing, SlopedRoof slopes) {
        int reach = style.overhang();
        double leanX = slopes == null ? 0 : slopes.leanX();
        double leanZ = slopes == null ? 0 : slopes.leanZ();
        return switch (style.shape()) {
            case MANSARD -> aroundTop(slopes);
            case GABLE, GAMBREL, HIP, CONE -> {
                boolean eastWest = wing.ridgeEastWest();
                int least = eastWest ? wing.minZ() : wing.minX();
                int most = eastWest ? wing.maxZ() : wing.maxX();
                int across = (int) Math.floor((least + most + 1) / 2D + leanX + leanZ - 0.1);
                int inset = style.shape() == RoofShape.HIP || style.shape() == RoofShape.CONE ? (most - least) / 2 + reach : 0;
                int from = (eastWest ? wing.minX() : wing.minZ()) - (wing.openNorth() ? 0 : reach) + (wing.openNorth() ? 0 : inset);
                int to = (eastWest ? wing.maxX() : wing.maxZ()) + (wing.openSouth() ? 0 : reach) - (wing.openSouth() ? 0 : inset);
                List<int[]> columns = new ArrayList<>();
                for (int along = Math.min(from, to); along <= Math.max(from, to); along++) {
                    columns.add(eastWest ? new int[]{along, across} : new int[]{across, along});
                }
                List<int[]> ends = new ArrayList<>();
                if (inset > 0 && to - from < LEAST_LENGTH) {
                    ends.add(columns.get(columns.size() / 2));
                } else {
                    if (!wing.openNorth()) {
                        ends.add(columns.getFirst());
                    }
                    if (!wing.openSouth()) {
                        ends.add(columns.getLast());
                    }
                }
                yield new RidgeLine(columns, ends);
            }
            default -> NONE;
        };
    }

    private static RidgeLine aroundTop(SlopedRoof slopes) {
        BuildBox area = slopes.columns();
        List<int[]> columns = new ArrayList<>();
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (slopes.isOnTop(x, z) && isRim(slopes, x, z)) {
                    columns.add(new int[]{x, z});
                }
            }
        }
        IntSummaryStatistics acrossX = columns.stream().mapToInt(column -> column[0]).summaryStatistics();
        IntSummaryStatistics acrossZ = columns.stream().mapToInt(column -> column[1]).summaryStatistics();
        List<int[]> corners = columns.stream().filter(column -> {
            boolean endsZ = !slopes.isOnTop(column[0], column[1] - 1) || !slopes.isOnTop(column[0], column[1] + 1);
            boolean endsX = !slopes.isOnTop(column[0] - 1, column[1]) || !slopes.isOnTop(column[0] + 1, column[1]);
            return (column[0] == acrossX.getMin() || column[0] == acrossX.getMax()) && endsZ || (column[1] == acrossZ.getMin() || column[1] == acrossZ.getMax()) && endsX;
        }).toList();
        return new RidgeLine(columns, corners);
    }

    /** Whether the column is at the edge of the top. Slanting edges are two columns wide, so that a railing holds together. */
    private static boolean isRim(SlopedRoof slopes, int x, int z) {
        for (int stepX = -1; stepX <= 1; stepX++) {
            for (int stepZ = -1; stepZ <= 1; stepZ++) {
                if (!slopes.isOnTop(x + stepX, z + stepZ)) {
                    return true;
                }
            }
        }
        return false;
    }
}
