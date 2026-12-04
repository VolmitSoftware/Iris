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

package art.arcane.iris.platform.biome;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.DimensionStackContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;

record EngineBiomeColumns(Engine engine) implements BiomeColumns {
    @Override
    public IrisComplex complex() {
        return engine.getComplex();
    }

    @Override
    public IrisDimension dimension() {
        return engine.getDimension();
    }

    @Override
    public IrisData data() {
        return engine.getData();
    }

    @Override
    public DimensionStackContext stackContext() {
        return engine.getDimensionStackContext();
    }

    @Override
    public int minHeight() {
        return engine.getMinHeight();
    }

    @Override
    public IrisBiome subterrainBiome(int blockX, int internalY, int blockZ) {
        return engine.getSubterrainBiome(blockX, internalY, blockZ);
    }

    @Override
    public int hostHeight(int blockX, int blockZ) {
        return Engine.hostHeight(engine, blockX, blockZ, true);
    }

    @Override
    public IrisBiome hostSurfaceBiome(int blockX, int blockZ) {
        return engine.getHostSurfaceBiome(blockX, blockZ);
    }
}
