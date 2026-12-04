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

import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;

import java.util.Arrays;

/**
 * Everything one carve decides per column before any density is sampled: column tops, fluid limits, surface
 * breaks, the pass threshold of each carving column, the per-height fade and material tables, and the chunk
 * sections the pass writes into. Inactive columns hold a NaN pass threshold.
 */
final class CaveColumnPlan {
    private static final int SURFACE_CEILING_FADE_DEPTH = 12;

    final int[] columnMaxY = new int[256];
    final int[] fluidMaxY = new int[256];
    final int[] surfaceBreakFloorY = new int[256];
    final boolean[] surfaceBreakColumn = new boolean[256];
    final boolean[] surfaceCeilingColumn = new boolean[256];
    final double[] passThreshold = new double[256];
    final int[] activeColumns = new int[256];
    final int[] activeColumnTopY = new int[256];
    int activeCount;
    int activeMaxY;
    double[] verticalEdgeFade = new double[0];
    double[] surfaceClosureThreshold = new double[0];
    MatterCavern[] matterByY = new MatterCavern[0];
    MantleChunk<Matter> chunk;
    int x0;
    int z0;
    int minY;
    int maxY;
    double surfaceBreakBoost;
    long[] fluidBoundaries;
    CaveFluidSupportPlan fluidSupportPlan;
    private Matter[] sectionMatter = new Matter[0];
    private MatterSlice<?>[] sectionSlices = new MatterSlice<?>[0];

    static int ceilingFadeStart(int columnTopY) {
        return columnTopY - SURFACE_CEILING_FADE_DEPTH + 1;
    }

    void activate(int column, double threshold) {
        passThreshold[column] = threshold;
        activeColumns[activeCount] = column;
        activeColumnTopY[activeCount] = columnMaxY[column];
        activeMaxY = Math.max(activeMaxY, columnMaxY[column]);
        activeCount++;
    }

    void deactivate(int column) {
        passThreshold[column] = Double.NaN;
    }

    void clearActiveColumns() {
        activeCount = 0;
        activeMaxY = Integer.MIN_VALUE;
    }

    int passMaxY() {
        return Math.min(maxY, activeMaxY);
    }

    int blockX(int column) {
        return x0 + PowerOfTwoCoordinates.unpackLocal16X(column);
    }

    int blockZ(int column) {
        return z0 + (column & 15);
    }

    boolean isProtected(int column, int y) {
        return SurfaceFluidBoundaryPlan.protects(fluidBoundaries, column, y);
    }

    MatterCavern verticalMatter(int y) {
        return matterByY[y - minY];
    }

    double localThreshold(int column, int y) {
        double localThreshold = passThreshold[column];
        if (surfaceBreakColumn[column] && y >= surfaceBreakFloorY[column]) {
            localThreshold += surfaceBreakBoost;
        }
        localThreshold -= verticalEdgeFade[y - minY];
        return applySurfaceCeilingFade(localThreshold, column, y);
    }

    private double applySurfaceCeilingFade(double threshold, int column, int y) {
        if (!surfaceCeilingColumn[column]) {
            return threshold;
        }

        int ceilingDistance = columnMaxY[column] - y;
        if (ceilingDistance < 0 || ceilingDistance >= SURFACE_CEILING_FADE_DEPTH) {
            return threshold;
        }

        double closureThreshold = surfaceClosureThreshold[y - minY];
        if (threshold <= closureThreshold) {
            return threshold;
        }

        double progress = ceilingDistance / (double) SURFACE_CEILING_FADE_DEPTH;
        double smooth = progress * progress * (3D - (2D * progress));
        return closureThreshold + ((threshold - closureThreshold) * smooth);
    }

    int fillPlane(CaveDensityPlane plane, int y, double normalizationFactor) {
        plane.reset(x0, z0, y);
        for (int activeIndex = 0; activeIndex < activeCount; activeIndex++) {
            if (activeColumnTopY[activeIndex] < y) {
                continue;
            }
            int column = activeColumns[activeIndex];
            if (isProtected(column, y)) {
                continue;
            }
            plane.add(column, localThreshold(column, y) * normalizationFactor);
        }
        return plane.count;
    }

    MatterSlice<MatterCavern> slice(int sectionIndex) {
        @SuppressWarnings("unchecked")
        MatterSlice<MatterCavern> cachedSlice = (MatterSlice<MatterCavern>) sectionSlices[sectionIndex];
        if (cachedSlice != null) {
            return cachedSlice;
        }

        Matter matter = sectionMatter[sectionIndex];
        if (matter == null) {
            matter = chunk.getOrCreate(sectionIndex);
            sectionMatter[sectionIndex] = matter;
        }

        MatterSlice<MatterCavern> resolvedSlice = matter.slice(MatterCavern.class);
        sectionSlices[sectionIndex] = resolvedSlice;
        return resolvedSlice;
    }

    MatterSlice<MatterCavern> sliceAt(int y) {
        return slice(PowerOfTwoCoordinates.floorDivPow2(y, 4));
    }

    void prepareSections() {
        int minSection = Math.max(0, PowerOfTwoCoordinates.floorDivPow2(minY, 4));
        int maxSection = Math.max(minSection, PowerOfTwoCoordinates.floorDivPow2(maxY, 4));
        int requiredSections = maxSection + 1;
        if (sectionMatter.length < requiredSections) {
            sectionMatter = new Matter[requiredSections];
            sectionSlices = new MatterSlice<?>[requiredSections];
            return;
        }

        for (int section = minSection; section <= maxSection; section++) {
            sectionMatter[section] = null;
            sectionSlices[section] = null;
        }
    }

    int sectionCount() {
        return sectionMatter.length;
    }

    boolean holdsSectionReferences() {
        for (int section = 0; section < sectionMatter.length; section++) {
            if (sectionMatter[section] != null || sectionSlices[section] != null) {
                return true;
            }
        }
        return false;
    }

    void releaseReferences() {
        Arrays.fill(sectionMatter, null);
        Arrays.fill(sectionSlices, null);
        chunk = null;
        fluidBoundaries = null;
        fluidSupportPlan = null;
    }
}
