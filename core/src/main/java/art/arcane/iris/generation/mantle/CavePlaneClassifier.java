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
 * Decides which columns of a {@link CaveDensityPlane} are carved: exactly per column, or adaptively by interpolating
 * anchor samples taken every few blocks and sampling exactly only where interpolation cannot decide.
 */
final class CavePlaneClassifier {
    static final int MINIMUM_ADAPTIVE_COLUMNS = 16;
    static final int DEEP_SAMPLE_STEP = CaveDensityLattice.SPACING;
    private static final double LOCAL_RANGE_SCALE = 0.125D;
    private static final int VERTICAL_ANCHORS_PER_AXIS = 3;

    private final CaveDensitySampler sampler;
    private final CaveLatticeCache latticeCache;
    private final CaveDensityField field;
    private final int verticalDensityStep;
    private final int worldMinimumY;
    private final int densityMaximumY;

    CavePlaneClassifier(CaveDensitySampler sampler, CaveLatticeCache latticeCache, CaveDensityField field,
                        int verticalDensityStep, int worldMinimumY, int densityMaximumY) {
        this.sampler = sampler;
        this.latticeCache = latticeCache;
        this.field = field;
        this.verticalDensityStep = verticalDensityStep;
        this.worldMinimumY = worldMinimumY;
        this.densityMaximumY = densityMaximumY;
    }

    void classifyExact(CaveCarveScratch scratch) {
        CaveDensityPlane plane = scratch.plane;
        for (int index = 0; index < plane.count; index++) {
            plane.carved[index] = sampler.isCarved(scratch, plane.blockX(index), plane.y, plane.blockZ(index),
                    plane.thresholdLimits[index]);
        }
    }

    void classify(CaveCarveScratch scratch, CavePlaneSampling sampling) {
        CaveDensityPlane plane = scratch.plane;
        int sampleStep = sampling.step();
        if (sampleStep <= 1 || plane.count < MINIMUM_ADAPTIVE_COLUMNS) {
            classifyExact(scratch);
            return;
        }

        if (verticalDensityStep > 1 && sampleStep == DEEP_SAMPLE_STEP) {
            prepareVerticalDensityPlane(scratch, plane.x0, plane.z0, plane.y);
            classifyInterpolated(scratch, DEEP_SAMPLE_STEP);
            return;
        }

        int modulesOutsidePlane = sampler.modulesOutsidePlane(scratch, plane.y);
        sampleAnchors(scratch, sampleStep);
        if (modulesOutsidePlane == 0 && sampleStep >= DEEP_SAMPLE_STEP) {
            classifyInterpolated(scratch, sampleStep);
            return;
        }
        classifyBounded(scratch, sampleStep, sampling.thresholdMargin(), modulesOutsidePlane);
    }

    void classifyInterpolated(CaveCarveScratch scratch, int sampleStep) {
        CaveDensityPlane plane = scratch.plane;
        CaveAdaptiveGeometry geometry = prepareGeometry(scratch, sampleStep);
        for (int index = 0; index < plane.count; index++) {
            double predictedDensity = geometry.interpolate(scratch.adaptivePlaneDensity, plane.columns[index]);
            plane.carved[index] = predictedDensity <= plane.thresholdLimits[index] * field.inverseNormalization;
        }
    }

    private static CaveAdaptiveGeometry prepareGeometry(CaveCarveScratch scratch, int sampleStep) {
        int axisCells = CaveAdaptiveGeometry.axisCells(sampleStep);
        scratch.geometry.prepare(sampleStep, axisCells, axisCells + 1);
        return scratch.geometry;
    }

    private void sampleAnchors(CaveCarveScratch scratch, int sampleStep) {
        CaveDensityPlane plane = scratch.plane;
        int axisSamples = CaveAdaptiveGeometry.axisCells(sampleStep) + 1;
        int[] bounds = prepareAnchorBounds(scratch, sampleStep);
        for (int sampleXIndex = bounds[0]; sampleXIndex <= bounds[1]; sampleXIndex++) {
            int x = plane.x0 + Math.min(sampleXIndex * sampleStep, 16);
            int rowOffset = sampleXIndex * axisSamples;
            for (int sampleZIndex = bounds[2]; sampleZIndex <= bounds[3]; sampleZIndex++) {
                int z = plane.z0 + Math.min(sampleZIndex * sampleStep, 16);
                scratch.adaptivePlaneDensity[rowOffset + sampleZIndex] = latticeCache.planeDensity(scratch, x, plane.y, z);
            }
        }
    }

    private static int[] prepareAnchorBounds(CaveCarveScratch scratch, int sampleStep) {
        CaveDensityPlane plane = scratch.plane;
        int axisCells = CaveAdaptiveGeometry.axisCells(sampleStep);
        CaveAdaptiveGeometry geometry = prepareGeometry(scratch, sampleStep);
        int minSampleX = axisCells;
        int maxSampleX = 0;
        int minSampleZ = axisCells;
        int maxSampleZ = 0;
        for (int index = 0; index < plane.count; index++) {
            int column = plane.columns[index];
            minSampleX = Math.min(minSampleX, geometry.cellX[column]);
            maxSampleX = Math.max(maxSampleX, geometry.cellX[column] + 1);
            minSampleZ = Math.min(minSampleZ, geometry.cellZ[column]);
            maxSampleZ = Math.max(maxSampleZ, geometry.cellZ[column] + 1);
        }
        int[] bounds = scratch.adaptivePlaneSampleBounds;
        bounds[0] = minSampleX;
        bounds[1] = maxSampleX;
        bounds[2] = minSampleZ;
        bounds[3] = maxSampleZ;
        return bounds;
    }

