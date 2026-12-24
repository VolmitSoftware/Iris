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

import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;
import art.arcane.iris.generation.runtime.ScratchPool;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;

import java.util.Arrays;

final class CaveCarveScratch {
    private static final ScratchPool<CaveCarveScratch> POOL = new ScratchPool<>(CaveCarveScratch::new);

    final int[] columnMaxY = new int[256];
    final int[] fluidMaxY = new int[256];
    final int[] surfaceBreakFloorY = new int[256];
    final boolean[] surfaceBreakColumn = new boolean[256];
    final boolean[] surfaceCeilingColumn = new boolean[256];
    final double[] columnThreshold = new double[256];
    final double[] passThreshold = new double[256];
    final double[] fullWeights = new double[256];
    int originX, originZ;
    WaterCaveCorridor corridor = WaterCaveCorridor.NONE;
    final double[] wallRelief = new double[256];
    final double[] clampedColumnWeights = new double[256];
    final int[] activeColumnIndices = new int[256];
    final int[] activeColumnTopY = new int[256];
    final int[] planeColumnIndices = new int[256];
    final double[] planeThresholdLimit = new double[256];
    final boolean[] planeCarve = new boolean[256];
    final double[] adaptivePlaneDensity = new double[81];
    final CaveDensityGrid.Column[] densityColumns = new CaveDensityGrid.Column[16];
    double[] verticalDensityLower = new double[9];
    double[] verticalDensityUpper = new double[9];
    int verticalDensityLowerY = Integer.MIN_VALUE;
    int verticalDensityUpperY = Integer.MIN_VALUE;
    int verticalDensityX;
    int verticalDensityZ;
    final double[] adaptivePlanePrediction = new double[256];
    final double[] adaptivePlaneAmbiguity = new double[256];
    final int[] adaptivePlaneSampleBounds = new int[4];
    final int[] adaptiveCellX = new int[256];
    final int[] adaptiveCellZ = new int[256];
    final int[] adaptiveRow0 = new int[256];
    final int[] adaptiveRow1 = new int[256];
    final double[] adaptiveTx = new double[256];
    final double[] adaptiveTz = new double[256];
    final boolean[] warpCacheSet = new boolean[256];
    final int[] warpCacheX = new int[256];
    final int[] warpCacheY = new int[256];
    final int[] warpCacheZ = new int[256];
    final double[] warpCacheA = new double[256];
    final double[] warpCacheB = new double[256];
    final int[] tileIndices = new int[4];
    final int[] tileLocalX = new int[4];
    final int[] tileLocalZ = new int[4];
    final int[] tileTopY = new int[4];
    final long[] rowCarveBits = new long[4];
    final long[] cellPassBits = new long[4];
    final CaveDensityLattice cellLattice = new CaveDensityLattice();
    final double[] cellThresholdMin = new double[4];
    final double[] cellThresholdMax = new double[4];
    final double[] cellThresholdMaxBoost = new double[4];
    final int[] cellBreakFloorMin = new int[4];
    final int[] cellCeilingFadeStart = new int[4];
    final int[] cellTopY = new int[4];
    final int[] cellMinTopY = new int[4];
    final boolean[] cellProtected = new boolean[4];
    final int[] columnProtectStartY = new int[256];
    final int[] columnProtectEndY = new int[256];
    int[] rowActiveCount = new int[0];
    long solidCells;
    long openCells;
    long mixedCells;
    long exactRows;
    CaveFieldModuleState[] activeModules = new CaveFieldModuleState[0];
    double[] activeModuleRemainingMin = new double[0];
    double[] activeModuleRemainingMax = new double[0];
    int activeModulesY = Integer.MIN_VALUE;
    int activeModuleCount;
    double[] verticalEdgeFade = new double[0];
    double[] surfaceClosureThreshold = new double[0];
    MatterCavern[] matterByY = new MatterCavern[0];
    Matter[] sectionMatter = new Matter[0];
    MatterSlice<?>[] sectionSlices = new MatterSlice<?>[0];
    int adaptiveGeometryStep = -1;
    int adaptiveGeometryAxisCells = -1;

    CaveCarveScratch() {
        Arrays.fill(fullWeights, 1D);
    }

    /**
     * A scratch no other carve holds. Carvers share the pool, so the memos keyed only by coordinates (warp samples,
     * vertical density planes, active modules per y) are cleared here: the previous borrower may have filled them
     * from another carver's fields.
     */
    static CaveCarveScratch borrow() {
        CaveCarveScratch scratch = POOL.borrow();
        Arrays.fill(scratch.warpCacheSet, false);
        scratch.verticalDensityLowerY = Integer.MIN_VALUE;
        scratch.verticalDensityUpperY = Integer.MIN_VALUE;
        scratch.activeModulesY = Integer.MIN_VALUE;
        return scratch;
    }

    void release() {
        releaseReferences();
        POOL.release(this);
    }

    void releaseReferences() {
        Arrays.fill(sectionMatter, null);
        Arrays.fill(sectionSlices, null);
        Arrays.fill(densityColumns, null);
        corridor = WaterCaveCorridor.NONE;
        cellLattice.releaseReferences();
    }
}
