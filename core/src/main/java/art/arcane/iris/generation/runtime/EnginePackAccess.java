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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.DataProvider;

import java.nio.file.Path;

/** The pack an engine generates from: its data, its dimension, the runtime derived from it and its seeds. */
public interface EnginePackAccess extends DataProvider {
    /** The runtime objects this engine derived from its pack, or null while no runtime is active. */
    PackRuntime getPackRuntime();

    Path getPackSource();

    IrisDimension getDimension();

    SeedManager getSeedManager();

    IrisBiome getFocus();

    IrisRegion getFocusRegion();

    double getMaxBiomeObjectDensity();

    double getMaxBiomeDecoratorDensity();

    double getMaxBiomeLayerDensity();

    default String getName() {
        return getDimension().getName();
    }
}
