/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.generation.mantle;

import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;

/** The carving columns of one 2x2 tile of a chunk, which share a single density sample per lattice height. */
final class CaveLatticeTile {
    final int[] columns = new int[4];
    final int[] topY = new int[4];
    int count;
    int maxY;

    boolean collect(CaveColumnPlan plan, int localX, int localZ) {
        count = 0;
        add(plan, PowerOfTwoCoordinates.packLocal16(localX, localZ));
        add(plan, PowerOfTwoCoordinates.packLocal16(localX, localZ + 1));
        add(plan, PowerOfTwoCoordinates.packLocal16(localX + 1, localZ));
        add(plan, PowerOfTwoCoordinates.packLocal16(localX + 1, localZ + 1));
        maxY = plan.minY;
        for (int index = 0; index < count; index++) {
            maxY = Math.max(maxY, topY[index]);
        }
        return count > 0;
    }

    private void add(CaveColumnPlan plan, int column) {
        if (Double.isNaN(plan.passThreshold[column])) {
            return;
        }
        columns[count] = column;
        topY[count] = plan.columnMaxY[column];
        count++;
    }
}
