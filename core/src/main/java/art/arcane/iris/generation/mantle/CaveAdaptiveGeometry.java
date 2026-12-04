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
 * Bilinear interpolation weights from a column to the corners of its adaptive sample cell, cached for the last
 * sample step.
 */
final class CaveAdaptiveGeometry {
    final int[] cellX = new int[256];
    final int[] cellZ = new int[256];
    final int[] row0 = new int[256];
    final int[] row1 = new int[256];
    final double[] tx = new double[256];
    final double[] tz = new double[256];
    private int preparedStep = -1;
    private int preparedAxisCells = -1;

    static int axisCells(int sampleStep) {
        return (16 + sampleStep - 1) / sampleStep;
    }

    void prepare(int sampleStep, int axisCells, int axisSamples) {
        if (preparedStep == sampleStep && preparedAxisCells == axisCells) {
            return;
        }

        for (int column = 0; column < 256; column++) {
            int localX = column >> 4;
            int localZ = column & 15;
            int cellIndexX = Math.min(localX / sampleStep, axisCells - 1);
            int cellIndexZ = Math.min(localZ / sampleStep, axisCells - 1);
            int x0 = cellIndexX * sampleStep;
            int z0 = cellIndexZ * sampleStep;
            int x1 = Math.min(x0 + sampleStep, 16);
            int z1 = Math.min(z0 + sampleStep, 16);
            cellX[column] = cellIndexX;
            cellZ[column] = cellIndexZ;
            row0[column] = cellIndexX * axisSamples;
            row1[column] = (cellIndexX + 1) * axisSamples;
            tx[column] = x1 == x0 ? 0D : (localX - x0) / (double) (x1 - x0);
            tz[column] = z1 == z0 ? 0D : (localZ - z0) / (double) (z1 - z0);
        }

        preparedStep = sampleStep;
        preparedAxisCells = axisCells;
    }

    double interpolate(double[] anchors, int column) {
        int anchorZ = cellZ[column];
        double d00 = anchors[row0[column] + anchorZ];
        double d01 = anchors[row0[column] + anchorZ + 1];
        double d10 = anchors[row1[column] + anchorZ];
        double d11 = anchors[row1[column] + anchorZ + 1];
        double dx0 = d00 + ((d10 - d00) * tx[column]);
        double dx1 = d01 + ((d11 - d01) * tx[column]);
        return dx0 + ((dx1 - dx0) * tz[column]);
    }

    double anchorRange(double[] anchors, int column) {
        int anchorZ = cellZ[column];
        double d00 = anchors[row0[column] + anchorZ];
        double d01 = anchors[row0[column] + anchorZ + 1];
        double d10 = anchors[row1[column] + anchorZ];
        double d11 = anchors[row1[column] + anchorZ + 1];
        double minDensity = Math.min(Math.min(d00, d01), Math.min(d10, d11));
        double maxDensity = Math.max(Math.max(d00, d01), Math.max(d10, d11));
        return maxDensity - minDensity;
    }
}
