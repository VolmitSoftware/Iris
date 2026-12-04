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


import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;




import art.arcane.iris.studio.render.Renderer;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.world.IrisWorld;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.iris.generation.concurrent.MultiBurst;

import java.awt.Color;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

public interface Engine extends DataProvider, Fallible, BlockUpdater, Renderer, Hotloadable, EngineLifecycleControl,
        EnginePersistence, EngineMetricsSource, EngineBiomeQueries, EngineObjectPlacements {
    /** The runtime objects this engine derived from its pack, or null while no runtime is active. */
    PackRuntime getPackRuntime();

    EngineMode getMode();

    EnginePlatformHooks getPlatformHooks();

    EngineEnvironment getEnvironment();

    /**
     * World-space native structure piece bounds overlapping the given XZ rect. The answer is a pure function of the
     * seed, the registries and this pack's structure policy, so it never depends on generation order.
     */
    default KList<NativeStructureVolume> getNativeStructureVolumes(int minX, int minZ, int maxX, int maxZ) {
        EnginePlatformHooks hooks = getPlatformHooks();
        return hooks == null ? NativeStructureVolume.NONE : hooks.nativeStructureVolumes(this, minX, minZ, maxX, maxZ);
    }

    double getMaxBiomeObjectDensity();

    double getMaxBiomeDecoratorDensity();

    double getMaxBiomeLayerDensity();

    @Override
    default GenerationSessionLease acquireGenerationLease(String operation) throws GenerationSessionException {
        GenerationSessionManager generationSessions = getGenerationSessions();
        return generationSessions == null ? GenerationSessionLease.noop() : generationSessions.leaseFor(this, operation);
    }

    EngineWorldManager getWorldManager();

    int getParallelism();

    void setParallelism(int parallelism);

    EngineTarget getTarget();

    default int getMaxHeight() {
        return getTarget().getWorld().maxHeight();
    }

    default int getMinHeight() {
        return getTarget().getWorld().minHeight();
    }

    default void setMinHeight(int min) {
        getTarget().getWorld().minHeight(min);
    }

    @BlockCoordinates
    void generate(int x, int z, Hunk<NativeBlockState> blocks, Hunk<NativeBiome> biomes, boolean multicore) throws WrongEngineBroException;

    SeedManager getSeedManager();

    default String getName() {
        return getDimension().getName();
    }

    default IrisData getData() {
        return getTarget().getData();
    }

    Path getPackSource();

    default IrisWorld getWorld() {
        return getTarget().getWorld();
    }

    @Override
    default IrisDimension getDimension() {
        return getTarget().getDimension();
    }

    @BlockCoordinates
    default Color drawForPreview(int x, int z) throws InterruptedException {
        return draw(x, z);
    }

    void generateMatter(int x, int z, boolean multicore, ChunkContext context);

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

    EngineEffects getEffects();

    default MultiBurst burst() {
        return getTarget().getBurster();
    }

    default void clean() {
        burst().lazy(() -> getMantle().trim(10));
    }

    IrisBiome getFocus();

    IrisRegion getFocusRegion();

    CompletableFuture<Long> getHash32();

    default int getHeight() {
        return getWorld().getHeight();
    }

    boolean isStudio();

    @Override
    default IrisBiome getBiome(int x, int y, int z) {
        return EngineVolumeBiomes.biomeAt(this, x, y, z, EngineVolumeBiomes.CaveBiomeSource.CARVING);
    }

    @Override
    default IrisBiome getBiomeOrMantle(int x, int y, int z) {
        return EngineVolumeBiomes.biomeAt(this, x, y, z, EngineVolumeBiomes.CaveBiomeSource.CARVING_OR_MANTLE);
    }

    int getCacheID();
}
