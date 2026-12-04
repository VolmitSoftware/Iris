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

/** One horizontal slice of a chunk: the columns to classify at a height, their threshold limits and the outcome. */
final class CaveDensityPlane {
    final int[] columns = new int[256];
    final double[] thresholdLimits = new double[256];
    final boolean[] carved = new boolean[256];
    int x0;
    int z0;
    int y;
    int count;

    void reset(int x0, int z0, int y) {
        this.x0 = x0;
        this.z0 = z0;
        this.y = y;
        this.count = 0;
    }

    void add(int column, double thresholdLimit) {
        columns[count] = column;
        thresholdLimits[count] = thresholdLimit;
        count++;
    }

    int blockX(int index) {
        return x0 + PowerOfTwoCoordinates.unpackLocal16X(columns[index]);
    }

    int blockZ(int index) {
        return z0 + (columns[index] & 15);
    }
}
