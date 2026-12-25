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

import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.terrain.IrisDimension;

/**
 * What a cave has to know about the world it is carved into. Heights other than {@code bottom} count from the bottom.
 *
 * @param seed        the world's seed for caves
 * @param densityStep how many blocks lie between two density samples of a column
 * @param surface     the ground of a column whose height nobody gave
 */
record CaveWorld(NoiseRuntime noise, long seed, int bottom, int height, int fluidHeight, int lavaHeight, int densityStep,
                 boolean varyWalls, Surface surface) {
    @FunctionalInterface
    interface Surface {
        int at(int x, int z);
    }

    static CaveWorld of(Engine engine) {
        IrisDimension dimension = engine.getDimension();
        return of(PackRuntime.of(engine, engine.getData()), engine.getSeedManager().getCarve(), engine.getWorld().minHeight(),
                engine.getHeight(), dimension, (int x, int z) -> Engine.hostHeight(engine, x, z, true));
    }

    static CaveWorld of(NoiseRuntime noise, long seed, int bottom, int height, IrisDimension dimension, Surface surface) {
        return new CaveWorld(noise, seed, bottom, height, dimension.getFluidHeight(), dimension.getCaveLavaHeight(),
                dimension.getCaveDensitySamplingStep(), dimension.isVaryCaveWalls(), surface);
    }
}
