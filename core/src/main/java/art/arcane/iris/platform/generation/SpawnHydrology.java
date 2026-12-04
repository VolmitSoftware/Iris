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

package art.arcane.iris.platform.generation;

import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngine;
import org.jetbrains.annotations.Nullable;

/** Nearest-first hydrology planning around a new world's initial spawn. */
final class SpawnHydrology {
    private static final int SPAWN_HYDROLOGY_REACH_BLOCKS = 256;

    private SpawnHydrology() {
    }

    static @Nullable HydrologyRuntime enabledRuntime(Engine engine) {
        IrisComplex complex = engine.getComplex();
        HydrologyRuntime hydrology = complex == null ? null : complex.getHydrologyRuntime();
        if (hydrology == null || !hydrology.enabled()) {
            return null;
        }
        return hydrology;
    }

    static boolean isServedBy(Engine engine, HydrologyRuntime hydrology) {
        IrisComplex complex = engine.getComplex();
        return complex != null && complex.getHydrologyRuntime() == hydrology;
    }

    static void prepareAround(Engine engine, HydrologyRuntime hydrology, int spawnX, int spawnZ, boolean entryHydrology) {
        if (entryHydrology && engine instanceof IrisEngine irisEngine) {
            irisEngine.startEntryHydrology(spawnX, spawnZ);
            return;
        }
        hydrology.prepareWindowsAround(
                (spawnX - SPAWN_HYDROLOGY_REACH_BLOCKS) >> 4,
                (spawnZ - SPAWN_HYDROLOGY_REACH_BLOCKS) >> 4,
                (spawnX + SPAWN_HYDROLOGY_REACH_BLOCKS - 1) >> 4,
                (spawnZ + SPAWN_HYDROLOGY_REACH_BLOCKS - 1) >> 4,
                1
        );
    }
}
