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

import java.util.Arrays;

/**
 * Classifies one height of a chunk with the cell kernel. Each 8x8 cell is decided whole when its corner densities
 * clear the cell's threshold range; mixed cells interpolate per column. Heights with too few carving columns fall
 * back to exact sampling. Carved columns are reported as a 256-bit row mask.
 */
final class CaveCellClassifier {
    private static final int CELL_SIZE = CaveDensityLattice.SPACING;
    private static final long[] CELL_Z_MASKS = {0x00FF00FF00FF00FFL, 0xFF00FF00FF00FF00L};

    private final CavePlaneClassifier planes;
    private final double normalizationFactor;
    private final double inverseNormalization;

    CaveCellClassifier(CavePlaneClassifier planes, CaveDensityField field) {
        this.planes = planes;
        this.normalizationFactor = field.normalizationFactor;
        this.inverseNormalization = field.inverseNormalization;
    }

    double threshold(CaveColumnPlan columns, int column, int y) {
        return CaveCellKernel.threshold(columns.localThreshold(column, y), normalizationFactor, inverseNormalization);
    }

    /**
     * @param scratch the classifying thread's scratch, which receives the counters and exact samples
     * @param plan    the carving thread's scratch, which holds the column and cell plans and the interpolation weights
     */
    void classifyRow(CaveCarveScratch scratch, CaveCarveScratch plan, int y, long[] rowBits) {
        Arrays.fill(rowBits, 0L);
        if (plan.cells.activeColumnsAt(y) >= CavePlaneClassifier.MINIMUM_ADAPTIVE_COLUMNS) {
            classifyCells(scratch, plan, y, rowBits);
            return;
        }
        CaveDensityPlane plane = scratch.plane;
        plan.columns.fillPlane(plane, y, normalizationFactor);
        planes.classifyExact(scratch);
        for (int index = 0; index < plane.count; index++) {
            if (plane.carved[index]) {
                int column = plane.columns[index];
                rowBits[column >> 6] |= 1L << column;
            }
        }
        scratch.exactRows++;
    }

    private void classifyCells(CaveCarveScratch scratch, CaveCarveScratch plan, int y, long[] rowBits) {
        CaveCellPlan cells = plan.cells;
        int activeCells = cells.lattice.cells(y);
        if (activeCells == 0) {
            return;
        }
        int fadeIndex = y - plan.columns.minY;
        double fade = plan.columns.verticalEdgeFade[fadeIndex];
        double closure = plan.columns.surfaceClosureThreshold[fadeIndex];
        for (int cell = 0; cell < CaveCellPlan.CELLS; cell++) {
            if ((activeCells & (1 << cell)) != 0) {
                classifyCell(scratch, plan, cell, y, fade, closure, rowBits);
            }
        }
    }

    private void classifyCell(CaveCarveScratch scratch, CaveCarveScratch plan, int cell, int y, double fade, double closure,
                              long[] rowBits) {
        CaveCellPlan cells = plan.cells;
        CaveDensityLattice lattice = cells.lattice;
        int corner = CaveCellPlan.firstCorner(cell);
        double d00 = lattice.density(corner, y);
        double d01 = lattice.density(corner + 1, y);
        double d10 = lattice.density(corner + 3, y);
        double d11 = lattice.density(corner + 4, y);
        double low = cells.thresholdMin[cell] - fade;
        if (y >= cells.ceilingFadeStart[cell]) {
            low = Math.min(low, closure);
        }
        double high = (y >= cells.breakFloorMin[cell] ? cells.thresholdMaxBoost[cell] : cells.thresholdMax[cell]) - fade;
        int decision = CaveCellKernel.decide(d00, d01, d10, d11,
                CaveCellKernel.threshold(low, normalizationFactor, inverseNormalization),
                CaveCellKernel.threshold(high, normalizationFactor, inverseNormalization));
        boolean uniform = cells.isUniform(cell, y);
        if (decision == CaveCellKernel.NONE) {
            scratch.solidCells++;
            return;
        }
        if (decision == CaveCellKernel.ALL) {
            scratch.openCells++;
            markOpenCell(cells, cell, y, uniform, rowBits);
            return;
        }
        scratch.mixedCells++;
        Corners corners = scratch.cellCorners.hold(d00, d01, d10, d11);
        if (uniform && y < cells.ceilingFadeStart[cell] && y < cells.breakFloorMin[cell]) {
            classifyPlainMixedCell(plan, cell, fade, corners, rowBits);
        } else {
            classifyMixedCell(plan, cell, y, corners, rowBits);
        }
    }

