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

import art.arcane.iris.generation.cave.IrisCaveFieldModule;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.volmlib.util.noise.program.NoiseProgram;

/**
 * The compiled cave density: base and detail noise plus the vertical-band modules, with their weights and the
 * normalisation that maps the weighted sum into the threshold range. Evaluates the field at single points and over
 * lattice batches; where the points come from (warped or not) is the sampler's concern.
 */
final class CaveDensityField {
    final NoiseProgram baseDensity;
    final NoiseProgram detailDensity;
    final CaveFieldModuleState[] modules;
    final double baseWeight;
    final double detailWeight;
    final double normalizationFactor;
    final double inverseNormalization;
    final boolean fixedStyles;
    private final double detailMinContribution;
    private final double detailMaxContribution;

    CaveDensityField(NoiseProgram baseDensity, NoiseProgram detailDensity, CaveFieldModuleState[] modules, IrisCaveProfile profile) {
        this.baseDensity = baseDensity;
        this.detailDensity = detailDensity;
        this.modules = modules;
        this.baseWeight = profile.getBaseWeight();
        this.detailWeight = profile.getDetailWeight();
        this.normalizationFactor = normalization(baseWeight, detailWeight, modules);
        this.inverseNormalization = 1D / normalizationFactor;
        this.detailMinContribution = -detailWeight;
        this.detailMaxContribution = detailWeight;
        this.fixedStyles = hasFixedStyles(profile);
    }

    static boolean hasFixedStyles(IrisCaveProfile profile) {
        if (!isFixed(profile.getBaseDensityStyle()) || !isFixed(profile.getDetailDensityStyle())
                || !isFixed(profile.getWarpStyle()) || !isFixed(profile.getSurfaceBreakStyle())
                || !isFixed(profile.getDensityThreshold().getStyle())) {
            return false;
        }
        for (IrisCaveFieldModule module : profile.getModules()) {
            if (!isFixed(module.getStyle())) {
                return false;
            }
        }
        return true;
    }

    private static boolean isFixed(IrisGeneratorStyle style) {
        for (IrisGeneratorStyle current = style; current != null; current = current.getFracture()) {
            if (current.getExpression() != null) {
                return false;
            }
        }
        return true;
    }

    private static double normalization(double baseWeight, double detailWeight, CaveFieldModuleState[] modules) {
        double weight = Math.abs(baseWeight) + Math.abs(detailWeight);
        for (CaveFieldModuleState module : modules) {
            weight += Math.abs(module.weight);
        }
        return weight <= 0 ? 1 : weight;
    }

    boolean hasModules() {
        return modules.length > 0;
    }

    int selectModules(CaveModuleBand band, int y) {
        return band.select(modules, y);
    }

    double weightedBaseAndDetail(double x, double y, double z) {
        double density = baseDensity.sampleSigned3D(x, y, z) * baseWeight;
        density += detailDensity.sampleSigned3D(x, y, z) * detailWeight;
        return density;
    }

    double addModules(double density, double x, double y, double z, CaveModuleBand band) {
        double total = density;
        for (int index = 0; index < band.count; index++) {
            CaveFieldModuleState module = band.modules[index];
            total += weightedModuleDensity(module, module.density.sampleSigned3D(x, y, z));
        }
        return total;
    }

    boolean isCarved(double x, double y, double z, double thresholdLimit) {
        double density = baseDensity.sampleSigned3D(x, y, z) * baseWeight;
        if ((density + detailMinContribution) > thresholdLimit) {
            return false;
        }
        if ((density + detailMaxContribution) <= thresholdLimit) {
            return true;
        }

        density += detailDensity.sampleSigned3D(x, y, z) * detailWeight;
        return density <= thresholdLimit;
    }

