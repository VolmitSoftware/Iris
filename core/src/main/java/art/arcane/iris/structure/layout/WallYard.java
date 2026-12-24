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

import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.List;

/** The land one walks over behind a wall, so that no stairs start in a corner that nobody gets to. */
final class WallYard {
    private final LayoutBounds area;
    private final boolean[] open;
    private final IntArrayList gates = new IntArrayList();
    /** Where the ways up start that were built so far. */
    private final IntArrayList feet = new IntArrayList();

    /** @param wall a wall with all its masonry but the stairs */
    WallYard(WallDrawing wall, WallTrace trace) {
        this.area = trace.area();
        this.open = new boolean[area.width() * area.depth()];
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                open[index(x, z)] = trace.isFree(x, z) && !wall.draft.isOccupied(x, z) && (wall.draft.isDeck(x, z) || !wall.terrain.isWater(x, z))
                        && !wall.masonry.has(x, wall.draft.ground(x, z) + 1, z);
            }
        }
        for (WallTrace.GateSpot spot : trace.gates()) {
            int x = spot.gate().columnX(-spot.back() - 1, 0);
            int z = spot.gate().columnZ(-spot.back() - 1, 0);
            if (area.contains(x, z)) {
                gates.add(index(x, z));
            }
        }
    }

    /**
     * Notes another way up as long as one gets from a gate to its foot, and still to those of all others.
     *
     * @param taken the columns it stands on
     * @return false when one does not
     */
    boolean add(WallCorner foot, List<WallCorner> taken) {
        boolean[] left = open.clone();
        taken.forEach(column -> left[index(column.x(), column.z())] = false);
        feet.add(index(foot.x(), foot.z()));
        boolean[] reached = reached(left);
        if (gates.isEmpty() || feet.intStream().allMatch(column -> reached[column])) {
            taken.forEach(column -> open[index(column.x(), column.z())] = false);
            return true;
        }
        feet.removeInt(feet.size() - 1);
        return false;
    }

    private boolean[] reached(boolean[] left) {
        boolean[] reached = new boolean[left.length];
        IntArrayFIFOQueue next = new IntArrayFIFOQueue();
        gates.forEach((int gate) -> {
            reached[gate] = true;
            next.enqueue(gate);
        });
        while (!next.isEmpty()) {
            int column = next.dequeueInt();
            for (int[] side : WallDrawing.SIDES) {
                int x = area.minX() + column / area.depth() + side[0];
                int z = area.minZ() + column % area.depth() + side[1];
                if (area.contains(x, z) && left[index(x, z)] && !reached[index(x, z)]) {
                    reached[index(x, z)] = true;
                    next.enqueue(index(x, z));
                }
            }
        }
        return reached;
    }

    private int index(int x, int z) {
        return (x - area.minX()) * area.depth() + z - area.minZ();
    }
}
