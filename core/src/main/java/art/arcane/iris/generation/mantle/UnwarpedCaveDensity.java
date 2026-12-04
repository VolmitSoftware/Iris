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

final class UnwarpedCaveDensity implements CaveDensitySampler {
    private final CaveDensityField field;

    UnwarpedCaveDensity(CaveDensityField field) {
        this.field = field;
    }

    @Override
    public double sample(CaveCarveScratch scratch, int x, int y, int z) {
        CaveModuleBand band = scratch.modules;
        int activeModules = field.selectModules(band, y);
        double density = field.weightedBaseAndDetail(x, y, z);
        if (activeModules > 0) {
            density = field.addModules(density, x, y, z, band);
        }
        return density * field.inverseNormalization;
    }

    @Override
    public double samplePlane(CaveCarveScratch scratch, int x, int y, int z) {
        return field.weightedBaseAndDetail(x, y, z) * field.inverseNormalization;
    }

    @Override
    public void samplePlaneLattice(CaveLatticeBatch batch, CaveDensityLattice lattice, int x0, int z0, int count) {
        placeAtCorners(batch, x0, z0);
        field.fillWeightedBaseAndDetail(batch, count);
        field.normalize(batch, count);
    }

    private static void placeAtCorners(CaveLatticeBatch batch, int x0, int z0) {
        for (int corner = 0; corner < CaveDensityLattice.CORNERS; corner++) {
            double x = CaveDensityLattice.cornerX(x0, corner);
            double z = CaveDensityLattice.cornerZ(z0, corner);
            for (int index = batch.cornerStart[corner]; index < batch.cornerStart[corner + 1]; index++) {
                batch.warpedX[index] = x;
                batch.warpedY[index] = batch.y[index];
                batch.warpedZ[index] = z;
            }
        }
    }

    @Override
    public boolean isCarved(CaveCarveScratch scratch, int x, int y, int z, double thresholdLimit) {
        CaveModuleBand band = scratch.modules;
        if (field.selectModules(band, y) == 0) {
            return field.isCarved(x, y, z, thresholdLimit);
        }
        return field.isCarved(x, y, z, thresholdLimit, band);
    }

    @Override
    public int modulesOutsidePlane(CaveCarveScratch scratch, int y) {
        return field.selectModules(scratch.modules, y);
    }

    @Override
    public boolean isCarvedFromPlaneDensity(CaveCarveScratch scratch, int x, int y, int z, double threshold, double planeDensity) {
        CaveModuleBand band = scratch.modules;
        if (field.selectModules(band, y) == 0) {
            return planeDensity <= threshold;
        }
        return field.isCarvedAddingModules(planeDensity, threshold, x, y, z, band);
    }
}
