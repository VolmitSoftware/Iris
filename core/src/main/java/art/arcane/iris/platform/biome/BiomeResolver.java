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
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.iris.generation.runtime.DimensionTerrainContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;

import java.util.Objects;

/**
 * Decides which Iris biome answers a quart: an authored subterrain feature first, then the dimension stack layer
 * that owns the height, then the host cave or surface biome. Structure lookups ignore the dimension stack.
 */
public final class BiomeResolver {
    private final Engine engine;

    public BiomeResolver(Engine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    /** Null when the engine is not ready or nothing answers the quart. */
    public BiomeResolution resolveStructure(BiomeColumns columns, int quartX, int quartY, int quartZ) {
        return resolve(columns, quartX, quartY, quartZ, null, false, null);
    }

    /** Null when the engine is not ready or nothing answers the quart; a null stack layout samples the stack. */
    public BiomeResolution resolveVisible(BiomeColumns columns, int quartX, int quartY, int quartZ,
                                          IrisDimensionCarvingResolver.State resolverState,
                                          DimensionStackLayout stackLayout) {
        return resolve(columns, quartX, quartY, quartZ, resolverState, true, stackLayout);
    }

    private BiomeResolution resolve(BiomeColumns columns, int quartX, int quartY, int quartZ,
                                    IrisDimensionCarvingResolver.State resolverState, boolean includeDimensionStack,
                                    DimensionStackLayout stackLayout) {
        if (engine.isClosed() || columns.complex() == null) {
            return null;
        }
        Position position = Position.of(quartX, quartY, quartZ, columns.minHeight());
        IrisBiome featureBiome = columns.subterrainBiome(position.blockX(), position.internalY(), position.blockZ());
        if (featureBiome != null) {
            return position.resolution(featureBiome, true, columns);
        }
        DimensionStackLayout.Layer stackLayer = includeDimensionStack
                ? stackLayer(columns, stackLayout, position)
                : null;
        return stackLayer == null
                ? resolveHostBiome(columns, position, resolverState)
                : resolveStackedBiome(stackLayer, position, resolverState);
    }

    private BiomeResolution resolveHostBiome(BiomeColumns columns, Position position,
                                             IrisDimensionCarvingResolver.State resolverState) {
        int blockX = position.blockX();
        int blockZ = position.blockZ();
        if (!position.belowCaveSwitch()) {
            return hostResolution(columns, position, columns.hostSurfaceBiome(blockX, blockZ), false);
        }
        int surfaceY = columns.hostHeight(blockX, blockZ);
        if (!BiomeQueryRules.isUnderground(position.internalY(), surfaceY)) {
            return hostResolution(columns, position, columns.hostSurfaceBiome(blockX, blockZ), false);
        }
        IrisBiome caveBiome = engine.getCaveBiome(blockX, position.internalY(), blockZ, resolverState);
        IrisBiome biome = caveBiome == null ? columns.hostSurfaceBiome(blockX, blockZ) : caveBiome;
        return hostResolution(columns, position, biome, true);
    }

    private BiomeResolution resolveStackedBiome(DimensionStackLayout.Layer stackLayer, Position position,
                                                IrisDimensionCarvingResolver.State resolverState) {
        DimensionTerrainContext owner = stackLayer.terrainContext();
        if (!owner.isSelfReferencing()) {
            return stackedResolution(owner, position, stackLayer.biome(), false);
        }
        int surfaceY = stackLayer.surfaceY();
        if (!BiomeQueryRules.isUnderground(position.internalY(), surfaceY)) {
            return stackedResolution(owner, position, stackLayer.biome(), false);
        }
        IrisBiome caveBiome = engine.getCaveBiome(position.blockX(), position.internalY(), position.blockZ(),
                resolverState, stackLayer.biome(), surfaceY);
        return stackedResolution(owner, position, caveBiome == null ? stackLayer.biome() : caveBiome, true);
    }

    private static DimensionStackLayout.Layer stackLayer(BiomeColumns columns, DimensionStackLayout stackLayout,
                                                         Position position) {
        if (stackLayout != null) {
            return stackLayout.layerAt(position.internalY());
        }
        DimensionStackContext stackContext = columns.stackContext();
        return stackContext == null
                ? null
                : stackContext.getLayerAt(position.blockX(), position.internalY(), position.blockZ());
    }

    private static BiomeResolution hostResolution(BiomeColumns columns, Position position, IrisBiome biome,
                                                  boolean underground) {
        return biome == null ? null : position.resolution(biome, underground, columns);
    }

    private static BiomeResolution stackedResolution(DimensionTerrainContext owner, Position position, IrisBiome biome,
                                                     boolean underground) {
        return biome == null
                ? null
                : new BiomeResolution(biome, underground, owner.getDimension(), owner.getData(),
                        position.blockX(), position.blockY(), position.blockZ());
    }

    private record Position(int blockX, int blockY, int blockZ, int internalY, int minHeight) {
        static Position of(int quartX, int quartY, int quartZ, int minHeight) {
            int blockY = quartY << 2;
            return new Position(quartX << 2, blockY, quartZ << 2, blockY - minHeight, minHeight);
        }

        boolean belowCaveSwitch() {
            return internalY <= BiomeQueryRules.caveSwitchInternalY(minHeight);
        }

        BiomeResolution resolution(IrisBiome biome, boolean underground, BiomeColumns columns) {
            return new BiomeResolution(biome, underground, columns.dimension(), columns.data(), blockX, blockY, blockZ);
        }
    }
}
