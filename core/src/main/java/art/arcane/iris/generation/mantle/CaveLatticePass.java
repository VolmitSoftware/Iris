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
import art.arcane.volmlib.util.matter.MatterSlice;

/**
 * Coarse carving for large sample steps: one density sample per 2x2 tile every {@code step} blocks, stamped onto
 * that height and the one above it wherever the tile's columns fall under their threshold.
 */
final class CaveLatticePass {
    private static final int TILE_SIZE = 2;
    private static final int STAMPED_ROWS_ABOVE_SAMPLE = 1;

    private final CaveDensitySampler sampler;
    private final CaveParallelDensity parallel;
    private final CaveMatterResolver matter;

    CaveLatticePass(CaveDensitySampler sampler, CaveParallelDensity parallel, CaveMatterResolver matter) {
        this.sampler = sampler;
        this.parallel = parallel;
        this.matter = matter;
    }

    int carve(CaveCarveScratch scratch, int step) {
        CaveColumnPlan columns = scratch.columns;
        double[] latticeDensity = parallel.sampleLattice(columns, step);
        int rows = (columns.maxY - columns.minY) / step + 1;
        int carved = 0;
        for (int localX = 0; localX < 16; localX += TILE_SIZE) {
            for (int localZ = 0; localZ < 16; localZ += TILE_SIZE) {
                if (!scratch.latticeTile.collect(columns, localX, localZ)) {
                    continue;
                }
                int sampleOffset = latticeDensity == null ? -1 : CaveParallelDensity.tileOf(localX, localZ) * rows;
                carved += carveTile(scratch, localX, localZ, step, latticeDensity, sampleOffset);
            }
        }
        return carved;
    }

    private int carveTile(CaveCarveScratch scratch, int localX, int localZ, int step, double[] latticeDensity, int sampleOffset) {
        CaveColumnPlan columns = scratch.columns;
        int x = columns.x0 + localX;
        int z = columns.z0 + localZ;
        int carved = 0;
        for (int y = columns.minY; y <= scratch.latticeTile.maxY; y += step) {
            double density = latticeDensity == null
                    ? sampler.sample(scratch, x, y, z)
                    : latticeDensity[sampleOffset + (y - columns.minY) / step];
            int stampMaxY = Math.min(columns.maxY, y + STAMPED_ROWS_ABOVE_SAMPLE);
            for (int stampY = y; stampY <= stampMaxY; stampY++) {
                carved += stampRow(scratch, stampY, density);
            }
        }
        return carved;
    }

    private int stampRow(CaveCarveScratch scratch, int y, double density) {
        CaveColumnPlan columns = scratch.columns;
        CaveLatticeTile tile = scratch.latticeTile;
        MatterSlice<MatterCavern> slice = columns.sliceAt(y);
        int carved = 0;
        for (int index = 0; index < tile.count; index++) {
            int column = tile.columns[index];
            if (y > tile.topY[index] || columns.isProtected(column, y)) {
                continue;
            }
            double threshold = columns.localThreshold(column, y);
            if (density > threshold) {
                continue;
            }
            matter.write(columns, slice, column, y, matter.resolve(scratch, columns, column, y, threshold));
            carved++;
        }
        return carved;
    }
}
