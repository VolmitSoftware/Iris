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

package art.arcane.iris.platform.bukkit.nms;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.runtime.DimensionStackContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.biome.BiomeColumns;

import java.util.Arrays;
import java.util.Map;

/** One chunk's engine reads, memoized per quart column, and the custom biome holders it has resolved. */
final class BukkitChunkBiomeColumns<H> implements BiomeColumns, CustomBiomeLookup<H> {
    private static final int QUART_COLUMNS = 16;
    private static final int INITIAL_CUSTOM_CAPACITY = 4;

    private final Engine engine;
    private final int chunkX;
    private final int chunkZ;
    private final IrisComplex complex;
    private final IrisDimension dimension;
    private final IrisData data;
    private final DimensionStackContext stackContext;
    private final int minHeight;
    private final boolean subterrain;
    private final Map<String, H> customBiomes;
    private final int[] hostHeights = new int[QUART_COLUMNS];
    private final boolean[] hostHeightResolved = new boolean[QUART_COLUMNS];
    private final IrisBiome[] hostSurfaces = new IrisBiome[QUART_COLUMNS];
    private final boolean[] hostSurfaceResolved = new boolean[QUART_COLUMNS];
    private IrisDimension[] resolvedOwners = new IrisDimension[INITIAL_CUSTOM_CAPACITY];
    private IrisBiomeCustom[] resolvedCustoms = new IrisBiomeCustom[INITIAL_CUSTOM_CAPACITY];
    private Object[] resolvedHolders = new Object[INITIAL_CUSTOM_CAPACITY];
    private int resolvedCount;

    BukkitChunkBiomeColumns(Engine engine, int chunkX, int chunkZ, Map<String, H> customBiomes) {
        this.engine = engine;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.complex = engine.getComplex();
        this.dimension = engine.getDimension();
        this.data = engine.getData();
        this.stackContext = engine.getDimensionStackContext();
        this.minHeight = engine.getMinHeight();
        this.subterrain = !engine.subterrainAbsentInChunk(chunkX, chunkZ);
        this.customBiomes = customBiomes;
    }

    boolean covers(int chunkX, int chunkZ) {
        return this.chunkX == chunkX && this.chunkZ == chunkZ;
    }

    @Override
    public IrisComplex complex() {
        return complex;
    }

    @Override
    public IrisDimension dimension() {
        return dimension;
    }

    @Override
    public IrisData data() {
        return data;
    }

    @Override
    public DimensionStackContext stackContext() {
        return stackContext;
    }

    @Override
    public int minHeight() {
        return minHeight;
    }

    @Override
    public IrisBiome subterrainBiome(int blockX, int internalY, int blockZ) {
        return subterrain ? engine.getSubterrainBiome(blockX, internalY, blockZ) : null;
    }

    @Override
    public int hostHeight(int blockX, int blockZ) {
        int column = column(blockX, blockZ);
        if (!hostHeightResolved[column]) {
            hostHeights[column] = Engine.hostHeight(engine, blockX, blockZ, true);
            hostHeightResolved[column] = true;
        }
        return hostHeights[column];
    }

    @Override
    public IrisBiome hostSurfaceBiome(int blockX, int blockZ) {
        int column = column(blockX, blockZ);
        if (!hostSurfaceResolved[column]) {
            hostSurfaces[column] = engine.getHostSurfaceBiome(blockX, blockZ);
            hostSurfaceResolved[column] = true;
        }
        return hostSurfaces[column];
    }

    @Override
    @SuppressWarnings("unchecked")
    public H holder(IrisDimension owner, IrisBiomeCustom custom) {
        for (int index = 0; index < resolvedCount; index++) {
            if (resolvedCustoms[index] == custom && resolvedOwners[index] == owner) {
                return (H) resolvedHolders[index];
            }
        }
        H holder = customBiomes.get(BukkitBiomePolicy.customBiomeKey(owner, custom.getId()));
        remember(owner, custom, holder);
        return holder;
    }

    private void remember(IrisDimension owner, IrisBiomeCustom custom, H holder) {
        if (resolvedCount == resolvedCustoms.length) {
            resolvedOwners = Arrays.copyOf(resolvedOwners, resolvedCount * 2);
            resolvedCustoms = Arrays.copyOf(resolvedCustoms, resolvedCount * 2);
            resolvedHolders = Arrays.copyOf(resolvedHolders, resolvedCount * 2);
        }
        resolvedOwners[resolvedCount] = owner;
        resolvedCustoms[resolvedCount] = custom;
        resolvedHolders[resolvedCount++] = holder;
    }

    private static int column(int blockX, int blockZ) {
        return ((blockX & 15) >> 2) << 2 | ((blockZ & 15) >> 2);
    }
}