    private void classifyBounded(CaveCarveScratch scratch, int sampleStep, double thresholdMargin, int modulesOutsidePlane) {
        CaveDensityPlane plane = scratch.plane;
        CaveAdaptiveGeometry geometry = prepareGeometry(scratch, sampleStep);
        double minRemaining = modulesOutsidePlane == 0 ? 0D : scratch.modules.remainingMin[0] * field.inverseNormalization;
        double maxRemaining = modulesOutsidePlane == 0 ? 0D : scratch.modules.remainingMax[0] * field.inverseNormalization;
        for (int index = 0; index < plane.count; index++) {
            int column = plane.columns[index];
            scratch.adaptivePlanePrediction[index] = geometry.interpolate(scratch.adaptivePlaneDensity, column);
            scratch.adaptivePlaneAmbiguity[index] = thresholdMargin
                    + (geometry.anchorRange(scratch.adaptivePlaneDensity, column) * LOCAL_RANGE_SCALE);
        }
        for (int index = 0; index < plane.count; index++) {
            plane.carved[index] = classifyBoundedColumn(scratch, index, sampleStep, minRemaining, maxRemaining);
        }
    }

    private boolean classifyBoundedColumn(CaveCarveScratch scratch, int index, int sampleStep, double minRemaining, double maxRemaining) {
        CaveDensityPlane plane = scratch.plane;
        int x = plane.blockX(index);
        int z = plane.blockZ(index);
        double threshold = plane.thresholdLimits[index] * field.inverseNormalization;
        double predictedDensity = scratch.adaptivePlanePrediction[index];
        double ambiguityMargin = scratch.adaptivePlaneAmbiguity[index];
        if (isAnchorColumn(x - plane.x0, z - plane.z0, sampleStep)) {
            return sampler.isCarvedFromPlaneDensity(scratch, x, plane.y, z, threshold, predictedDensity);
        }
        if ((predictedDensity + maxRemaining) <= threshold - ambiguityMargin) {
            return true;
        }
        if ((predictedDensity + minRemaining) > threshold + ambiguityMargin) {
            return false;
        }
        if (sampleStep >= DEEP_SAMPLE_STEP) {
            return predictedDensity <= threshold;
        }
        return sampler.isCarved(scratch, x, plane.y, z, plane.thresholdLimits[index]);
    }

    private static boolean isAnchorColumn(int localX, int localZ, int sampleStep) {
        if ((sampleStep & (sampleStep - 1)) == 0) {
            int mask = sampleStep - 1;
            return (localX & mask) == 0 && (localZ & mask) == 0;
        }
        return localX % sampleStep == 0 && localZ % sampleStep == 0;
    }

    void prepareVerticalDensityPlane(CaveCarveScratch scratch, int x0, int z0, int y) {
        int anchoredLower = (int) (Math.floorDiv((long) y + worldMinimumY, verticalDensityStep)
                * verticalDensityStep - worldMinimumY);
        int upper = moduleBandCeiling(y, Math.min(densityMaximumY, anchoredLower + verticalDensityStep));
        int lower = moduleBandFloor(y, Math.max(0, anchoredLower));
        CaveVerticalPlanes planes = scratch.verticalPlanes;
        planes.moveTo(x0, z0);
        planes.promoteUpperTo(lower);
        if (planes.lowerY != lower) {
            planes.lowerY = Integer.MIN_VALUE;
            sampleVerticalAnchors(scratch, x0, z0, lower, planes.lower);
            planes.lowerY = lower;
        }
        if (y == lower) {
            System.arraycopy(planes.lower, 0, scratch.adaptivePlaneDensity, 0, CaveVerticalPlanes.ANCHORS);
            return;
        }
        if (planes.upperY != upper) {
            planes.upperY = Integer.MIN_VALUE;
            sampleVerticalAnchors(scratch, x0, z0, upper, planes.upper);
            planes.upperY = upper;
        }
        planes.interpolate(y, lower, upper, scratch.adaptivePlaneDensity);
    }

    private int moduleBandFloor(int y, int floor) {
        int bandFloor = floor;
        for (CaveFieldModuleState module : field.modules) {
            if (y < module.minY) {
                continue;
            }
            bandFloor = Math.max(bandFloor, y > module.maxY ? module.maxY + 1 : module.minY);
        }
        return bandFloor;
    }

    private int moduleBandCeiling(int y, int ceiling) {
        int bandCeiling = ceiling;
        for (CaveFieldModuleState module : field.modules) {
            if (y < module.minY) {
                bandCeiling = Math.min(bandCeiling, module.minY - 1);
            } else if (y <= module.maxY) {
                bandCeiling = Math.min(bandCeiling, module.maxY);
            }
        }
        return bandCeiling;
    }

    private void sampleVerticalAnchors(CaveCarveScratch scratch, int x0, int z0, int y, double[] anchors) {
        for (int x = 0; x < VERTICAL_ANCHORS_PER_AXIS; x++) {
            for (int z = 0; z < VERTICAL_ANCHORS_PER_AXIS; z++) {
                anchors[x * VERTICAL_ANCHORS_PER_AXIS + z] = sampler.sample(scratch,
                        x0 + x * DEEP_SAMPLE_STEP, y, z0 + z * DEEP_SAMPLE_STEP);
            }
        }
    }
}
