package art.arcane.iris.pack;

import art.arcane.iris.generation.image.CompiledIrisImageMap;
import art.arcane.iris.generation.image.IrisImageMap;
import art.arcane.iris.generation.image.IrisImageMapApplication;
import art.arcane.iris.generation.image.IrisImageMapOutOfBounds;
import art.arcane.iris.generation.image.IrisImageMapType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.world.IrisWorldBoundary;

import java.util.Set;

/** Rules on where a bound image map lands in the world: its type, its height range and its boundary coverage. */
final class ImageMapPlacementRules {
    private static final double BOUNDARY_INSET_ULPS = 8D;

    private ImageMapPlacementRules() {
    }

    static boolean compatible(IrisImageMapApplication application, IrisImageMapType type) {
        return switch (application) {
            case TERRAIN_HEIGHT -> type == IrisImageMapType.GRAYSCALE_HEIGHT
                    || type == IrisImageMapType.RGB_HEIGHT;
            case BIOME, REGION, SURFACE_BLOCK -> type == IrisImageMapType.COLOR_MAP;
            case MASK -> type == IrisImageMapType.BINARY_MASK
                    || type == IrisImageMapType.GRAYSCALE_MASK
                    || type == IrisImageMapType.ALPHA_MASK;
            case CUSTOM -> true;
        };
    }

    static boolean isGenerationApplication(IrisImageMapApplication application) {
        return application != IrisImageMapApplication.CUSTOM;
    }

    static void validateTerrainHeightRange(
            String context,
            IrisDimension dimension,
            IrisImageMap definition,
            Set<String> blockingErrors
    ) {
        if (definition.getType() != IrisImageMapType.GRAYSCALE_HEIGHT
                && definition.getType() != IrisImageMapType.RGB_HEIGHT) {
            return;
        }
        IrisRange dimensionHeight = dimension.getDimensionHeight();
        double minimumHeight = definition.getMinimumHeight();
        double maximumHeight = definition.getMaximumHeight();
        double verticalOffset = definition.getVerticalOffset();
        if (dimensionHeight == null
                || !Double.isFinite(minimumHeight)
                || !Double.isFinite(maximumHeight)
                || !Double.isFinite(verticalOffset)
                || maximumHeight < minimumHeight) {
            return;
        }
        double effectiveMinimum = minimumHeight + verticalOffset;
        double effectiveMaximum = maximumHeight + verticalOffset;
        if (definition.isClamp()) {
            effectiveMinimum = Math.max(minimumHeight, Math.min(maximumHeight, effectiveMinimum));
            effectiveMaximum = Math.max(minimumHeight, Math.min(maximumHeight, effectiveMaximum));
        }
        if (effectiveMinimum < dimensionHeight.getMin() || effectiveMaximum > dimensionHeight.getMax()) {
            blockingErrors.add(context + " produces world Y " + effectiveMinimum + ".." + effectiveMaximum
                    + " after verticalOffset and clamp; the owning dimension allows "
                    + dimensionHeight.getMin() + ".." + dimensionHeight.getMax() + ".");
        }
    }

    static void validateBoundaryCoverage(
            String context,
            IrisWorldBoundary configuredBoundary,
            IrisImageMap definition,
            CompiledIrisImageMap compiled,
            Set<String> blockingErrors,
            Set<String> warnings
    ) {
        boolean requiresCoverage = definition.getOutOfBounds() == IrisImageMapOutOfBounds.ERROR;
        if (configuredBoundary == null) {
            if (requiresCoverage) {
                blockingErrors.add(context
                        + " uses outOfBounds=ERROR and requires a configured worldBoundary.");
            }
            return;
        }
        IrisWorldBoundary boundary;
        try {
            boundary = IrisWorldBoundary.snapshot(configuredBoundary);
        } catch (IllegalArgumentException ignored) {
            return;
        }
        double insetX = boundaryInset(boundary.minimumX(), boundary.maximumX());
        double insetZ = boundaryInset(boundary.minimumZ(), boundary.maximumZ());
        double minimumX = boundary.minimumX() + insetX;
        double maximumX = boundary.maximumX() - insetX;
        double minimumZ = boundary.minimumZ() + insetZ;
        double maximumZ = boundary.maximumZ() - insetZ;
        boolean covers = compiled.containsWorldForSampling(minimumX, minimumZ)
                && compiled.containsWorldForSampling(minimumX, maximumZ)
                && compiled.containsWorldForSampling(maximumX, minimumZ)
                && compiled.containsWorldForSampling(maximumX, maximumZ);
        if (!covers) {
            String issue = context + " source footprint does not cover the configured worldBoundary.";
            if (requiresCoverage) {
                blockingErrors.add(issue);
            } else {
                warnings.add(issue);
            }
        }
    }

    private static double boundaryInset(double minimum, double maximum) {
        return Math.max(Math.ulp(minimum), Math.ulp(maximum)) * BOUNDARY_INSET_ULPS;
    }
}
