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

final class WarpedCaveDensity implements CaveDensitySampler {
    private final CaveDensityField field;
    private final CaveWarp warp;

    WarpedCaveDensity(CaveDensityField field, CaveWarp warp) {
        this.field = field;
        this.warp = warp;
    }

    @Override
    public double sample(CaveCarveScratch scratch, int x, int y, int z) {
        CaveModuleBand band = scratch.modules;
        int activeModules = field.selectModules(band, y);
        CaveWarpCache warped = scratch.warpCache;
        warp.warp(warped, x, y, z);
        double warpedX = warped.warpedX;
        double warpedY = warped.warpedY;
        double warpedZ = warped.warpedZ;
        double density = field.weightedBaseAndDetail(warpedX, warpedY, warpedZ);
        if (activeModules > 0) {
            density = field.addModules(density, warpedX, warpedY, warpedZ, band);
        }
        return density * field.inverseNormalization;
    }

    @Override
    public double samplePlane(CaveCarveScratch scratch, int x, int y, int z) {
        return sample(scratch, x, y, z);
    }

    @Override
    public void samplePlaneLattice(CaveLatticeBatch batch, CaveDensityLattice lattice, int x0, int z0, int count) {
        warp.warpLattice(batch, lattice, x0, z0);
        field.fillWeightedBaseAndDetail(batch, count);
        field.addModules(batch, count);
        field.normalize(batch, count);
    }

    @Override
    public boolean isCarved(CaveCarveScratch scratch, int x, int y, int z, double thresholdLimit) {
        CaveModuleBand band = scratch.modules;
        int activeModules = field.selectModules(band, y);
        CaveWarpCache warped = scratch.warpCache;
        warp.warp(warped, x, y, z);
        if (activeModules == 0) {
            return field.isCarved(warped.warpedX, warped.warpedY, warped.warpedZ, thresholdLimit);
        }
        return field.isCarved(warped.warpedX, warped.warpedY, warped.warpedZ, thresholdLimit, band);
    }

    @Override
    public int modulesOutsidePlane(CaveCarveScratch scratch, int y) {
        return 0;
    }

    @Override
    public boolean isCarvedFromPlaneDensity(CaveCarveScratch scratch, int x, int y, int z, double threshold, double planeDensity) {
        return planeDensity <= threshold;
    }
}
