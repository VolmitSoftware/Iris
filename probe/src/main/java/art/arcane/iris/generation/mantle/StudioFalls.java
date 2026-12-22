/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.FluidSeams;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;

/**
 * Reads the fall plan of the terrain pass without generating a chunk. A fall can cover a sealed riverbed with another fluid.
 */
public final class StudioFalls {
    private static final int CHUNK_AREA = 256;
    private static final int HEAD_AREA = 18 * 18;

    private StudioFalls() {
    }

    public static String[] surface(Engine engine, int cx, int cz, ChunkWaterRaster own) {
        if (!MantleHydrologyComponent.isEnabledFor(engine.getDimension())) {
            return null;
        }
        IrisComplex complex = engine.getComplex();
        if (!complex.allowsMantleChunkWrite(cx, cz)) {
            return null;
        }
        HydrologyRuntime runtime = complex.getHydrologyRuntime();
        ChunkWaterRaster[] around = new ChunkWaterRaster[9];
        for (int slot = 0; slot < around.length; slot++) {
            ChunkWaterRaster raster = slot == 4 ? own : runtime.rasterSnapshot(cx + slot % 3 - 1, cz + slot / 3 - 1);
            if (raster.provisional()) {
                return null;
            }
            around[slot] = raster;
        }
        int[] heads = new int[HEAD_AREA];
        complex.effectiveWaterHeads(cx, cz, around, heads);
        MantleHydrologyComponent.Falls falls = MantleHydrologyComponent.plan(cx, cz, engine.getTarget().getHeight(), heads);
        if (falls == null) {
            return null;
        }
        String[] materials = new String[CHUNK_AREA];
        for (int i = 0; i < materials.length; i++) {
            if (!falls.falling(i) || isDry(engine, falls, i)) {
                continue;
            }
            int x = falls.sourceX(i);
            int z = falls.sourceZ(i);
            ChunkWaterRaster source = around[((z >> 4) - cz + 1) * 3 + (x >> 4) - cx + 1];
            String profile = FluidSeams.fallingFluid(runtime.settings().seams(),
                    source.fluid(x & 15, z & 15), own.fluid(i & 15, i >> 4));
            materials[i] = complex.resolveWaterFluid(profile, x, z).key();
        }
        return materials;
    }

    private static boolean isDry(Engine engine, MantleHydrologyComponent.Falls falls, int column) {
        SubterrainPlanner planner = engine.getComplex().getSubterrainPlanner();
        if (planner == null || planner.isEmpty()) {
            return false;
        }
        int y = falls.top()[column];
        while (y >= falls.bottom()[column]
                && planner.sample(falls.blockX(column), y + engine.getWorld().minHeight(), falls.blockZ(column)).owned()) {
            y--;
        }
        return y < falls.bottom()[column];
    }
}
