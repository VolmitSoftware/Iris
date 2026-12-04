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

import art.arcane.volmlib.util.matter.MatterCavern;

/**
 * The per-column retry when the lattice pass carved nothing: each carving column is sampled every {@code step}
 * blocks and the sample decides the whole step, so thin features the lattice tiles missed still open.
 */
final class CaveFallbackPass {
    private final CaveDensitySampler sampler;
    private final CaveMatterResolver matter;

    CaveFallbackPass(CaveDensitySampler sampler, CaveMatterResolver matter) {
        this.sampler = sampler;
        this.matter = matter;
    }

    int carve(CaveCarveScratch scratch, int step) {
        CaveColumnPlan columns = scratch.columns;
        int carved = 0;
        for (int activeIndex = 0; activeIndex < columns.activeCount; activeIndex++) {
            carved += carveColumn(scratch, columns.activeColumns[activeIndex], step);
        }
        return carved;
    }

    private int carveColumn(CaveCarveScratch scratch, int column, int step) {
        CaveColumnPlan columns = scratch.columns;
        int x = columns.blockX(column);
        int z = columns.blockZ(column);
        int topY = columns.columnMaxY[column];
        int carved = 0;
        for (int y = columns.minY; y <= topY; y += step) {
            double density = sampler.sample(scratch, x, y, z);
            int carveMaxY = Math.min(topY, y + step - 1);
            for (int carveY = y; carveY <= carveMaxY; carveY++) {
                if (carveVoxel(scratch, column, carveY, density)) {
                    carved++;
                }
            }
        }
        return carved;
    }

    private boolean carveVoxel(CaveCarveScratch scratch, int column, int y, double density) {
        CaveColumnPlan columns = scratch.columns;
        if (columns.isProtected(column, y)) {
            return false;
        }
        double threshold = columns.localThreshold(column, y);
        if (density > threshold) {
            return false;
        }
        MatterCavern resolved = matter.resolve(scratch, columns, column, y, threshold);
        matter.write(columns, columns.sliceAt(y), column, y, resolved);
        return true;
    }
}
