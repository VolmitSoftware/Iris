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

import art.arcane.iris.world.history.ChunkGenerationSemantics;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;

import art.arcane.iris.structure.object.IrisStaticObjectLayer;
import art.arcane.iris.structure.nativegen.NativeStructureOwnershipStore;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;
import art.arcane.iris.structure.placement.PlacedObject;
import art.arcane.iris.structure.placement.StructurePlacementMarker;

import art.arcane.iris.generation.terrain.Terrain3DColumn;



import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.generation.mantle.ChunkArea;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.HeightBand;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.structure.layout.SiteDrawing;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.world.IrisWorld;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.GenerationStoppedException;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.block.B;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.iris.generation.concurrent.MultiBurst;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public interface Engine extends DataProvider, BlockUpdater, Hotloadable {
    IrisComplex getComplex();

    /** The dimension's fixed objects, without those that reach into land from before an update. */
    default IrisStaticObjectLayer getStaticObjects() {
        return getComplex().getStaticObjects().forTransition(this);
    }

    /** The runtime objects this engine derived from its pack, or null while no runtime is active. */
    PackRuntime getPackRuntime();

    /** Names what structures of the game do to the ground of datapack land. Null until the generator of the world exists. */
    LandRuntime.Beards getLandBeards();

    void setLandBeards(LandRuntime.Beards beards);

    default BiomeEnvironment getBiomeEnvironment(int x, int y, int z) {
        return new BiomeEnvironment(0L, getBiome(x, y, z), getRegion(x, y, z), getDimension(), getData());
    }

    default BiomeEnvironment getBiomeOrMantleEnvironment(int x, int y, int z) {
        return new BiomeEnvironment(0L, getBiomeOrMantle(x, y, z), getRegion(x, y, z), getDimension(), getData());
    }

    default BiomeEnvironment getSurfaceBiomeEnvironment(int x, int z) {
        return new BiomeEnvironment(0L, getSurfaceBiome(x, z), getRegion(x, z), getDimension(), getData());
    }

    default BiomeEnvironment.Scope openBiomeEnvironmentScope(BiomeEnvironment environment) {
        return () -> {};
    }


    default @Nullable UpperDimensionContext getUpperContext() {
        return null;
    }

    default @Nullable DimensionStackContext getDimensionStackContext() {
        return null;
    }

    default boolean isAdditionalTerrainOwned(int x, int y, int z) {
        DimensionStackContext stack = getDimensionStackContext();
        if (stack != null && stack.getLayout(x, z).isHostFeatureProtectedY(y)) {
            return true;
        }
        UpperDimensionContext upper = getUpperContext();
        return upper != null && y >= upper.getEffectiveSurfaceY(x, z) && y < getHeight();
    }

    default boolean isTerrainSurfaceSolid(int x, int y, int z) {
        DimensionStackContext stack = getDimensionStackContext();
        if (stack != null) {
            DimensionStackLayout layout = stack.getLayout(x, z);
            if (layout.isHostFeatureProtectedY(y)) {
                return layout.isSolid(y);
            }
        }
        UpperDimensionContext upper = getUpperContext();
        if (upper != null) {
            UpperDimensionContext.Column column = upper.sampleColumn(x, z);
            if (column.ownsY(y)) {
                return column.isSolid(y);
            }
        }
        Terrain3DColumn column = getComplex().terrainColumn(x, z);
        return column == null || column.isSolid(y);
    }

    EngineMode getMode();

    EnginePlatformHooks getPlatformHooks();

    /**
     * Whether chunk generation may fan its stages and mantle components out across the burst pool.
     * Live worlds generate inline so players keep their cores; a pregeneration owns the machine and
     * spreads the work, and the engine service setting forces the same for every world. A chunk that has to build a
     * structure start which touches other chunks shares its mantle components with the pool in any case.
     */
    static boolean generateMulticore(boolean forceMulticoreWrite, boolean pregeneratorActive) {
        return forceMulticoreWrite || pregeneratorActive;
    }

    default boolean shouldGenerateMulticore() {
        return generateMulticore(
                IrisSettings.get().getPerformance().getEngineSVC().isForceMulticoreWrite(),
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

    /**
     * Works out the structures around the chunks before they ask, as long as they are {@code wanted}. Done once that
     * has ended, however it did.
     */
    default CompletableFuture<Void> prepareStructures(ChunkArea chunks, BooleanSupplier wanted) {
        return CompletableFuture.completedFuture(null);
    }

    int getBlockUpdatesPerSecond();

    void printMetrics(Consumer<String> output);

    EngineMantle getMantle();

    void hotloadSilently();

    void hotloadComplex();

    void recycle();

    void close();

    default boolean isClosing() {
        return isClosed();
    }

    default boolean isShuttingDown() {
        return isClosed() || isClosing();
    }

    double getMaxBiomeObjectDensity();

    double getMaxBiomeDecoratorDensity();

    double getMaxBiomeLayerDensity();

    boolean isClosed();

    boolean hasFailed();

    default GenerationSessionManager getGenerationSessions() {
        return null;
    }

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

    default long getGenerationSessionId() {
        GenerationSessionManager generationSessions = getGenerationSessions();
        return generationSessions == null ? 0L : generationSessions.currentSessionId();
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

    /**
     * Generates the natural terrain of a chunk on this thread, for a view that shows it before the rest is done. Null when the
     * chunk has no content to follow. Both steps end with a {@link GenerationStoppedException} soon after {@code stopped}.
     */
    @BlockCoordinates
    @Nullable ChunkContext generateLand(int x, int z, Hunk<NativeBlockState> blocks, Hunk<NativeBiome> biomes, BooleanSupplier stopped) throws WrongEngineBroException;

    /** Finishes a chunk. {@code blocks} and {@code biomes} hold what {@link #generateLand} wrote. */
    void generateContent(ChunkContext land, Hunk<NativeBlockState> blocks, Hunk<NativeBiome> biomes) throws WrongEngineBroException;

    EngineMetrics getMetrics();

    default void save() {
        NativeStructureOwnershipStore.flush(this);
        syncGenerationHistory();
        getMantle().save();
        getWorldManager().onSave();
        saveEngineData();
    }

    boolean requestSave();

    default void saveNow() {
        NativeStructureOwnershipStore.flush(this);
        syncGenerationHistory();
        getMantle().saveAllNow();
        saveEngineData();
    }

    SeedManager getSeedManager();

    void saveEngineData();

    void syncGenerationHistory();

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

    default IrisDimension getDimension() {
        return getTarget().getDimension();
    }

    @BlockCoordinates
    default IrisRegion getRegion(int x, int z) {
        DimensionStackContext dimensionStackContext = getDimensionStackContext();
        if (dimensionStackContext != null) {
            DimensionStackLayout.Layer layer = dimensionStackContext.getLayout(x, z).surfaceLayer();
            if (layer != null && layer.region() != null) {
                return layer.region();
            }
        }
        return getComplex().getRegionStream().get(x, z);
    }

    @BlockCoordinates
    default IrisRegion getRegion(int x, int y, int z) {
        if (getSubterrainCell(x, y, z).occupied()) {
            return getComplex().getRegionStream().get(x, z);
        }
        DimensionStackContext dimensionStackContext = getDimensionStackContext();
        if (dimensionStackContext != null) {
            DimensionStackLayout.Layer layer = dimensionStackContext.getLayout(x, z).layerAt(y);
            if (layer != null && layer.region() != null) {
                return layer.region();
            }
        }
        return getComplex().getRegionStream().get(x, z);
    }

    void generateMatter(int x, int z, boolean multicore, ChunkContext context);

    @BlockCoordinates
    default SubterrainCell getSubterrainCell(int x, int y, int z) {
        IrisComplex complex = getComplex();
        SubterrainPlanner planner = complex == null ? null : SubterrainChunkCells.activePlanner(complex, getDimension());
        return planner == null ? SubterrainCell.OUTSIDE : planner.sample(x, y + getWorld().minHeight(), z);
    }

    @ChunkCoordinates
    default boolean subterrainAbsentInChunk(int chunkX, int chunkZ) {
        IrisComplex complex = getComplex();
        SubterrainPlanner planner = complex == null ? null : SubterrainChunkCells.activePlanner(complex, getDimension());
        return planner == null || !planner.hasCandidates(chunkX, chunkZ);
    }

    @BlockCoordinates
    default IrisBiome getSubterrainBiome(int x, int y, int z) {
        SubterrainCell cell = getSubterrainCell(x, y, z);
        return cell.occupied() && !cell.room().biome().isEmpty()
                ? getData().getBiomeLoader().load(cell.room().biome()) : null;
    }

    @BlockCoordinates
    default IrisBiome getCaveOrMantleBiome(int x, int y, int z) {
        IrisBiome featureBiome = getSubterrainBiome(x, y, z);
        if (featureBiome != null) {
            return featureBiome;
        }
        IrisBiome mantleBiome = customCaveBiome(getMantle().getMantle().get(x, y, z, MatterCavern.class));
        return mantleBiome != null ? mantleBiome : getCaveBiome(x, y, z);
    }

    private IrisBiome customCaveBiome(MatterCavern cavern) {
        if (cavern != null && cavern.getCustomBiome() != null && !cavern.getCustomBiome().isEmpty()) {
            return getData().getBiomeLoader().load(cavern.getCustomBiome());
        }
        return null;
    }

    /**
     * Fills {@code biomes[i]} with {@link #getBiomeOrMantle(int, int, int)} and {@code regions[i]} with
     * {@link #getRegion(int, int, int)} at y = i * step of one column, resolving what does not vary along it once.
     *
     * @param subterrain the cells of the column's chunk
     */
    @BlockCoordinates
    default void getBiomeOrMantleColumn(int x, int z, int step, SubterrainChunkCells subterrain, IrisBiome[] biomes, IrisRegion[] regions) {
        if (getDimensionStackContext() != null) {
            for (int index = 0; index < biomes.length; index++) {
                biomes[index] = getBiomeOrMantle(x, index * step, z);
                regions[index] = getRegion(x, index * step, z);
            }
            return;
        }
        IrisComplex complex = getComplex();
        if (complex.getLand() != null && complex.getLand().plan().owner(x, z) != LandPlan.IRIS) {
            for (int index = 0; index < biomes.length; index++) {
                biomes[index] = getBiomeOrMantle(x, index * step, z);
                regions[index] = getRegion(x, index * step, z);
            }
            return;
        }
        Terrain3DColumn terrain = complex.terrainColumn(x, z);
        int caveTop = getHeight(x, z) - 2;
        int minimumY = getWorld().minHeight();
        IrisRegion region = getRegion(x, 0, z);
        IrisBiome surface = null;
        IrisDimensionCarvingResolver.Snapshot carving = null;
        HeightBand rooms = subterrain.rooms(x, z);
        HeightBand carvedBand = null;
        IrisBiome carvedBiome = null;
        boolean caveColumnResolved = false;
        IrisBiome caveBase = null;
        IrisBiome caveSurface = null;
        int highestCaveY = 0;
        Arrays.fill(regions, region);
        try (CavernBiomeColumn caverns = new CavernBiomeColumn(this, x, z)) {
            for (int index = 0; index < biomes.length; ) {
                int y = index * step;
                // The highest block above y that is sure to share its biome.
                int last = rooms.contains(y) ? y : rooms.lastOutside(y);
                IrisBiome biome = rooms.contains(y) ? subterrain.biome(x, y, z) : null;
                if (biome == null && (y > caveTop || terrain != null && terrain.isSurface(y))) {
                    if (surface == null) {
                        surface = getSurfaceBiome(x, z);
                    }
                    biome = surface;
                    last = y > caveTop ? last : y;
                } else if (biome == null) {
                    last = Math.min(last, terrain == null ? caveTop : y < terrain.minY() ? Math.min(caveTop, terrain.minY() - 1) : y);
                    last = Math.min(last, caverns.lastLike(y));
                    biome = caverns.biomeAt(y);
                    if (biome == null) {
                        if (carvedBand == null || !carvedBand.contains(y + minimumY)) {
                            if (carving == null) {
                                carving = IrisDimensionCarvingResolver.snapshot(this);
                            }
                            carvedBand = new HeightBand();
                            carvedBiome = carving.resolveBiome(x, y + minimumY, z, carvedBand);
                        }
                        biome = carvedBiome;
                        last = Math.min(last, carvedBand.highestAbove(minimumY));
                    }
                    if (biome == null) {
                        if (!caveColumnResolved) {
                            boolean naturalFallback = answersFromNaturalTerrain(x, z);
                            caveSurface = caveDepthSurfaceBiome(x, z, naturalFallback);
                            caveBase = getCaveBiome(x, z);
                            highestCaveY = caveBase == null ? Integer.MIN_VALUE
                                    : caveDepthSurfaceY(x, z, naturalFallback) - Math.max(1, caveBase.getCaveMinDepthBelowSurface());
                            caveColumnResolved = true;
                        }
                        biome = y <= highestCaveY ? caveBase : caveSurface;
                        last = y <= highestCaveY ? Math.min(last, highestCaveY) : last;
                    }
                }
                int end = last >= biomes.length * step ? biomes.length : last / step + 1;
                Arrays.fill(biomes, index, end, biome);
                index = end;
            }
        }
    }

    @ChunkCoordinates
    Set<String> getObjectsAt(int x, int z);

    @ChunkCoordinates
    Set<ChunkGenerationSemantics.PointOfInterest> getPOIsAt(int x, int z);

    @BlockCoordinates
    default IrisBiome getCaveBiome(int x, int z) {
        IrisBiome biome = regionCaveBiome(x, z);
        return biome == null ? getSurfaceBiome(x, z) : biome;
    }

    @BlockCoordinates
    default IrisBiome getCaveBiome(int x, int y, int z) {
        return getCaveBiome(x, y, z, null);
    }

    @BlockCoordinates
    default IrisBiome getCaveBiome(int x, int y, int z, IrisDimensionCarvingResolver.State state) {
        IrisBiome placedBiome = placedCaveBiome(x, y, z, state);
        if (placedBiome != null) {
            return placedBiome;
        }
        boolean naturalFallback = answersFromNaturalTerrain(x, z);
        IrisBiome surfaceBiome = caveDepthSurfaceBiome(x, z, naturalFallback);
        int surfaceY = caveDepthSurfaceY(x, z, naturalFallback);
        return resolveDepthCaveBiome(x, y, z, surfaceBiome, surfaceY);
    }

    @BlockCoordinates
    default IrisBiome getCaveBiomeBelowSurface(int x, int y, int z) {
        IrisBiome placedBiome = placedCaveBiome(x, y, z, null);
        if (placedBiome != null) {
            return placedBiome;
        }
        IrisBiome caveBiome = regionCaveBiome(x, z);
        return caveBiome == null ? null : depthCaveBiome(caveBiome, y, null, caveDepthSurfaceY(x, z, answersFromNaturalTerrain(x, z)));
    }

    private IrisBiome regionCaveBiome(int x, int z) {
        IrisBiome biome = getComplex().getCaveBiomeStream().get(x, z);
        return biome == null || biome.getLoadKey() == null ? null : biome;
    }

    private IrisBiome placedCaveBiome(int x, int y, int z, IrisDimensionCarvingResolver.State state) {
        IrisComplex complex = getComplex();
        IrisBiome landBiome = complex == null ? null : complex.landBiomeAt(x, y, z);
        if (landBiome != null) {
            return landBiome;
        }
        IrisBiome featureBiome = getSubterrainBiome(x, y, z);
        return featureBiome != null ? featureBiome : resolveConfiguredCaveBiome(x, y, z, state);
    }

    private IrisBiome caveDepthSurfaceBiome(int x, int z, boolean naturalFallback) {
        if (naturalFallback) {
            return getComplex().naturalSurfaceBiome(x, z);
        }
        return getDimensionStackContext() == null ? getSurfaceBiome(x, z) : getComplex().getTrueBiomeStream().get(x, z);
    }

    private int caveDepthSurfaceY(int x, int z, boolean naturalFallback) {
        return naturalFallback
                ? getComplex().naturalTrueHeight(x, z)
                : getComplex().getHeightStream().get(x, z).intValue();
    }

    @BlockCoordinates
    default IrisBiome getCaveBiome(
            int x,
            int y,
            int z,
            IrisDimensionCarvingResolver.State state,
            IrisBiome surfaceBiome,
            int surfaceY
    ) {
        IrisBiome placedBiome = placedCaveBiome(x, y, z, state);
        return placedBiome != null ? placedBiome : resolveDepthCaveBiome(x, y, z, surfaceBiome, surfaceY);
    }

    private IrisBiome resolveConfiguredCaveBiome(
            int x,
            int y,
            int z,
            IrisDimensionCarvingResolver.State state
    ) {
        int worldY = y + getWorld().minHeight();
        return IrisDimensionCarvingResolver.resolveBiome(this, x, worldY, z, state);
    }

    private IrisBiome resolveDepthCaveBiome(
            int x,
            int y,
            int z,
            IrisBiome surfaceBiome,
            int surfaceY
    ) {
        return depthCaveBiome(getCaveBiome(x, z), y, surfaceBiome, surfaceY);
    }

    private static IrisBiome depthCaveBiome(IrisBiome caveBiome, int y, IrisBiome surfaceBiome, int surfaceY) {
        if (caveBiome == null) {
            return surfaceBiome;
        }

        int depthBelowSurface = surfaceY - y;
        if (depthBelowSurface <= 0) {
            return surfaceBiome;
        }

        int minDepth = Math.max(0, caveBiome.getCaveMinDepthBelowSurface());
        if (depthBelowSurface < minDepth) {
            return surfaceBiome;
        }

        return caveBiome;
    }

    @BlockCoordinates
    default IrisBiome getSurfaceBiome(int x, int z) {
        DimensionStackContext dimensionStackContext = getDimensionStackContext();
        if (dimensionStackContext != null) {
            DimensionStackLayout.Layer layer = dimensionStackContext.getLayout(x, z).surfaceLayer();
            if (layer != null && layer.biome() != null) {
                return layer.biome();
            }
        }
        return getHostSurfaceBiome(x, z);
    }

    @BlockCoordinates
    default IrisBiome getHostSurfaceBiome(int x, int z) {
        if (answersFromNaturalTerrain(x, z)) {
            return getComplex().naturalSurfaceBiome(x, z);
        }
        return getComplex().getTrueBiomeStream().get(x, z);
    }

    /**
     * The server thread must never wait for a cold hydrology plan, so a height or biome query from it
     * on a column whose tiles are not planned yet is answered from natural terrain (the tiles are
     * requested from the planning pool meanwhile). Generation threads always wait for the real plan.
     */
    default boolean answersFromNaturalTerrain(int x, int z) {
        return getPlatformHooks().isMainThread() && !getComplex().isHydrologyPlanned(x, z);
    }

    /** The terrain slope at a column, answered from natural terrain when the server thread may not wait. */
    @BlockCoordinates
    default double getSlope(int x, int z) {
        IrisComplex complex = getComplex();
        if (complex != null && complex.getTerrainTransform() != null) {
            return complex.getSlopeStream().getDouble(x, z);
        }
        if (answersFromNaturalTerrain(x, z)) {
            return getComplex().naturalSlope(x, z);
        }
        return getComplex().getSlopeStream().getDouble(x, z);
    }

    @BlockCoordinates
    default int getHeight(int x, int z) {
        return getHeight(x, z, true);
    }

    @BlockCoordinates
    default int getHeight(int x, int z, boolean ignoreFluid) {
        IrisComplex complex = getComplex();
        int transformed = complex == null || complex.getTerrainTransform() == null ? Integer.MIN_VALUE
                : complex.transformedHeight(x, z, ignoreFluid);
        if (transformed != Integer.MIN_VALUE) {
            return transformed;
        }
        DimensionStackContext dimensionStackContext = getDimensionStackContext();
        if (dimensionStackContext != null) {
            return ignoreFluid
                    ? dimensionStackContext.getStackTerrainHeight(x, z)
                    : dimensionStackContext.getStackTopHeight(x, z);
        }
        if (answersFromNaturalTerrain(x, z)) {
            int natural = getComplex().naturalTrueHeight(x, z);
            return ignoreFluid ? natural : Math.max(natural, getMantle().getFluidHeight());
        }
        return getMantle().getHighest(x, z, getData(), ignoreFluid);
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

        if (B.isUpdatable(data)) {
            getMantle().updateBlock(x, y, z);
        }
        if (data.isCustom()) {
            getMantle().getMantle().flag(x >> 4, z >> 4, MantleFlag.CUSTOM_ACTIVE, true);
        }
    }

    void blockUpdatedMetric();

    EngineEffects getEffects();

    default MultiBurst burst() {
        return getTarget().getBurster();
    }

    default void clean() {
        burst().lazy(() -> getMantle().trim(10));
    }

    IrisBiome getFocus();

    IrisRegion getFocusRegion();


    IrisEngineData getEngineData();

    default KList<IrisBiome> getAllBiomes() {
        KMap<String, IrisBiome> v = new KMap<>();

        IrisDimension dim = getDimension();
        dim.getReachableBiomes(this).forEach((i) -> v.put(i.getLoadKey(), i));
        DimensionStackContext dimensionStackContext = getDimensionStackContext();
        if (dimensionStackContext != null) {
            for (DimensionTerrainContext terrainContext : dimensionStackContext.getLayersBottomToTop()) {
                if (!terrainContext.isSelfReferencing()) {
                    terrainContext.getDimension().getReachableBiomes(terrainContext)
                            .forEach((i) -> v.put(i.getLoadKey(), i));
                }
            }
        }

        return v.v();
    }

    int getGenerated();

    CompletableFuture<Long> getHash32();

    double getGeneratedPerSecond();

    default int getHeight() {
        return getWorld().getHeight();
    }

    boolean isStudio();

    /** Whether nobody opens this world again, so it saves nothing and prepares no more than it is asked for. */
    default boolean isPreview() {
        return false;
    }

    default StudioRestartRequirement getStudioRestartRequirement() {
        return StudioRestartRequirement.none();
    }

    default IrisBiome getBiome(int x, int y, int z) {
        IrisBiome featureBiome = getSubterrainBiome(x, y, z);
        if (featureBiome != null) {
            return featureBiome;
        }
        DimensionStackContext dimensionStackContext = getDimensionStackContext();
        if (dimensionStackContext != null) {
            DimensionStackLayout layout = dimensionStackContext.getLayout(x, z);
            IrisBiome stackedBiome = dimensionStackBiome(layout, y);
            if (stackedBiome != null) {
                return stackedBiome;
            }
            DimensionStackLayout.Layer bottomLayer = layout.layersBottomToTop().get(0);
            if (y > bottomLayer.renderMaxY()) {
                return bottomLayer.biome();
            }
            if (y <= bottomLayer.clippedSurfaceY() - 2 && !getComplex().isTerrain3DSurface(x, y, z)) {
                return getCaveBiome(x, y, z);
            }
            return bottomLayer.biome();
        }
        if (y <= getHeight(x, z) - 2 && !getComplex().isTerrain3DSurface(x, y, z)) {
            return getCaveBiome(x, y, z);
        }

        return getSurfaceBiome(x, z);
    }

    default IrisBiome getBiomeOrMantle(int x, int y, int z) {
        IrisBiome featureBiome = getSubterrainBiome(x, y, z);
        if (featureBiome != null) {
            return featureBiome;
        }
        DimensionStackContext dimensionStackContext = getDimensionStackContext();
        if (dimensionStackContext != null) {
            DimensionStackLayout layout = dimensionStackContext.getLayout(x, z);
            IrisBiome stackedBiome = dimensionStackBiome(layout, y);
            if (stackedBiome != null) {
                return stackedBiome;
            }
            DimensionStackLayout.Layer bottomLayer = layout.layersBottomToTop().get(0);
            if (y > bottomLayer.renderMaxY()) {
                return bottomLayer.biome();
            }
            if (y <= bottomLayer.clippedSurfaceY() - 2 && !getComplex().isTerrain3DSurface(x, y, z)) {
                return getCaveOrMantleBiome(x, y, z);
            }
            return bottomLayer.biome();
        }
        if (y <= getHeight(x, z) - 2 && !getComplex().isTerrain3DSurface(x, y, z)) {
            return getCaveOrMantleBiome(x, y, z);
        }

        return getSurfaceBiome(x, z);
    }

    private static IrisBiome dimensionStackBiome(DimensionStackLayout layout, int y) {
        DimensionStackLayout.Layer bottom = layout.layersBottomToTop().get(0);
        DimensionStackLayout.Layer owner = layout.layerAt(y);
        return owner == bottom ? null : owner.biome();
    }

    default String getObjectPlacementKey(int x, int y, int z) {
        MantleChunk<Matter> chunk = getMantle().getMantle().useChunk(x >> 4, z >> 4);
        try {
            String raw = chunk.get(x & 15, y, z & 15, String.class);
            StructurePlacementMarker.Decoded marker = StructurePlacementMarker.decode(raw);
            return marker != null ? marker.objectKey() + "@" + marker.placementId() : raw == null || raw.isEmpty() ? null : raw;
        } finally {
            chunk.release();
        }
    }

    default PlacedObject getObjectPlacement(int x, int y, int z) {
        MantleChunk<Matter> chunk = getMantle().getMantle().useChunk(x >> 4, z >> 4);
        try {
            return getObjectPlacement(x, y, z, chunk);
        } finally {
            chunk.release();
        }
    }

    default PlacedObject getObjectPlacement(int x, int y, int z, MantleChunk<Matter> chunk) {
        String objectAt = chunk.get(x & 15, y, z & 15, String.class);
        return resolveObjectPlacementMarker(x, z, objectAt);
    }

    default PlacedObject resolveObjectPlacementMarker(int x, int z, @Nullable String objectAt) {
        if (objectAt == null || objectAt.isEmpty()) {
            return null;
        }

        StructurePlacementMarker.Decoded marker = StructurePlacementMarker.decode(objectAt);
        if (marker == null) {
            return null;
        }
        String object = marker.objectKey();
        int id = marker.placementId();
        if (marker.loot() != null) {
            return new PlacedObject(IrisObjectPlacement.filledFrom(marker.loot()), null, id);
        }

        // Neither a recipe nor a layout's own drawing is baked to answer this.
        boolean procedural = ProceduralObjectCatalog.isProceduralKey(object);
        boolean unsaved = procedural || SiteDrawing.isDrawnKey(object);
        IrisObject placedObject = unsaved ? null : getData().getObjectLoader().load(object);
        if (marker.structureAware()) {
            IrisStructure structure = getData().load(IrisStructure.class, marker.structureKey(), false);
            IrisObjectPlacement placement = placedObject == null && !unsaved || structure == null
                    ? null
                    : structure.createLootPlacement(object);
            return new PlacedObject(placement, placedObject, id);
        }

        String recipe = procedural ? ProceduralObjectCatalog.KEY_PREFIX + ProceduralObjectCatalog.definitionPath(object) : object;
        IrisRegion region = getComplex().getRegionStream().get(x, z);
        IrisObjectPlacement placement = findPlacement(region.placements(), object, recipe);
        if (placement == null) {
            IrisBiome biome = getComplex().getTrueBiomeStream().get(x, z);
            placement = findPlacement(biome.placements(), object, recipe);
            if (placement == null) {
                placement = findPlacement(biome.getIslandPlacements(getData()), object, recipe);
            }
        }
        UpperDimensionContext upper = placement == null ? UpperDimensionContext.placingObjects(this) : null;
        if (upper != null) {
            placement = findPlacement(upper.getUpperBiome(x, z).placements(), object, recipe);
            if (placement == null) {
                placement = findPlacement(upper.getUpperRegion(x, z).placements(), object, recipe);
            }
        }
        return new PlacedObject(placement, placedObject, id);
    }

    /** The first placement that names the object, or the recipe it is one variant of. */
    private IrisObjectPlacement findPlacement(List<IrisObjectPlacement> placements, String object, String recipe) {
        for (IrisObjectPlacement placement : placements) {
            KList<String> place = placement.compatPlace(getData());
            if (place.contains(object) || place.contains(recipe)) {
                return placement;
            }
        }
        return null;
    }

    int getCacheID();

    default boolean hasObjectPlacement(String objectKey) {
        String normalizedObjectKey = normalizeObjectPlacementKey(objectKey);
        if (normalizedObjectKey.isBlank()) {
            return false;
        }

        IrisData data = getData();
        Set<String> biomeKeys = getDimension().getReachableBiomes(this).stream()
                .filter((i) -> containsObjectPlacement(i.placements(), normalizedObjectKey, data)
                        || containsObjectPlacement(i.getIslandPlacements(data), normalizedObjectKey, data))
                .map(IrisRegistrant::getLoadKey)
                .collect(Collectors.toSet());
        Set<String> regionKeys = getDimension().getAllRegions(this).stream()
                .filter((i) -> i.getAllBiomeIds(getDimension(), this).stream().anyMatch(biomeKeys::contains)
                        || containsObjectPlacement(i.placements(), normalizedObjectKey, data))
                .map(IrisRegistrant::getLoadKey)
                .collect(Collectors.toSet());
        UpperDimensionContext upper = UpperDimensionContext.placingObjects(this);
        return !regionKeys.isEmpty() || upper != null && upper.objectHosts().stream()
                .anyMatch(host -> containsObjectPlacement(host.placements(), normalizedObjectKey, upper.getData()));
    }

    private static boolean containsObjectPlacement(List<IrisObjectPlacement> placements, String normalizedObjectKey, IrisData data) {
        for (IrisObjectPlacement placement : placements) {
            if (placement.getPlace() == null || placement.getPlace().isEmpty()) {
                continue;
            }
            for (String placedObject : placement.compatPlace(data)) {
                if (ProceduralObjectCatalog.mayBeSame(normalizeObjectPlacementKey(placedObject), normalizedObjectKey)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String normalizeObjectPlacementKey(String objectKey) {
        if (objectKey == null) {
            return "";
        }

        String normalized = objectKey.trim().replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.endsWith(".iob")) {
            normalized = normalized.substring(0, normalized.length() - 4);
        }
        return normalized.toLowerCase(Locale.ROOT);
    }

    default void cleanupMantleChunk(int x, int z) {
        if (getPlatformHooks().shouldSkipMantleCleanup(this)) {
            return;
        }
        if (IrisSettings.get().getPerformance().isTrimMantleInStudio() || !isStudio()) {
            getMantle().cleanupChunksCoveredBy(x, z, false);
        }
    }
}
