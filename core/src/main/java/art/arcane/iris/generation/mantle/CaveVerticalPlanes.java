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

/**
 * The two 3x3 anchor planes around a height when cave density is sampled every few blocks vertically. Consecutive
 * heights in a column reuse them, and the upper plane becomes the next lower one.
 */
final class CaveVerticalPlanes {
    static final int ANCHORS = 9;

    double[] lower = new double[ANCHORS];
    double[] upper = new double[ANCHORS];
    int lowerY = Integer.MIN_VALUE;
    int upperY = Integer.MIN_VALUE;
    private int x0;
    private int z0;

    void moveTo(int x0, int z0) {
        if (this.x0 == x0 && this.z0 == z0) {
            return;
        }
        this.x0 = x0;
        this.z0 = z0;
        lowerY = Integer.MIN_VALUE;
        upperY = Integer.MIN_VALUE;
    }

    void promoteUpperTo(int y) {
        if (upperY != y) {
            return;
        }
        double[] previousLower = lower;
        lower = upper;
        upper = previousLower;
        upperY = lowerY;
        lowerY = y;
    }

    void interpolate(int y, int lowerAnchorY, int upperAnchorY, double[] anchors) {
        double fraction = (y - lowerAnchorY) / (double) (upperAnchorY - lowerAnchorY);
        for (int index = 0; index < ANCHORS; index++) {
            double lowerDensity = lower[index];
            anchors[index] = lowerDensity + (upper[index] - lowerDensity) * fraction;
        }
    }
}