    boolean isCarved(double x, double y, double z, double thresholdLimit, CaveModuleBand band) {
        double[] remainingMin = band.remainingMin;
        double[] remainingMax = band.remainingMax;
        double density = baseDensity.sampleSigned3D(x, y, z) * baseWeight;
        if ((density + detailMinContribution + remainingMin[0]) > thresholdLimit) {
            return false;
        }
        if ((density + detailMaxContribution + remainingMax[0]) <= thresholdLimit) {
            return true;
        }

        density += detailDensity.sampleSigned3D(x, y, z) * detailWeight;
        if ((density + remainingMin[0]) > thresholdLimit) {
            return false;
        }
        if ((density + remainingMax[0]) <= thresholdLimit) {
            return true;
        }

        for (int index = 0; index < band.count; index++) {
            density += band.modules[index].sample(x, y, z);
            if ((density + remainingMin[index + 1]) > thresholdLimit) {
                return false;
            }
            if ((density + remainingMax[index + 1]) <= thresholdLimit) {
                return true;
            }
        }

        return density <= thresholdLimit;
    }

    boolean isCarvedAddingModules(double density, double threshold, double x, double y, double z, CaveModuleBand band) {
        double minRemaining = band.remainingMin[0] * inverseNormalization;
        double maxRemaining = band.remainingMax[0] * inverseNormalization;
        if ((density + minRemaining) > threshold) {
            return false;
        }
        if ((density + maxRemaining) <= threshold) {
            return true;
        }

        double total = density;
        for (int index = 0; index < band.count; index++) {
            total += band.modules[index].sample(x, y, z) * inverseNormalization;
            if ((total + (band.remainingMin[index + 1] * inverseNormalization)) > threshold) {
                return false;
            }
            if ((total + (band.remainingMax[index + 1] * inverseNormalization)) <= threshold) {
                return true;
            }
        }

        return total <= threshold;
    }

    void fillWeightedBaseAndDetail(CaveLatticeBatch batch, int count) {
        double[] density = batch.density;
        double[] values = batch.values;
        baseDensity.fillPoints3D(batch.noise, batch.warpedX, batch.warpedY, batch.warpedZ, count, values);
        for (int index = 0; index < count; index++) {
            density[index] = values[index] * baseWeight;
        }
        detailDensity.fillPoints3D(batch.noise, batch.warpedX, batch.warpedY, batch.warpedZ, count, values);
        for (int index = 0; index < count; index++) {
            density[index] += values[index] * detailWeight;
        }
    }

    void addModules(CaveLatticeBatch batch, int count) {
        for (CaveFieldModuleState module : modules) {
            addModule(batch, module, count);
        }
    }

    void normalize(CaveLatticeBatch batch, int count) {
        double[] density = batch.density;
        for (int index = 0; index < count; index++) {
            density[index] = density[index] * inverseNormalization;
        }
    }

    private static void addModule(CaveLatticeBatch batch, CaveFieldModuleState module, int count) {
        int inBand = selectPointsInBand(batch, module, count);
        if (inBand == 0) {
            return;
        }
        double[] density = batch.density;
        double[] values = batch.values;
        if (inBand == count) {
            module.density.fillPoints3D(batch.noise, batch.warpedX, batch.warpedY, batch.warpedZ, count, values);
            for (int index = 0; index < count; index++) {
                density[index] += weightedModuleDensity(module, values[index]);
            }
            return;
        }
        int[] band = batch.pointIndex;
        for (int slot = 0; slot < inBand; slot++) {
            int index = band[slot];
            batch.pointX[slot] = batch.warpedX[index];
            batch.pointY[slot] = batch.warpedY[index];
            batch.pointZ[slot] = batch.warpedZ[index];
        }
        module.density.fillPoints3D(batch.noise, batch.pointX, batch.pointY, batch.pointZ, inBand, values);
        for (int slot = 0; slot < inBand; slot++) {
            density[band[slot]] += weightedModuleDensity(module, values[slot]);
        }
    }

    private static int selectPointsInBand(CaveLatticeBatch batch, CaveFieldModuleState module, int count) {
        int inBand = 0;
        for (int index = 0; index < count; index++) {
            int y = batch.y[index];
            if (y >= module.minY && y <= module.maxY) {
                batch.pointIndex[inBand++] = index;
            }
        }
        return inBand;
    }

    private static double weightedModuleDensity(CaveFieldModuleState module, double sampled) {
        double moduleDensity = sampled - module.threshold;
        if (module.invert) {
            moduleDensity = -moduleDensity;
        }
        return moduleDensity * module.weight;
    }
}
