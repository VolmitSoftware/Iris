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

package art.arcane.iris.modded;

import art.arcane.iris.generation.decoration.IrisSurface;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.structure.placement.LootResolver;
import art.arcane.iris.world.entity.IrisEntity;
import art.arcane.iris.world.entity.IrisEntitySpawn;
import art.arcane.iris.world.entity.IrisSpawner;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeSpawnQueries;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.util.math.RNG;

/** Block checks that decide where in a level an Iris spawner may place an entity. */
final class ModdedSpawnPlacement {
    private static final int UNDERGROUND_ATTEMPTS = 8;
    private static final int MAX_COLUMN_SAMPLES = 128;

    private ModdedSpawnPlacement() {
    }

    static IrisPosition findUndergroundCandidate(NativeWorld level, int chunkX, int chunkZ, RNG random, IrisSurface surface) {
        int minimumY = level.minHeight() + 1;
        for (int attempt = 0; attempt < UNDERGROUND_ATTEMPTS; attempt++) {
            int x = (chunkX << 4) + random.i(1, 15);
            int z = (chunkZ << 4) + random.i(1, 15);
            int maximumY = Math.min(level.maxHeight() - 3, NativeSpawnQueries.surfaceHeight(level, x, z, true) - 1);
            if (maximumY < minimumY) {
                continue;
            }
            int span = maximumY - minimumY + 1;
            int startY = LootResolver.inclusive(random, minimumY, maximumY);
            for (int sample = 0; sample < Math.min(span, MAX_COLUMN_SAMPLES); sample++) {
                int y = minimumY + Math.floorMod(startY - minimumY - sample, span);
                NativeBlockState state = level.getBlock(x, y, z);
                boolean acceptable = surface.isFluid() ? matchesSurface(surface, state)
                        : state != null && state.isAir() && NativeSpawnQueries.solid(level.getBlock(x, y - 1, z))
                        && level.getBlock(x, y + 1, z).isAir();
                if (acceptable) {
                    return new IrisPosition(x, y, z);
                }
            }
        }
        return null;
    }

    static boolean lightAllowed(IrisSpawner spawner, NativeWorld level, int worldX, int worldY, int worldZ) {
        IrisRange range = spawner.getAllowedLightLevels();
        if (range.getMin() > 0 || range.getMax() < 15) {
            return range.contains(NativeSpawnQueries.light(level, worldX, worldY, worldZ));
        }
        return true;
    }

    static boolean surfaceMatches(IrisSurface surface, NativeWorld level, int worldX, int worldY, int worldZ) {
        NativeBlockState below = level.getBlock(worldX, worldY - (surface.isFluid() ? 0 : 1), worldZ);
        return matchesSurface(surface, below);
    }

    static boolean matchesSurface(IrisSurface surface, NativeBlockState below) {
        if (NativeSpawnQueries.solid(below)) {
            return surface == IrisSurface.LAND || surface == IrisSurface.OVERWORLD
                    || (surface == IrisSurface.ANIMAL && NativeSpawnQueries.animalGround(below));
        }
        if (NativeSpawnQueries.lava(below)) {
            return surface == IrisSurface.LAVA;
        }
        if (NativeSpawnQueries.water(below)) {
            return surface == IrisSurface.WATER || surface == IrisSurface.OVERWORLD;
        }
        return false;
    }

    static boolean aboveObstructed(NativeWorld level, int worldX, int worldY, int worldZ) {
        return worldY + 2 >= level.maxHeight() - 1
                || NativeSpawnQueries.solid(level.getBlock(worldX, worldY + 1, worldZ))
                || NativeSpawnQueries.solid(level.getBlock(worldX, worldY + 2, worldZ));
    }

    static boolean matchesUndergroundSurface(IrisEntitySpawn entry, Engine engine, IrisSurface surface) {
        IrisEntity entity = entry.getRealEntity(engine);
        return entity != null && entity.getSurface().isFluid() == surface.isFluid()
                && (!surface.isFluid() || entity.getSurface() == surface);
    }

    static boolean canSpawn(IrisSpawner spawner, Engine engine, int chunkX, int chunkZ, boolean initial) {
        return !spawner.isCompatExcluded() && (initial || spawner.canSpawn(engine, chunkX, chunkZ));
    }
}