    private static void markOpenCell(CaveCellPlan cells, int cell, int y, boolean uniform, long[] rowBits) {
        if (!uniform) {
            markActiveCellColumns(cells, cell, y, rowBits);
            return;
        }
        int word = (cell >> 1) << 1;
        long mask = CELL_Z_MASKS[cell & 1];
        rowBits[word] |= cells.passBits[word] & mask;
        rowBits[word + 1] |= cells.passBits[word + 1] & mask;
    }

    private void classifyMixedCell(CaveCarveScratch plan, int cell, int y, Corners corners, long[] rowBits) {
        double[] tx = plan.geometry.tx;
        double[] tz = plan.geometry.tz;
        double d00 = corners.d00;
        double d01 = corners.d01;
        double d10 = corners.d10;
        double d11 = corners.d11;
        int firstColumn = CaveCellPlan.firstColumn(cell);
        for (int rowColumn = firstColumn; rowColumn < firstColumn + (CELL_SIZE << 4); rowColumn += 16) {
            double dx0 = d00 + ((d10 - d00) * tx[rowColumn]);
            double dx1 = d01 + ((d11 - d01) * tx[rowColumn]);
            double slope = dx1 - dx0;
            for (int column = rowColumn; column < rowColumn + CELL_SIZE; column++) {
                if (!plan.cells.isColumnActive(column, y)) {
                    continue;
                }
                double predictedDensity = dx0 + (slope * tz[column]);
                if (predictedDensity <= threshold(plan.columns, column, y)) {
                    rowBits[column >> 6] |= 1L << column;
                }
            }
        }
    }

    private void classifyPlainMixedCell(CaveCarveScratch plan, int cell, double fade, Corners corners, long[] rowBits) {
        double[] passThreshold = plan.columns.passThreshold;
        double[] tx = plan.geometry.tx;
        double[] tz = plan.geometry.tz;
        double d00 = corners.d00;
        double d01 = corners.d01;
        double d10 = corners.d10;
        double d11 = corners.d11;
        int firstColumn = CaveCellPlan.firstColumn(cell);
        for (int rowColumn = firstColumn; rowColumn < firstColumn + (CELL_SIZE << 4); rowColumn += 16) {
            double dx0 = d00 + ((d10 - d00) * tx[rowColumn]);
            double dx1 = d01 + ((d11 - d01) * tx[rowColumn]);
            double slope = dx1 - dx0;
            long bits = 0L;
            for (int offset = 0; offset < CELL_SIZE; offset++) {
                int column = rowColumn + offset;
                double predictedDensity = dx0 + (slope * tz[column]);
                if (predictedDensity <= CaveCellKernel.threshold(passThreshold[column] - fade, normalizationFactor,
                        inverseNormalization)) {
                    bits |= 1L << offset;
                }
            }
            rowBits[rowColumn >> 6] |= bits << (rowColumn & 63);
        }
    }

    private static void markActiveCellColumns(CaveCellPlan cells, int cell, int y, long[] rowBits) {
        int firstColumn = CaveCellPlan.firstColumn(cell);
        for (int rowColumn = firstColumn; rowColumn < firstColumn + (CELL_SIZE << 4); rowColumn += 16) {
            for (int column = rowColumn; column < rowColumn + CELL_SIZE; column++) {
                if (cells.isColumnActive(column, y)) {
                    rowBits[column >> 6] |= 1L << column;
                }
            }
        }
    }

    /** The four corner densities of the mixed cell being interpolated, held in the scratch to keep signatures short. */
    static final class Corners {
        private double d00;
        private double d01;
        private double d10;
        private double d11;

        Corners hold(double d00, double d01, double d10, double d11) {
            this.d00 = d00;
            this.d01 = d01;
            this.d10 = d10;
            this.d11 = d11;
            return this;
        }
    }
}
