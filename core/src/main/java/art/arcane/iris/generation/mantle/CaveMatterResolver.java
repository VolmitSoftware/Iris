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
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;

/**
 * Chooses what a carved voxel becomes: lava or forced air by height, an aquifer where the detail noise and the
 * surrounding density allow standing fluid, otherwise air. Also writes voxels and the flags that parallel
 * classification hands back to the writing thread.
 */
final class CaveMatterResolver {
    static final byte CARVED = 1;
    static final byte FLUID = 2;
    private static final byte LIQUID_AIR = 0;
    private static final byte LIQUID_FLUID = 1;
    private static final byte LIQUID_LAVA = 2;
    private static final byte LIQUID_FORCED_AIR = 3;
    private static final double AQUIFER_BASE_CUTOFF = 0.35D;
    private static final double AQUIFER_DEPTH_CUTOFF_SCALE = 0.2D;
    private static final double AQUIFER_DEPTH_RANGE = 48D;
    private static final double AQUIFER_MAXIMUM_DEPTH_FACTOR = 1.5D;
    private static final double AQUIFER_VERTICAL_NOISE_SCALE = 0.5D;
    private static final double AQUIFER_DEEP_FLOOR_THRESHOLD_DROP = 0.05D;
    private static final int AQUIFER_REQUIRED_SUPPORT = 4;
    private static final int AQUIFER_ALLOWED_SIDE_MISSES = 1;

    final MatterCavern air = new MatterCavern(true, "", LIQUID_AIR);
    final MatterCavern fluid = new MatterCavern(true, "", LIQUID_FLUID);
    final MatterCavern lava = new MatterCavern(true, "", LIQUID_LAVA);
    final MatterCavern forcedAir = new MatterCavern(true, "", LIQUID_FORCED_AIR);
    private final CaveDensityField field;
    private final CaveDensitySampler sampler;
    private final boolean fluidRequiresFloor;
    private final int fluidHeight;
    private final int aquiferCeilingY;

    CaveMatterResolver(CaveDensityField field, CaveDensitySampler sampler, boolean fluidRequiresFloor, int fluidHeight,
                       int aquiferCeilingY) {
        this.field = field;
        this.sampler = sampler;
        this.fluidRequiresFloor = fluidRequiresFloor;
        this.fluidHeight = fluidHeight;
        this.aquiferCeilingY = aquiferCeilingY;
    }

    void prepareMatterByY(CaveColumnPlan columns, boolean allowLava, int lavaHeight) {
        int size = Math.max(0, columns.maxY - columns.minY + 1);
        if (columns.matterByY.length < size) {
            columns.matterByY = new MatterCavern[size];
        }

        MatterCavern[] matterByY = columns.matterByY;
        for (int y = columns.minY; y <= columns.maxY; y++) {
            matterByY[y - columns.minY] = verticalMatter(y, allowLava, lavaHeight);
        }
    }

    private MatterCavern verticalMatter(int y, boolean allowLava, int lavaHeight) {
        if (y > lavaHeight) {
            return air;
        }
        return allowLava ? lava : forcedAir;
    }

    boolean mayHoldFluid(CaveColumnPlan columns, int column, int y) {
        return columns.verticalMatter(y) != lava && y <= columns.fluidMaxY[column];
    }

    MatterCavern resolve(CaveCarveScratch scratch, CaveColumnPlan columns, int column, int y, double threshold) {
        MatterCavern verticalMatter = columns.verticalMatter(y);
        if (verticalMatter != lava
                && y <= columns.fluidMaxY[column]
                && isAquiferCandidate(scratch, columns.blockX(column), y, columns.blockZ(column), threshold)) {
            return fluid;
        }
        return verticalMatter;
    }

    byte classifiedFlags(MatterCavern matter) {
        return matter == fluid ? CARVED | FLUID : CARVED;
    }

    boolean isAquiferCandidate(CaveCarveScratch scratch, int x, int y, int z, double threshold) {
        double depthFactor = Math.max(0D, Math.min(AQUIFER_MAXIMUM_DEPTH_FACTOR, (fluidHeight - y) / AQUIFER_DEPTH_RANGE));
        double cutoff = AQUIFER_BASE_CUTOFF + (depthFactor * AQUIFER_DEPTH_CUTOFF_SCALE);
        if (field.detailDensity.sampleSigned3D(x, y * AQUIFER_VERTICAL_NOISE_SCALE, z) <= cutoff) {
            return false;
        }
        return !fluidRequiresFloor || hasAquiferCupSupport(scratch, x, y, z, threshold);
    }

    boolean hasAquiferCupSupport(CaveCarveScratch scratch, int x, int y, int z, double threshold) {
        if (!isSolid(scratch, x, Math.max(0, y - 1), z, threshold)
                || !isSolid(scratch, x, Math.max(0, y - 2), z, threshold - AQUIFER_DEEP_FLOOR_THRESHOLD_DROP)) {
            return false;
        }

        int support = 0;
        int misses = 0;
        if (isSolid(scratch, x + 1, y, z, threshold)) {
            support++;
        } else {
            misses++;
        }
        if (isSolid(scratch, x - 1, y, z, threshold)) {
            support++;
        } else if (++misses > AQUIFER_ALLOWED_SIDE_MISSES) {
            return false;
        }
        if (isSolid(scratch, x, y, z + 1, threshold)) {
            support++;
        } else if (++misses > AQUIFER_ALLOWED_SIDE_MISSES) {
            return false;
        }
        if (isSolid(scratch, x, y, z - 1, threshold)) {
            support++;
            if (support >= AQUIFER_REQUIRED_SUPPORT) {
                return true;
            }
        } else if (++misses > AQUIFER_ALLOWED_SIDE_MISSES) {
            return false;
        }
        if (isSolid(scratch, x, Math.min(aquiferCeilingY, y + 1), z, threshold)) {
            support++;
        }
        return support >= AQUIFER_REQUIRED_SUPPORT;
    }

    private boolean isSolid(CaveCarveScratch scratch, int x, int y, int z, double threshold) {
        return sampler.sample(scratch, x, y, z) > threshold;
    }

    void write(CaveColumnPlan columns, MatterSlice<MatterCavern> slice, int column, int y, MatterCavern matter) {
        int localX = PowerOfTwoCoordinates.unpackLocal16X(column);
        int localZ = column & 15;
        slice.set(localX, y & 15, localZ, matter);
        if (columns.fluidSupportPlan != null && matter == fluid) {
            columns.fluidSupportPlan.add(localX, y, localZ, fluid, air);
        }
    }

    int writeClassifiedRow(CaveColumnPlan columns, MatterSlice<MatterCavern> slice, byte[] classified, int y) {
        int carved = 0;
        int offset = (y - columns.minY) * 256;
        MatterCavern verticalMatter = columns.verticalMatter(y);
        for (int column = 0; column < 256; column++) {
            byte flags = classified[offset + column];
            if ((flags & CARVED) == 0) {
                continue;
            }
            write(columns, slice, column, y, (flags & FLUID) != 0 ? fluid : verticalMatter);
            carved++;
        }
        return carved;
    }
}
