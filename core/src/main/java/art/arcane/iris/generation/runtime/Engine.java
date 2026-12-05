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

import art.arcane.iris.structure.placement.PlacedObject;
import org.jetbrains.annotations.Nullable;
import art.arcane.iris.structure.placement.StructureWorld;
import art.arcane.iris.spi.PlatformStructureHooks;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.iris.structure.object.WaterColumn;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.BlockCoordinates;


public interface Engine extends EngineWorldAccess, EnginePackAccess, EngineGeneration, EngineTerrainQueries, EngineBiomeQueries,
        EngineObjectPlacements, EngineLifecycleControl, EnginePersistence, EngineMetricsSource, EnginePreview, Fallible,
        BlockUpdater, Hotloadable, StructureWorld {
    @Override
    default KList<NativeStructureVolume> getNativeStructureVolumes(int minX, int minZ, int maxX, int maxZ) {
        EnginePlatformHooks hooks = getPlatformHooks();
        return hooks == null ? NativeStructureVolume.NONE : hooks.nativeStructureVolumes(this, minX, minZ, maxX, maxZ);
    }

    @Override
    default GenerationSessionLease acquireGenerationLease(String operation) throws GenerationSessionException {
        GenerationSessionManager generationSessions = getGenerationSessions();
        return generationSessions == null ? GenerationSessionLease.noop() : generationSessions.leaseFor(this, operation);
    }

    @Override
    default IrisData getData() {
        return getTarget().getData();
    }

    @Override
    default IrisDimension getDimension() {
        return getTarget().getDimension();
    }

    @BlockCoordinates
    @Override
    default IrisBiome getCaveOrMantleBiome(int x, int y, int z) {
        return EngineVolumeBiomes.caveOrMantleBiome(this, x, y, z);
    }

    @BlockCoordinates
    @Override
    default void getBiomeOrMantleColumn(int x, int z, int step, IrisBiome[] biomes, IrisRegion[] regions) {
        EngineVolumeBiomes.biomeOrMantleColumn(this, x, z, step, biomes, regions);
    }

    @BlockCoordinates
    @Override
    default IrisBiome getCaveBiome(int x, int z) {
        return EngineVolumeBiomes.caveBiome(this, x, z);
    }

    @BlockCoordinates
    @Override
    default IrisBiome getCaveBiome(int x, int y, int z, IrisDimensionCarvingResolver.State state) {
        return EngineVolumeBiomes.caveBiome(this, x, y, z, state);
    }

    @BlockCoordinates
    @Override
    default IrisBiome getCaveBiomeBelowSurface(int x, int y, int z) {
        return EngineVolumeBiomes.caveBiomeBelowSurface(this, x, y, z);
    }

    @BlockCoordinates
    @Override
    default IrisBiome getCaveBiome(
            int x,
            int y,
            int z,
            IrisDimensionCarvingResolver.State state,
            IrisBiome surfaceBiome,
            int surfaceY
    ) {
        return EngineVolumeBiomes.caveBiome(this, x, y, z, state, surfaceBiome, surfaceY);
    }

    @BlockCoordinates
    static int hostHeight(Engine engine, int x, int z, boolean ignoreFluid) {
        IrisComplex complex = engine.getComplex();
        int transformed = complex == null || complex.getTerrainTransform() == null ? Integer.MIN_VALUE
                : complex.transformedHeight(x, z, ignoreFluid);
        if (transformed != Integer.MIN_VALUE) {
            return transformed;
        }
        EngineMantle mantle = engine.getMantle();
        if (mantle == null) {
            return engine.getHeight(x, z, ignoreFluid);
        }
        if (engine.answersFromNaturalTerrain(x, z)) {
            int naturalHeight = engine.getComplex().naturalTrueHeight(x, z);
            return ignoreFluid
                    ? naturalHeight
                    : Math.max(naturalHeight, mantle.getFluidHeight());
        }
        int terrainHeight = mantle.trueHeight(x, z);
        return ignoreFluid
                ? terrainHeight
                : Math.max(terrainHeight, mantle.getFluidHeight(x, z));
    }

    @Override
    default boolean samplesTerrain() {
        return getComplex() != null;
    }

    @Override
    default int hostSurfaceHeight(int x, int z, boolean ignoreFluid) {
        return hostHeight(this, x, z, ignoreFluid);
    }

    @Override
    default double terrainHeightAt(double x, double z) {
        return getComplex().getHeightStream().get(x, z);
    }

    @Override
    default double slopeAt(int x, int z) {
        return getComplex().getSlopeStream().get(x, z);
    }

    @Override
    default NativeBlockState rockAt(int x, int z) {
        return getComplex().getRockStream().get(x, z);
    }

    @Override
    default boolean hasBedrockFloor() {
        return getDimension().isBedrock();
    }

    @Override
    default int dimensionFluidHeight() {
        return getDimension().getFluidHeight();
    }

    @Override
    default double waterHeadAt(int x, int z) {
        return getComplex().getWaterHeadStream().get(x, z);
    }

    @Override
    default WaterColumn waterColumnAt(int x, int z) {
        WaterRole role = getComplex().getWaterRoleStream().get(x, z);
        if (role.breaksFlatWater()) {
            return WaterColumn.UNEVEN;
        }
        return role.wet() ? WaterColumn.LEVEL : WaterColumn.DRY;
    }

    @Override
    default boolean hasWaterOrShore(int x, int z) {
        return getComplex().hasWaterOrShore(x, z);
    }

    @Override
    default PlacedObject resolveObjectPlacementMarker(int x, int z, @Nullable String marker) {
        return EngineObjectPlacements.super.resolveObjectPlacementMarker(x, z, marker);
    }

    @Override
    default PlatformStructureHooks structureHooks() {
        return getEnvironment().platform().get().structureHooks();
    }

    @Override
    default NativeWorld requirePlatformWorld(String needer) {
        return EngineWorldAccess.super.requirePlatformWorld(needer);
    }

    default void clean() {
        burst().lazy(() -> getMantle().trim(10));
    }

    @Override
    default IrisBiome getBiome(int x, int y, int z) {
        return EngineVolumeBiomes.biomeAt(this, x, y, z, EngineVolumeBiomes.CaveBiomeSource.CARVING);
    }

    @Override
    default IrisBiome getBiomeOrMantle(int x, int y, int z) {
        return EngineVolumeBiomes.biomeAt(this, x, y, z, EngineVolumeBiomes.CaveBiomeSource.CARVING_OR_MANTLE);
    }
}
