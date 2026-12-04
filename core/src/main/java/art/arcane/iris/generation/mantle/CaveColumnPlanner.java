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

import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.noise.IrisStyledRange;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.M;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.noise.CNG;

import java.util.Arrays;

/**
 * Turns a {@link CaveCarveRequest} into a {@link CaveColumnPlan}: the carved height range, each column's top,
 * fluid limit, surface break and pass threshold, and the per-height tables every pass reads.
 */
final class CaveColumnPlanner {
    private static final double SURFACE_CEILING_SOLID_EPSILON = 0.000001D;

    final CNG surfaceBreakDensity;
    final RNG thresholdRng;
    private final Engine engine;
    private final IrisCaveProfile profile;
    private final PackRuntime runtime;
    private final CaveDensityField field;
    private final CaveMatterResolver matter;
    private final boolean allowFluid;
    private final boolean fluidRequiresFloor;
    private final int fluidMinDepthBelowSurface;
    private final int fluidHeight;

    CaveColumnPlanner(Engine engine, IrisCaveProfile profile, PackRuntime runtime, CNG surfaceBreakDensity, RNG thresholdRng,
                      CaveDensityField field, CaveMatterResolver matter) {
        this.engine = engine;
        this.profile = profile;
        this.runtime = runtime;
        this.surfaceBreakDensity = surfaceBreakDensity;
        this.thresholdRng = thresholdRng;
        this.field = field;
        this.matter = matter;
        this.allowFluid = profile.isAllowFluid();
        this.fluidRequiresFloor = profile.isFluidRequiresFloor();
        this.fluidMinDepthBelowSurface = Math.max(0, profile.getFluidMinDepthBelowSurface());
        this.fluidHeight = engine.getDimension().getFluidHeight();
    }

    boolean plan(CaveCarveScratch scratch, CaveCarveRequest request) {
        CaveColumnPlan columns = scratch.columns;
        if (!resolveHeightRange(columns, request)) {
            return false;
        }
        MantleChunk<Matter> chunk = request.writer().acquireChunk(request.chunkX(), request.chunkZ());
        if (chunk == null) {
            return false;
        }

        columns.chunk = chunk;
        columns.x0 = PowerOfTwoCoordinates.chunkToBlock(request.chunkX());
        columns.z0 = PowerOfTwoCoordinates.chunkToBlock(request.chunkZ());
        columns.surfaceBreakBoost = Math.max(0, profile.getSurfaceBreakThresholdBoost());
        columns.fluidBoundaries = request.fluidBoundaries();
        columns.fluidSupportPlan = fluidRequiresFloor ? request.fluidSupportPlan() : null;
        prepareVerticalEdgeFade(columns);
        prepareSurfaceClosureThresholds(columns);
        matter.prepareMatterByY(columns, profile.isAllowLava(), engine.getDimension().getCaveLavaHeight());
        columns.prepareSections();
        planColumns(columns, request, columnWeights(scratch, request.columnWeights()));
        return columns.activeCount > 0;
    }

    private boolean resolveHeightRange(CaveColumnPlan columns, CaveCarveRequest request) {
        int worldHeight = request.writer().getMantle().getWorldHeight();
        IrisRange verticalRange = request.verticalRange() != null ? request.verticalRange() : profile.getVerticalRange();
        int minY = Math.max(0, (int) Math.floor(verticalRange.getMin()));
        int maxY = Math.min(worldHeight - 1, (int) Math.ceil(verticalRange.getMax()));
        IrisRange worldYRange = request.worldYRange();
        if (worldYRange != null) {
            int worldMinHeight = engine.getWorld().minHeight();
            minY = Math.max(minY, (int) Math.floor(worldYRange.getMin() - worldMinHeight));
            maxY = Math.min(maxY, (int) Math.ceil(worldYRange.getMax() - worldMinHeight));
        }
        columns.minY = minY;
        columns.maxY = maxY;
        return maxY >= minY;
    }

    static double[] columnWeights(CaveCarveScratch scratch, double[] requested) {
        if (requested != null && requested.length >= 256) {
            return requested;
        }
        if (!scratch.fullWeightsInitialized) {
            Arrays.fill(scratch.fullWeights, 1D);
            scratch.fullWeightsInitialized = true;
        }
        return scratch.fullWeights;
    }

