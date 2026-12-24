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

import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Walls all through a room that leave one way between any two places, with a clearing in the middle of a large one. */
final class Labyrinth {
    /** A path of two blocks and the wall beside it. */
    private static final int PITCH = 3;
    private static final int CLEARED_FROM = 7;
    private static final int[][] SIDES = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};

    private final int[] linesX;
    private final int[] linesZ;
    private final boolean[] seen;
    /** Whether the wall is gone between a cell and the one to its east (even) or south (odd). */
    private final boolean[] through;
    private final RNG rng;

    private Labyrinth(LayoutBounds inside, long seed) {
        this.linesX = lines(inside.width());
        this.linesZ = lines(inside.depth());
        this.seen = new boolean[cellsX() * cellsZ()];
        this.through = new boolean[2 * seen.length];
        this.rng = DungeonSetting.random(seed);
    }

    /** 1 for every column of a path, 0 for the walls. */
    static RoomGrid of(LayoutBounds inside, long seed) {
        Labyrinth maze = new Labyrinth(inside, seed);
        maze.clear();
        maze.dig();
        RoomGrid open = new RoomGrid(inside, 0);
        open.each((x, z) -> open.set(x, z, maze.isOpen(x - inside.minX(), z - inside.minZ()) ? 1 : 0));
        return open;
    }

    /** The offsets of the walls across a side, with one before and one after it. */
    private static int[] lines(int side) {
        int cells = Math.max(1, (side + 1) / PITCH);
        int[] lines = new int[cells + 1];
        for (int line = 0; line <= cells; line++) {
            lines[line] = Math.round((float) line * (side + 1) / cells) - 1;
        }
        return lines;
    }

    private int cellsX() {
        return linesX.length - 1;
    }

    private int cellsZ() {
        return linesZ.length - 1;
    }

    private void clear() {
        if (Math.min(cellsX(), cellsZ()) < CLEARED_FROM) {
            return;
        }
        int wideX = 2 + cellsX() % 2;
        int wideZ = 2 + cellsZ() % 2;
        int fromX = (cellsX() - wideX) / 2;
        int fromZ = (cellsZ() - wideZ) / 2;
        for (int x = fromX; x < fromX + wideX; x++) {
            for (int z = fromZ; z < fromZ + wideZ; z++) {
                through[2 * cell(x, z)] = x + 1 < fromX + wideX;
                through[2 * cell(x, z) + 1] = z + 1 < fromZ + wideZ;
                seen[cell(x, z)] = x > fromX || z > fromZ;
            }
        }
    }

    private void dig() {
        Deque<int[]> way = new ArrayDeque<>();
        way.push(new int[]{0, 0});
        seen[0] = true;
        while (!way.isEmpty()) {
            int[] at = way.peek();
            List<int[]> next = new ArrayList<>();
            for (int[] side : SIDES) {
                int x = at[0] + side[0];
                int z = at[1] + side[1];
                if (x >= 0 && z >= 0 && x < cellsX() && z < cellsZ() && !seen[cell(x, z)]) {
                    next.add(new int[]{x, z});
                }
            }
            if (next.isEmpty()) {
                way.pop();
                continue;
            }
            int[] to = next.get(rng.nextInt(next.size()));
            seen[cell(to[0], to[1])] = true;
            through[2 * cell(Math.min(at[0], to[0]), Math.min(at[1], to[1])) + (at[1] == to[1] ? 0 : 1)] = true;
            way.push(to);
        }
    }

    private boolean isOpen(int x, int z) {
        int cellX = cellAt(linesX, x);
        int cellZ = cellAt(linesZ, z);
        boolean wallX = linesX[cellX + 1] == x;
        boolean wallZ = linesZ[cellZ + 1] == z;
        if (wallX && wallZ) {
            return through[2 * cell(cellX, cellZ)] && through[2 * cell(cellX, cellZ + 1)] && through[2 * cell(cellX, cellZ) + 1];
        }
        return wallX ? through[2 * cell(cellX, cellZ)] : !wallZ || through[2 * cell(cellX, cellZ) + 1];
    }

    private static int cellAt(int[] lines, int offset) {
        int cell = 0;
        while (lines[cell + 1] < offset) {
            cell++;
        }
        return cell;
    }

    private int cell(int x, int z) {
        return x * cellsZ() + z;
    }
}
