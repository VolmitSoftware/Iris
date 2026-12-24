package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.interpolation.IrisInterpolation;
import art.arcane.volmlib.util.stream.ProceduralStream;

/** Which biome list of its region a column takes its surface from, once the height of the ground is known. */
public final class SurfaceBiomes {
    /** The slope streams measure the rise across a run of this many blocks, so gradient is slope over run. */
    private static final double SLOPE_RUN = 3D;
    /** A sheer coast would let shoreMinimumWidth buy unbounded height, so the shore band stops climbing here. */
    private static final double MAX_SHORE_BAND_GRADIENT = 3D;
    static final double SHORE_NOISE_LOWEST = -0.5D;
    static final double SHORE_NOISE_HIGHEST = 1.5D;

    private SurfaceBiomes() {
    }

    /**
     * The highest column the shore band still covers. Shore height alone is a vertical window, so a steep
     * coast gets a beach only a fraction of a block wide; shoreMinimumWidth trades the local gradient back into
     * height so the beach keeps that width across the ground. Zero width never reads the slope, and neither
     * does a column that is already inside the vertical window or too high for any widening to reach.
     */
    static double shoreBandTop(
            double height,
            IrisRegion region,
            double x,
            double z,
            double fluidHeight,
            ProceduralStream<Double> shoreSlopes
    ) {
        double bandTop = fluidHeight + region.getShoreHeight(x, z);
        double shoreMinimumWidth = region.getShoreMinimumWidth();

        if (shoreMinimumWidth <= 0
                || height <= bandTop
                || height < fluidHeight - 1
                || height > bandTop + shoreMinimumWidth * MAX_SHORE_BAND_GRADIENT) {
            return bandTop;
        }

        return bandTop + shoreMinimumWidth * Math.min(shoreSlopes.getDouble(x, z) / SLOPE_RUN, MAX_SHORE_BAND_GRADIENT);
    }

    static boolean aboveShoreBand(
            double height,
            IrisRegion region,
            double x,
            double z,
            double fluidHeight,
            ProceduralStream<Double> shoreSlopes
    ) {
        if (region.getShoreMinimumWidth() <= 0) {
            double minimum = region.getShoreHeightMin();
            double maximum = region.getShoreHeightMax();
            double lowestTop = fluidHeight + shoreHeightAt(minimum, maximum, SHORE_NOISE_LOWEST);
            double highestTop = fluidHeight + shoreHeightAt(minimum, maximum, SHORE_NOISE_HIGHEST);
            if (height > Math.max(lowestTop, highestTop)) {
                return true;
            }
            if (height <= Math.min(lowestTop, highestTop)) {
                return false;
            }
        }
        return height > shoreBandTop(height, region, x, z, fluidHeight, shoreSlopes);
    }

    private static double shoreHeightAt(double minimum, double maximum, double noise) {
        return minimum == maximum ? minimum : IrisInterpolation.lerp(minimum, maximum, noise);
    }

    public static IrisBiome resolve(
            double height,
            IrisBiome biome,
            IrisRegion region,
            double x,
            double z,
            double fluidHeight,
            ProceduralStream<IrisBiome> landBiomes,
            ProceduralStream<IrisBiome> seaBiomes,
            ProceduralStream<IrisBiome> shoreBiomes,
            ProceduralStream<Double> shoreSlopes
    ) {
        if (biome == null || region == null) {
            return biome;
        }

        if (wetland(biome) && !belowFloor(height, fluidHeight, biome.getSurfaceFloorOffset())) {
            return biome;
        }

        if (height >= fluidHeight - 1 && !biome.isShore()) {
            if (!aboveShoreBand(height, region, x, z, fluidHeight, shoreSlopes)) {
                return convertedOrKept(shoreBiomes.get(x, z), biome);
            }
            if (!biome.isLand()) {
                return landBiomes.get(x, z);
            }
        } else if (!biome.isLand() && aboveShoreBand(height, region, x, z, fluidHeight, shoreSlopes)) {
            return landBiomes.get(x, z);
        }

        if (height < fluidHeight && !biome.isAquatic()) {
            return convertedOrKept(seaBiomes.get(x, z), biome);
        }

        if (height == fluidHeight && !biome.isShore()) {
            return convertedOrKept(shoreBiomes.get(x, z), biome);
        }

        return biome;
    }

    /**
     * A land biome whose generators reach below fluid height, such as a swamp. Its own range is its surface: no
     * shore or sea swap above its floor. Below the floor the column is only that deep through blending.
     */
    static boolean wetland(IrisBiome biome) {
        return biome.isLand() && biome.getSurfaceFloorOffset() < 0;
    }

    // The terrain actuator tops a column at Math.round(height), so the floor compares that block, not the raw height.
    private static boolean belowFloor(double height, double fluidHeight, int floor) {
        return Math.round(height) < fluidHeight + floor;
    }

    /**
     * A wetland column below its own surface floor that still carries the wetland, because the region lists no sea
     * biome to turn it into or inland water held it. Its surface content ends there: no land objects and no land
     * surface decorators, only the sea floor and sea surface decoration a submerged land column gets.
     */
    static boolean belowSurfaceFloor(double height, IrisBiome biome, double fluidHeight) {
        return biome != null && wetland(biome) && belowFloor(height, fluidHeight, biome.getSurfaceFloorOffset());
    }

    // A null conversion comes from RegionBiomes.NONE: the region lists no biomes of that type, so the column keeps its own.
    private static IrisBiome convertedOrKept(IrisBiome converted, IrisBiome biome) {
        return converted == null ? biome : converted;
    }
}
