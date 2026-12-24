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

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

/** A number for every column between the walls of a room, and what lies how far apart in it. */
final class RoomGrid {
    /** The eight columns around one, the four that touch its sides first. */
    static final int[][] AROUND = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}, {1, -1}, {1, 1}, {-1, 1}, {-1, -1}};
    private static final int TOUCHING = 4;

    private final LayoutBounds inside;
    private final int[] values;

    RoomGrid(LayoutBounds inside, int value) {
        this.inside = inside;
        this.values = new int[inside.width() * inside.depth()];
        Arrays.fill(values, value);
    }

    int get(int x, int z) {
        return values[index(x, z)];
    }

    /** The value of a column, or another one outside of the room. */
    int get(int x, int z, int outside) {
        return inside.contains(x, z) ? values[index(x, z)] : outside;
    }

    void set(int x, int z, int value) {
        values[index(x, z)] = value;
    }

    LayoutBounds inside() {
        return inside;
    }

    void each(Column visitor) {
        for (int x = inside.minX(); x <= inside.maxX(); x++) {
            for (int z = inside.minZ(); z <= inside.maxZ(); z++) {
                visitor.at(x, z);
            }
        }
    }

    /** How many steps every column that is wanted lies from the nearest one that is not, corners counted as one step; 0 for those that are not. */
    static RoomGrid depths(LayoutBounds inside, Columns wanted) {
        RoomGrid depths = new RoomGrid(inside, 0);
        Deque<int[]> next = new ArrayDeque<>();
        depths.each((x, z) -> {
            if (!wanted.has(x, z)) {
                return;
            }
            boolean edge = false;
            for (int[] step : AROUND) {
                edge |= !inside.contains(x + step[0], z + step[1]) || !wanted.has(x + step[0], z + step[1]);
            }
            depths.set(x, z, edge ? 1 : Integer.MAX_VALUE);
            if (edge) {
                next.add(new int[]{x, z});
            }
        });
        while (!next.isEmpty()) {
            int[] at = next.poll();
            int depth = depths.get(at[0], at[1]) + 1;
            for (int[] step : AROUND) {
                int x = at[0] + step[0];
                int z = at[1] + step[1];
                if (depths.get(x, z, 0) > depth) {
                    depths.set(x, z, depth);
                    next.add(new int[]{x, z});
                }
            }
        }
        return depths;
    }

    /** Marks with 1 what one gets to from the starts, side by side over wanted columns. */
    static RoomGrid reached(LayoutBounds inside, Iterable<int[]> starts, Columns wanted) {
        RoomGrid reached = new RoomGrid(inside, 0);
        Deque<int[]> next = new ArrayDeque<>();
        for (int[] start : starts) {
            if (reached.get(start[0], start[1], 1) == 0 && wanted.has(start[0], start[1])) {
                reached.set(start[0], start[1], 1);
                next.add(start);
            }
        }
        while (!next.isEmpty()) {
            int[] at = next.poll();
            for (int side = 0; side < TOUCHING; side++) {
                int x = at[0] + AROUND[side][0];
                int z = at[1] + AROUND[side][1];
                if (reached.get(x, z, 1) == 0 && wanted.has(x, z)) {
                    reached.set(x, z, 1);
                    next.add(new int[]{x, z});
                }
            }
        }
        return reached;
    }

    private int index(int x, int z) {
        return (x - inside.minX()) * inside.depth() + z - inside.minZ();
    }

    interface Column {
        void at(int x, int z);
    }

    interface Columns {
        boolean has(int x, int z);
    }
}
