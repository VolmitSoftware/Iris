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

import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;

import art.arcane.iris.structure.nativegen.NativeStructureOwnershipStore;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;




import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.studio.render.RenderType;
import art.arcane.iris.studio.render.Renderer;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.pack.value.IrisColor;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.world.IrisWorld;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.function.Function2;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.math.M;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.iris.generation.concurrent.BurstExecutor;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.awt.Color;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

public interface Engine extends DataProvider, Fallible, BlockUpdater, Renderer, Hotloadable, EngineLifecycleControl,
        EnginePersistence, EngineMetricsSource, EngineBiomeQueries, EngineObjectPlacements {
    /** The runtime objects this engine derived from its pack, or null while no runtime is active. */
    PackRuntime getPackRuntime();

    @Override
    default boolean isAdditionalTerrainOwned(int x, int y, int z) {
        DimensionStackContext stack = getDimensionStackContext();
        if (stack != null && stack.getLayout(x, z).isHostFeatureProtectedY(y)) {
            return true;
        }
        UpperDimensionContext upper = getUpperContext();
        return upper != null && y >= upper.getEffectiveSurfaceY(x, z) && y < getHeight();
    }

    EngineMode getMode();

    EnginePlatformHooks getPlatformHooks();

    EngineEnvironment getEnvironment();

    /**
     * Whether chunk generation may fan its stages and mantle components out across the burst pool.
     * Live worlds generate inline so players keep their cores; a pregeneration owns the machine and
     * spreads the work, and the engine service setting forces the same for every world.
     */
    static boolean generateMulticore(boolean forceMulticoreWrite, boolean pregeneratorActive) {
        return forceMulticoreWrite || pregeneratorActive;
    }

    default boolean shouldGenerateMulticore() {
        return generateMulticore(
                getEnvironment().currentSettings().getPerformance().getEngineSVC().isForceMulticoreWrite(),
                getPlatformHooks().isPregeneratorActive(this)
        );
    }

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
        if (generationSessions == null) {
            return GenerationSessionLease.noop();
        }

        IrisContext context = IrisContext.get();
        if (context != null && context.getEngine() == this && context.getGenerationSessionId() != 0L) {
            return generationSessions.continueSession(operation, context.getGenerationSessionId());
        }
        return generationSessions.acquireForEngine(this, operation);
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

    @Override
    default void save() {
        NativeStructureOwnershipStore.flush(this);
        syncGenerationHistory();
        getMantle().save();
        getWorldManager().onSave();
        saveEngineData();
    }

    @Override
    default void saveNow() {
        NativeStructureOwnershipStore.flush(this);
        syncGenerationHistory();
        getMantle().saveAllNow();
        saveEngineData();
    }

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
    default Color draw(double x, double z) {
        return drawBiomeEnvironment((int) x, (int) z, getSurfaceBiomeEnvironment((int) x, (int) z));
    }

    @BlockCoordinates
    default Color drawForPreview(int x, int z) throws InterruptedException {
        return draw(x, z);
    }

    @BlockCoordinates
    default Color drawBiomeEnvironment(int x, int z, BiomeEnvironment environment) {
        IrisRegion region = environment.region();
        IrisBiome biome = environment.biome();
        int height = getHeight(x, z);
        double heightFactor = M.lerpInverse(0, getTarget().getHeight(), height);
        Color irc = region.getColor(environment::data, RenderType.BIOME);
        Color ibc = biome.getColor(this, RenderType.BIOME);
        Color rc = irc != null ? irc : Color.GREEN.darker();
        Color bc = ibc != null ? ibc : biome.isAquatic() ? Color.BLUE : Color.YELLOW;

        return IrisColor.blend(rc, bc, bc, Color.getHSBColor(0, 0, (float) heightFactor));
    }

    void generateMatter(int x, int z, boolean multicore, ChunkContext context);

    @BlockCoordinates
    @Override
    default SubterrainCell getSubterrainCell(int x, int y, int z) {
        IrisComplex complex = getComplex();
        SubterrainPlanner planner = complex == null ? null : SubterrainChunkCells.activePlanner(complex, getDimension());
        return planner == null ? SubterrainCell.OUTSIDE : planner.sample(x, y + getWorld().minHeight(), z);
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

    @Override
    default boolean answersFromNaturalTerrain(int x, int z) {
        return getPlatformHooks().isMainThread() && !getComplex().isHydrologyPlanned(x, z);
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

    @BlockCoordinates
    @Override
    default void catchBlockUpdates(int x, int y, int z, NativeBlockState data) {
        if (data == null) {
            return;
        }

        if (BlockStates.isUpdatable(data)) {
            getMantle().updateBlock(x, y, z);
        }
        if (data.isCustom()) {
            getMantle().getMantle().flag(x >> 4, z >> 4, MantleFlag.CUSTOM_ACTIVE, true);
        }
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

    default <T> IrisPosition lookForStreamResult(T find, ProceduralStream<T> stream, Function2<T, T, Boolean> matcher, long timeout) {
        AtomicInteger checked = new AtomicInteger();
        AtomicLong time = new AtomicLong(M.ms());
        AtomicReference<IrisPosition> r = new AtomicReference<>();
        BurstExecutor b = burst().burst();

        while (M.ms() - time.get() < timeout && r.get() == null) {
            b.queue(() -> {
                for (int i = 0; i < 1000; i++) {
                    if (M.ms() - time.get() > timeout) {
                        return;
                    }

                    int x = RNG.r.i(-29999970, 29999970);
                    int z = RNG.r.i(-29999970, 29999970);
                    checked.incrementAndGet();
                    if (matcher.apply(stream.get(x, z), find)) {
                        r.set(new IrisPosition(x, 120, z));
                        time.set(0);
                    }
                }
            });
        }

        return r.get();
    }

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

    default void cleanupMantleChunk(int x, int z) {
        if (getPlatformHooks().shouldSkipMantleCleanup(this)) {
            return;
        }
        if (getEnvironment().currentSettings().getPerformance().isTrimMantleInStudio() || !isStudio()) {
            getMantle().cleanupChunksCoveredBy(
                    x,
                    z,
                    false,
                    EngineMantle.ChunkCleanupCallback.NONE
            );
        }
    }
}
