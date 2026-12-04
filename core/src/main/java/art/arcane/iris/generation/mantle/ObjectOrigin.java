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

import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.volmlib.util.math.RNG;

/**
 * One source chunk's object pass: where its placements write, the chunk's seeded random stream that every placer
 * draws from in order, and whether its decisions are traced.
 */
record ObjectOrigin(ObjectPassPlacer writer, RNG rng, int chunkX, int chunkZ, IrisComplex complex, boolean traceRegen) {
    static final int CHUNK_WIDTH = 16;

    int minBlockX() {
        return chunkX << 4;
    }

    int minBlockZ() {
        return chunkZ << 4;
    }

    int randomBlockX() {
        return rng.i(minBlockX(), minBlockX() + CHUNK_WIDTH);
    }

    int randomBlockZ() {
        return rng.i(minBlockZ(), minBlockZ() + CHUNK_WIDTH);
    }

    int placementId() {
        return rng.i(0, Integer.MAX_VALUE);
    }

    boolean golden() {
        return GoldenDebugObjectPlacer.isGoldenDebugChunk(chunkX, chunkZ);
    }
}
