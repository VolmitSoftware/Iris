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

import java.util.Arrays;

/**
 * The chunk seen as four 8x8 cells for the cell kernel: per cell the threshold range, surface break and ceiling
 * fade starts, top heights and fluid protection, plus per-height counts of carving columns and the 3x3 lattice of
 * corner densities. Cells are numbered {@code (x / 8) * 2 + z / 8} and corners {@code (x / 8) * 3 + z / 8}.
 */
final class CaveCellPlan {
    static final int CELLS = 4;
    private static final int CELL_SIZE = CaveDensityLattice.SPACING;
    private static final int[] CELL_CORNER_MASKS = {0b000011011, 0b000110110, 0b011011000, 0b110110000};

    final CaveDensityLattice lattice = new CaveDensityLattice();
    final long[] passBits = new long[4];
    final double[] thresholdMin = new double[CELLS];
    final double[] thresholdMax = new double[CELLS];
    final double[] thresholdMaxBoost = new double[CELLS];
    final int[] breakFloorMin = new int[CELLS];
    final int[] ceilingFadeStart = new int[CELLS];
    final int[] topY = new int[CELLS];
    final int[] minTopY = new int[CELLS];
    final boolean[] protectedCell = new boolean[CELLS];
    int[] rowActiveCount = new int[0];
    private final CaveColumnPlan columns;
    private final int[] protectStartY = new int[256];
    private final int[] protectEndY = new int[256];

    CaveCellPlan(CaveColumnPlan columns) {
        this.columns = columns;
    }

    static int cellOf(int column) {
        return ((column >> 7) << 1) | ((column >> 3) & 1);
    }

    static int firstCorner(int cell) {
        return ((cell >> 1) * 3) + (cell & 1);
    }

    static int firstColumn(int cell) {
        return PowerOfTwoCoordinates.packLocal16((cell >> 1) << 3, (cell & 1) << 3);
    }

    static int cornerMask(int cell) {
        return CELL_CORNER_MASKS[cell];
    }

    void prepare(int passMaxY) {
        int minY = columns.minY;
        int rows = passMaxY - minY + 1;
        if (rowActiveCount.length < rows + 1) {
            rowActiveCount = new int[rows + 1];
        }
        Arrays.fill(rowActiveCount, 0, rows + 1, 0);
        Arrays.fill(passBits, 0L);
        Arrays.fill(thresholdMin, Double.POSITIVE_INFINITY);
        Arrays.fill(thresholdMax, Double.NEGATIVE_INFINITY);
        Arrays.fill(thresholdMaxBoost, Double.NEGATIVE_INFINITY);
        Arrays.fill(breakFloorMin, Integer.MAX_VALUE);
        Arrays.fill(ceilingFadeStart, Integer.MAX_VALUE);
        Arrays.fill(topY, Integer.MIN_VALUE);
        Arrays.fill(minTopY, Integer.MAX_VALUE);
        Arrays.fill(protectedCell, false);
        for (int activeIndex = 0; activeIndex < columns.activeCount; activeIndex++) {
            addColumn(columns.activeColumns[activeIndex]);
        }
        for (int row = 1; row < rows; row++) {
            rowActiveCount[row] += rowActiveCount[row - 1];
        }
    }

    private void addColumn(int column) {
        int cell = cellOf(column);
        int top = columns.columnMaxY[column];
        double threshold = columns.passThreshold[column];
        passBits[column >> 6] |= 1L << column;
        thresholdMin[cell] = Math.min(thresholdMin[cell], threshold);
        thresholdMax[cell] = Math.max(thresholdMax[cell], threshold);
        if (columns.surfaceBreakColumn[column]) {
            thresholdMaxBoost[cell] = Math.max(thresholdMaxBoost[cell], threshold + columns.surfaceBreakBoost);
            breakFloorMin[cell] = Math.min(breakFloorMin[cell], columns.surfaceBreakFloorY[column]);
        } else {
            thresholdMaxBoost[cell] = Math.max(thresholdMaxBoost[cell], threshold);
        }
        if (columns.surfaceCeilingColumn[column]) {
            ceilingFadeStart[cell] = Math.min(ceilingFadeStart[cell], CaveColumnPlan.ceilingFadeStart(top));
        }
        topY[cell] = Math.max(topY[cell], top);
        minTopY[cell] = Math.min(minTopY[cell], top);
        countActiveRows(cell, column, top);
    }

    private void countActiveRows(int cell, int column, int top) {
        int minY = columns.minY;
        int protectStart = SurfaceFluidBoundaryPlan.NO_BOUNDARY;
        int protectEnd = Integer.MIN_VALUE;
        if (columns.fluidBoundaries != null) {
            long boundary = columns.fluidBoundaries[column];
            protectStart = SurfaceFluidBoundaryPlan.startY(boundary);
            protectEnd = SurfaceFluidBoundaryPlan.endY(boundary);
        }
        protectStartY[column] = protectStart;
        protectEndY[column] = protectEnd;
        rowActiveCount[0]++;
        rowActiveCount[top - minY + 1]--;
        int protectedFrom = Math.max(protectStart, minY);
        int protectedTo = Math.min(protectEnd, top);
        if (protectedFrom <= protectedTo) {
            rowActiveCount[protectedFrom - minY]--;
            rowActiveCount[protectedTo - minY + 1]++;
            protectedCell[cell] = true;
        }
    }

    int usedCorners() {
        int usedCorners = 0;
        for (int cell = 0; cell < CELLS; cell++) {
            if (topY[cell] >= columns.minY) {
                usedCorners |= CELL_CORNER_MASKS[cell];
            }
        }
        return usedCorners;
    }

    void markLatticeRows(int passMaxY) {
        for (int y = columns.minY; y <= passMaxY; y++) {
            if (activeColumnsAt(y) < CavePlaneClassifier.MINIMUM_ADAPTIVE_COLUMNS) {
                continue;
            }
            int cells = 0;
            int corners = 0;
            for (int cell = 0; cell < CELLS; cell++) {
                if (isCellActive(cell, y)) {
                    cells |= 1 << cell;
                    corners |= CELL_CORNER_MASKS[cell];
                }
            }
            lattice.markRow(y, cells, corners);
        }
    }

    int activeColumnsAt(int y) {
        return rowActiveCount[y - columns.minY];
    }

    boolean isUniform(int cell, int y) {
        return !protectedCell[cell] && y <= minTopY[cell];
    }

    boolean isCellActive(int cell, int y) {
        if (y > topY[cell]) {
            return false;
        }
        if (!protectedCell[cell]) {
            return true;
        }
        int firstColumn = firstColumn(cell);
        for (int rowColumn = firstColumn; rowColumn < firstColumn + (CELL_SIZE << 4); rowColumn += 16) {
            for (int column = rowColumn; column < rowColumn + CELL_SIZE; column++) {
                if (isColumnActive(column, y)) {
                    return true;
                }
            }
        }
        return false;
    }

    boolean isColumnActive(int column, int y) {
        return (passBits[column >> 6] & (1L << column)) != 0L
                && columns.columnMaxY[column] >= y
                && (y < protectStartY[column] || y > protectEndY[column]);
    }
}
