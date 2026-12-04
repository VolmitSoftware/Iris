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
 * Per-thread working memory of a carver. The carving thread's scratch also holds the plans of the carve in
 * progress; worker threads use fresh scratches for sampling and read the plans from the carving thread's.
 */
final class CaveCarveScratch {
    final double[] fullWeights = new double[256];
    boolean fullWeightsInitialized;
    final CaveColumnPlan columns = new CaveColumnPlan();
    final CaveCellPlan cells = new CaveCellPlan(columns);
    final CaveDensityPlane plane = new CaveDensityPlane();
    final CaveModuleBand modules = new CaveModuleBand();
    final CaveWarpCache warpCache = new CaveWarpCache();
    final CaveAdaptiveGeometry geometry = new CaveAdaptiveGeometry();
    final CaveVerticalPlanes verticalPlanes = new CaveVerticalPlanes();
    final double[] adaptivePlaneDensity = new double[81];
    final double[] adaptivePlanePrediction = new double[256];
    final double[] adaptivePlaneAmbiguity = new double[256];
    final int[] adaptivePlaneSampleBounds = new int[4];
    final CaveDensityGrid.Column[] densityColumns = new CaveDensityGrid.Column[16];
    final CaveLatticeTile latticeTile = new CaveLatticeTile();
    final CaveCellClassifier.Corners cellCorners = new CaveCellClassifier.Corners();
    final long[] rowCarveBits = new long[4];
    long solidCells;
    long openCells;
    long mixedCells;
    long exactRows;

    void releaseReferences() {
        columns.releaseReferences();
        Arrays.fill(densityColumns, null);
        cells.lattice.releaseReferences();
    }
}
