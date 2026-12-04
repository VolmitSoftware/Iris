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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.interpolation.IrisInterpolation;
import art.arcane.volmlib.util.stream.ProceduralStream;

/**
 * The height window a region's shore biomes cover above the fluid surface.
 */
final class ShoreBand {
    static final double NOISE_LOWEST = -0.5D;
    static final double NOISE_HIGHEST = 1.5D;
    /** The slope streams measure the rise across a run of this many blocks, so gradient is slope over run. */
    private static final double SLOPE_RUN = 3D;
    /** A sheer coast would let shoreMinimumWidth buy unbounded height, so the shore band stops climbing here. */
    private static final double MAX_GRADIENT = 3D;

    private ShoreBand() {
    }

    /**
     * The highest column the shore band still covers. Shore height alone is a vertical window, so a steep
     * coast gets a beach only a fraction of a block wide; shoreMinimumWidth trades the local gradient back into
     * height so the beach keeps that width across the ground. Zero width never reads the slope, and neither
     * does a column that is already inside the vertical window or too high for any widening to reach.
     */
    static double top(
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
                || height > bandTop + shoreMinimumWidth * MAX_GRADIENT) {
            return bandTop;
        }

        return bandTop + shoreMinimumWidth * Math.min(shoreSlopes.getDouble(x, z) / SLOPE_RUN, MAX_GRADIENT);
    }

    static boolean above(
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
            double lowestTop = fluidHeight + heightAt(minimum, maximum, NOISE_LOWEST);
            double highestTop = fluidHeight + heightAt(minimum, maximum, NOISE_HIGHEST);
            if (height > Math.max(lowestTop, highestTop)) {
                return true;
            }
            if (height <= Math.min(lowestTop, highestTop)) {
                return false;
            }
        }
        return height > top(height, region, x, z, fluidHeight, shoreSlopes);
    }

    private static double heightAt(double minimum, double maximum, double noise) {
        return minimum == maximum ? minimum : IrisInterpolation.lerp(minimum, maximum, noise);
    }
}