    private void planColumns(CaveColumnPlan columns, CaveCarveRequest request, double[] columnWeights) {
        ColumnThreshold threshold = ColumnThreshold.of(profile, thresholdRng, runtime);
        double minWeight = Math.max(0D, Math.min(1D, request.minWeight()));
        double thresholdPenalty = Math.max(0D, request.thresholdPenalty());
        columns.clearActiveColumns();
        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                int column = PowerOfTwoCoordinates.packLocal16(localX, localZ);
                double weight = clampColumnWeight(columnWeights[column]);
                if (weight <= minWeight) {
                    columns.columnMaxY[column] = columns.minY - 1;
                    columns.deactivate(column);
                    continue;
                }
                planColumn(columns, request, column);
                double columnThreshold = threshold.at(columns.blockX(column), columns.blockZ(column));
                if (columns.columnMaxY[column] < columns.minY) {
                    columns.deactivate(column);
                    continue;
                }
                columns.activate(column, columnThreshold - ((1D - weight) * thresholdPenalty));
            }
        }
    }

    private void planColumn(CaveColumnPlan columns, CaveCarveRequest request, int column) {
        int x = columns.blockX(column);
        int z = columns.blockZ(column);
        int surfaceY = surfaceY(request.surfaceHeights(), column, x, z);
        int unclampedClearanceTopY = surfaceY - Math.max(0, profile.getSurfaceClearance());
        int clearanceTopY = Math.min(columns.maxY, Math.max(columns.minY, unclampedClearanceTopY));
        boolean breakColumn = profile.isAllowSurfaceBreak()
                && surfaceBreakDensity.noiseFastSigned2D(x, z) >= profile.getSurfaceBreakNoiseThreshold();
        int columnTopY = breakColumn ? Math.min(columns.maxY, Math.max(columns.minY, surfaceY)) : clearanceTopY;
        int[] ceilings = request.columnCeilings();
        boolean masked = ceilings != null && ceilings[column] < columnTopY;

        columns.columnMaxY[column] = masked ? ceilings[column] : columnTopY;
        columns.fluidMaxY[column] = allowFluid
                ? Math.min(fluidHeight, surfaceY - fluidMinDepthBelowSurface)
                : Integer.MIN_VALUE;
        columns.surfaceBreakFloorY[column] = Math.max(columns.minY, surfaceY - Math.max(0, profile.getSurfaceBreakDepth()));
        columns.surfaceBreakColumn[column] = breakColumn && !masked;
        columns.surfaceCeilingColumn[column] = masked || !breakColumn && unclampedClearanceTopY <= columns.maxY;
    }

    private int surfaceY(int[] surfaceHeights, int column, int x, int z) {
        if (surfaceHeights != null && surfaceHeights.length > column) {
            return surfaceHeights[column];
        }
        return Engine.hostHeight(engine, x, z, true);
    }

    private static double clampColumnWeight(double weight) {
        if (Double.isNaN(weight) || Double.isInfinite(weight) || weight <= 0D) {
            return 0D;
        }
        return Math.min(weight, 1D);
    }

    private void prepareSurfaceClosureThresholds(CaveColumnPlan columns) {
        int size = Math.max(0, columns.maxY - columns.minY + 1);
        if (columns.surfaceClosureThreshold.length < size) {
            columns.surfaceClosureThreshold = new double[size];
        }

        double baseMinimum = -Math.abs(field.baseWeight) - Math.abs(field.detailWeight);
        for (int y = columns.minY; y <= columns.maxY; y++) {
            double minimumDensity = baseMinimum;
            for (CaveFieldModuleState module : field.modules) {
                if (y < module.minY || y > module.maxY) {
                    continue;
                }
                minimumDensity += Math.min(module.minContribution, module.maxContribution);
            }
            columns.surfaceClosureThreshold[y - columns.minY] =
                    (minimumDensity * field.inverseNormalization) - SURFACE_CEILING_SOLID_EPSILON;
        }
    }

    private void prepareVerticalEdgeFade(CaveColumnPlan columns) {
        int minY = columns.minY;
        int maxY = columns.maxY;
        int size = Math.max(0, maxY - minY + 1);
        if (columns.verticalEdgeFade.length < size) {
            columns.verticalEdgeFade = new double[size];
        }

        double[] verticalEdgeFade = columns.verticalEdgeFade;
        int fadeRange = Math.max(0, profile.getVerticalEdgeFade());
        double fadeStrength = Math.max(0D, profile.getVerticalEdgeFadeStrength());
        if (size <= 0 || fadeRange <= 0 || maxY <= minY || fadeStrength <= 0D) {
            Arrays.fill(verticalEdgeFade, 0, size, 0D);
            return;
        }

        for (int y = minY; y <= maxY; y++) {
            int edgeDistance = Math.min(y - minY, maxY - y);
            if (edgeDistance >= fadeRange) {
                verticalEdgeFade[y - minY] = 0D;
                continue;
            }

            double t = Math.max(0D, Math.min(1D, edgeDistance / (double) fadeRange));
            double smooth = t * t * (3D - (2D * t));
            verticalEdgeFade[y - minY] = (1D - smooth) * fadeStrength;
        }
    }

    /**
     * The density threshold of one column. {@link IrisStyledRange#get} resolves its noise per call, which costs a
     * cache key, a capturing lambda and a shared cache touch; the noise is constant for one carve, so it is resolved
     * once and the flat and fixed-range shortcuts are replayed here.
     */
    private record ColumnThreshold(CNG density, double constant, double minimum, double maximum, double bias) {
        private static final double FLAT_STYLE_MIDPOINT = 0.5;

        static ColumnThreshold of(IrisCaveProfile profile, RNG thresholdRng, PackRuntime runtime) {
            IrisStyledRange range = profile.getDensityThreshold();
            double minimum = range.getMin();
            double maximum = range.getMax();
            double bias = profile.getThresholdBias();
            if (minimum == maximum) {
                return new ColumnThreshold(null, minimum, minimum, maximum, bias);
            }
            if (range.getStyle().isFlat()) {
                return new ColumnThreshold(null, M.lerp(minimum, maximum, FLAT_STYLE_MIDPOINT), minimum, maximum, bias);
            }
            return new ColumnThreshold(range.getStyle().create(thresholdRng, runtime), 0D, minimum, maximum, bias);
        }

        double at(int x, int z) {
            return (density == null ? constant : density.fitDouble(minimum, maximum, x, z)) - bias;
        }
    }
}
