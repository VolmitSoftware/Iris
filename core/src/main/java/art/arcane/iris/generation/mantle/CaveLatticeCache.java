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

import java.util.ArrayList;
import java.util.List;

/**
 * The carver's view of the shared {@link CaveDensityGrid}: plane anchors on the 8-block lattice are looked up there
 * before they are sampled, keyed by an owner that identifies the density field bit for bit.
 */
final class CaveLatticeCache {
    private static final int RETAINED_COLUMN_SLOTS_MASK = 3;

    private final CaveDensityGrid grid;
    private final CaveDensityGrid.Owner densityOwner;
    private final CaveDensityGrid.Owner warpOwner;
    private final CaveDensityField field;
    private final CaveDensitySampler sampler;
    private final int densityMaximumY;

    CaveLatticeCache(CaveDensityGrid grid, CaveDensityField field, CaveWarp warp, CaveDensitySampler sampler, int densityMaximumY) {
        this.grid = grid;
        this.field = field;
        this.sampler = sampler;
        this.densityMaximumY = densityMaximumY;
        CaveFieldKey warpKey = CaveFieldKey.of(warp.density);
        this.warpOwner = grid.owner(new WarpFieldKey(warpKey));
        this.densityOwner = grid.owner(new DensityFieldKey(warp.isActive(), warpKey, Double.doubleToRawLongBits(warp.strength),
                CaveFieldKey.of(field.baseDensity), Double.doubleToRawLongBits(field.baseWeight), CaveFieldKey.of(field.detailDensity),
                Double.doubleToRawLongBits(field.detailWeight), Double.doubleToRawLongBits(field.inverseNormalization),
                moduleFieldKeys(field.modules)));
    }

    private static List<ModuleFieldKey> moduleFieldKeys(CaveFieldModuleState[] modules) {
        List<ModuleFieldKey> keys = new ArrayList<>(modules.length);
        for (CaveFieldModuleState module : modules) {
            keys.add(new ModuleFieldKey(CaveFieldKey.of(module.density), module.minY, module.maxY,
                    Double.doubleToRawLongBits(module.weight), Double.doubleToRawLongBits(module.threshold), module.invert));
        }
        return List.copyOf(keys);
    }

    double planeDensity(CaveCarveScratch scratch, int x, int y, int z) {
        int latticeMask = (1 << CaveDensityGrid.LATTICE_SHIFT) - 1;
        if (((x | z) & latticeMask) != 0) {
            return sampler.samplePlane(scratch, x, y, z);
        }
        CaveDensityGrid.Column column = retainedColumn(scratch, x >> CaveDensityGrid.LATTICE_SHIFT, z >> CaveDensityGrid.LATTICE_SHIFT);
        if (column == null) {
            return sampler.samplePlane(scratch, x, y, z);
        }
        double cached = column.get(y);
        if (!Double.isNaN(cached)) {
            return cached;
        }
        double density = sampler.samplePlane(scratch, x, y, z);
        column.set(y, density);
        return density;
    }

    private CaveDensityGrid.Column retainedColumn(CaveCarveScratch scratch, int latticeX, int latticeZ) {
        boolean retain = field.fixedStyles;
        int slot = ((latticeX & RETAINED_COLUMN_SLOTS_MASK) << 2) | (latticeZ & RETAINED_COLUMN_SLOTS_MASK);
        CaveDensityGrid.Column column = retain ? scratch.densityColumns[slot] : null;
        if (column != null && column.matches(densityOwner, latticeX, latticeZ)) {
            return column;
        }
        column = densityColumn(latticeX, latticeZ);
        if (retain) {
            scratch.densityColumns[slot] = column;
        }
        return column;
    }

    CaveDensityGrid.Column densityColumn(int latticeX, int latticeZ) {
        return grid.column(densityOwner, densityMaximumY + 1, latticeX, latticeZ);
    }

    CaveDensityGrid.Column warpColumn(int latticeX, int latticeZ) {
        return grid.warpColumn(warpOwner, densityMaximumY + 2, latticeX, latticeZ);
    }

    CaveDensityGrid.Owner densityOwner() {
        return densityOwner;
    }

    CaveDensityGrid.Owner warpOwner() {
        return warpOwner;
    }

    private record WarpFieldKey(CaveFieldKey field) {
    }

    private record ModuleFieldKey(CaveFieldKey field, int minY, int maxY, long weight, long threshold, boolean invert) {
    }

    private record DensityFieldKey(boolean warp, CaveFieldKey warpField, long warpStrength, CaveFieldKey base, long baseWeight,
                                   CaveFieldKey detail, long detailWeight, long inverseNormalization,
                                   List<ModuleFieldKey> modules) {
    }
}
