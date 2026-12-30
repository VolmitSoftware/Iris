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

/** The heights of a path: it follows the land one step at a time and meets the objects on it and beside it. */
final class PathHeights {
    private static final int SMOOTHING = 3;

    private final LayoutDraft draft;
    private final LayoutTerrain terrain;
    /** How far from its middle an object still stands beside the path, in blocks. */
    private final int beside;
    private final boolean isPlanned;

    /** @param isPlanned whether it meets the ground as planned so far and the objects on it, and not the untouched land */
    PathHeights(LayoutDraft draft, LayoutTerrain terrain, int width, boolean isPlanned) {
        this.draft = draft;
        this.terrain = terrain;
        this.beside = width / 2 + 1;
        this.isPlanned = isPlanned;
    }

    /** One height for each of the steps, from the first column to the last. */
    int[] between(int fromX, int fromZ, int toX, int toZ, int steps) {
        int[] land = new int[steps + 1];
        int[] lowest = new int[steps + 1];
        int[] highest = new int[steps + 1];
        Arrays.fill(lowest, Integer.MIN_VALUE);
        Arrays.fill(highest, Integer.MAX_VALUE);
        boolean alongX = Math.abs(toX - fromX) >= Math.abs(toZ - fromZ);
        for (int step = 0; step <= steps; step++) {
            int x = (int) Math.round(fromX + (double) step * (toX - fromX) / steps);
            int z = (int) Math.round(fromZ + (double) step * (toZ - fromZ) / steps);
            int ground = isPlanned ? draft.ground(x, z) : terrain.ground(x, z);
            land[step] = terrain.isWater(x, z) ? Math.max(ground, terrain.waterSurface(x, z) + 1) : ground;
            if (!isPlanned) {
                continue;
            }
            if (draft.isStoodOn(x, z)) {
                meet(land[step], step, 1, lowest, highest);
            } else if (!draft.isHeld(x, z)) {
                for (int side = -beside; side <= beside; side++) {
                    int besideX = alongX ? x : x + side;
                    int besideZ = alongX ? z + side : z;
                    if (draft.isStoodOn(besideX, besideZ)) {
                        meet(draft.ground(besideX, besideZ), step, -Math.abs(side), lowest, highest);
                    }
                }
            }
        }
        int[] heights = smoothed(land);
        for (int step = 0; step <= steps; step++) {
            heights[step] = Math.max(lowest[step], Math.min(highest[step], heights[step]));
        }
        return heights;
    }

    /** Keeps the whole path within one block a step of a height at {@code step}, which it reaches {@code level} steps before that. */
    private static void meet(int height, int step, int level, int[] lowest, int[] highest) {
        for (int near = 0; near < lowest.length; near++) {
            int away = Math.max(0, Math.abs(step - near) - level);
            lowest[near] = Math.max(lowest[near], height - away);
            highest[near] = Math.min(highest[near], height + away);
        }
    }

    private static int[] smoothed(int[] land) {
        int last = land.length - 1;
        int[] heights = new int[land.length];
        for (int step = 0; step <= last; step++) {
            int reachable = Math.min(SMOOTHING, Math.min(step, last - step));
            int sum = 0;
            for (int near = step - reachable; near <= step + reachable; near++) {
                sum += land[near];
            }
            heights[step] = Math.floorDiv(2 * sum + 2 * reachable + 1, 2 * (2 * reachable + 1));
        }
        for (int step = 1; step <= last; step++) {
            heights[step] = Math.clamp(heights[step], heights[step - 1] - 1, heights[step - 1] + 1);
        }
        for (int step = last - 1; step >= 0; step--) {
            heights[step] = Math.clamp(heights[step], heights[step + 1] - 1, heights[step + 1] + 1);
        }
        return heights;
    }
}
