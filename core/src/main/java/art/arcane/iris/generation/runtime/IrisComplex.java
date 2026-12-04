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

import art.arcane.iris.generation.bake.BakePlane;
import art.arcane.iris.generation.bake.ChunkBakeCache;
import art.arcane.iris.generation.bake.ChunkPlanes;
import art.arcane.iris.generation.bake.PlaneSource;
import art.arcane.iris.generation.stream.BakedDoubleStream;
import art.arcane.iris.generation.stream.BakedHeightStream;
import art.arcane.iris.generation.stream.BakedStream;
import art.arcane.iris.generation.stream.GenerationStreams;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.subterrain.SubterrainRasterizer;


import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.studio.generation.BiomeBuffetLayout;
import art.arcane.iris.world.history.TransitionGenerationPlan;
import art.arcane.iris.world.history.TransitionDisplacementField;
import art.arcane.iris.generation.decoration.HydrologyVegetation;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.image.IrisImageMapApplication;
import art.arcane.iris.generation.image.IrisImageMapRuntime;
import art.arcane.iris.generation.mantle.ObjectContinuationBundle;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeGeneratorLink;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.terrain.transform.TerrainTransformRegistry;
import art.arcane.iris.generation.terrain.transform.TerrainTransformRuntime;
import art.arcane.iris.generation.terrain.transform.TerrainTransformer;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.generation.terrain.Terrain3DRuntime;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import lombok.AccessLevel;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Data
@EqualsAndHashCode(exclude = {"data", "focus", "picking", "selection", "boundsGrid", "baseHeight", "bakeCache", "rockSource", "fluidSource", "childSelector", "surfaceBiomeResolver", "naturalHeightSource", "naturalTrueBiomeSource", "trueBiomeSource", "imageMapRuntime", "terrainEngine", "terrain3D", "hydrologyRuntime", "shoreBiomes", "waterVegetation", "water", "biomeLineages"})
@ToString(exclude = {"data", "focus", "picking", "selection", "boundsGrid", "baseHeight", "bakeCache", "rockSource", "fluidSource", "childSelector", "surfaceBiomeResolver", "naturalHeightSource", "naturalTrueBiomeSource", "trueBiomeSource", "imageMapRuntime", "terrainEngine", "terrain3D", "hydrologyRuntime", "shoreBiomes", "waterVegetation", "water", "biomeLineages"})
public final class IrisComplex implements DataProvider {
    private static final int STUDIO_NOISE_CACHE_SIZE = 32_768;
    private static final int TERRAIN_COLUMN_CACHE_SIZE = 524_288;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient EffectiveWaterField water;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient NoiseBoundsGrid boundsGrid;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient BaseTerrainHeight baseHeight;
    @Getter(AccessLevel.NONE)
    private final transient ChunkBakeCache bakeCache;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient BiomeFocus focus;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient BiomePicking picking;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient BiomeSelection selection;
    @Getter(AccessLevel.NONE)
    private final transient ProceduralStream<NativeBlockState> rockSource;
    @Getter(AccessLevel.NONE)
    private final transient ProceduralStream<NativeBlockState> fluidSource;
    @Getter(AccessLevel.NONE)
    private final transient ProceduralStream<Double> naturalHeightSource;
    @Getter(AccessLevel.NONE)
    private final transient ProceduralStream<IrisBiome> naturalTrueBiomeSource;
    @Getter(AccessLevel.NONE)
    private final transient ProceduralStream<IrisBiome> trueBiomeSource;
    private final TransitionGenerationPlan transitionGenerationPlan;
    @Getter(AccessLevel.NONE)
    private final transient boolean detached;
    private RNG rng;
    private double fluidHeight;
    private IrisData data;
    private final transient PackRuntime packRuntime;
    private Map<IrisInterpolator, Set<IrisGenerator>> generators;
    private ProceduralStream<IrisBiome> naturalTrueBiomeStream;
    private ProceduralStream<IrisBiome> trueBiomeStream;
    private ProceduralStream<Double> naturalHeightStream;
    private ProceduralStream<Double> baseTerrainHeightStream;
    private final transient Engine terrainEngine;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient TerrainTransformStreams transformStreams;
    @Getter(AccessLevel.NONE)
    private transient Terrain3DRuntime terrain3D;
    private ProceduralStream<Double> unblendedNaturalHeightStream;
    private final TransitionDisplacementField transitionDisplacement;
    private ProceduralStream<Double> heightStream;
    private ProceduralStream<Integer> roundedHeighteightStream;
    private ProceduralStream<Double> maxHeightStream;
    private ProceduralStream<Double> heightFluidStream;
    private ProceduralStream<Double> slopeStream;
    private ProceduralStream<Double> naturalSlopeStream;
    private ProceduralStream<Double> shoreSlopeStream;
    private ProceduralStream<Double> waterHeadStream;
    private ProceduralStream<WaterRole> waterRoleStream;
    private ProceduralStream<Integer> topSurfaceStream;
    private ProceduralStream<NativeBlockState> rockStream;
    private ProceduralStream<NativeBlockState> fluidStream;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient HydrologyFluids fluids;
    @Getter(AccessLevel.NONE)
    private final transient HydrologyVegetationSource waterVegetation;
    private Set<IrisBiome> generatorBiomes;
    @Setter(AccessLevel.NONE)
    private final transient HydrologyRuntime hydrologyRuntime;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient HydrologyShoreBiomes shoreBiomes;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient BiomeLineages biomeLineages;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient boolean shoreBands;
    @Setter(AccessLevel.NONE)
    private final transient SubterrainPlanner subterrainPlanner;
    private transient IrisImageMapRuntime imageMapRuntime;
    @Getter(AccessLevel.NONE)
    private final transient BiomeChildSelector childSelector;
    @Getter(AccessLevel.NONE)
    private final transient SurfaceBiomeResolver surfaceBiomeResolver;

    public IrisComplex(Engine engine) {
        this(engine, false, null, false);
    }

    public IrisComplex(Engine engine, boolean simple) {
        this(engine, simple, null, false);
    }

    public IrisComplex(Engine engine, TransitionGenerationPlan transitionGenerationPlan, boolean detached) {
        this(engine, false, transitionGenerationPlan, detached);
    }

    IrisComplex(Engine engine, boolean simple, TransitionGenerationPlan transitionGenerationPlan, boolean detached) {
        terrainEngine = engine;
        if (engine.getDimension().allowsSubterrainFeatures()) {
            SubterrainRasterizer.validateMaterials(engine.getDimension().getSubterrainFeatures());
        }
        subterrainPlanner = new SubterrainPlanner(new SubterrainPlanner.Options(
                engine.getDimension().allowsSubterrainFeatures() ? engine.getDimension().getSubterrainFeatures() : List.of(),
                engine.getSeedManager().getBodies(),
                engine.getDimension().getMinHeight(), engine.getDimension().getMaxHeight(),
                (x, z) -> getRegionStream().get(x, z).getLoadKey()),
                bounds -> transitionGenerationPlan == null || transitionGenerationPlan.allowsNewFootprint(
                        bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ()));
        this.detached = detached;
        this.transitionGenerationPlan = transitionGenerationPlan;
        int cacheSize = noiseCacheSize(engine, engine.getEnvironment().currentSettings().getPerformance().getNoiseCacheSize(), detached);
        this.rng = new RNG(engine.getSeedManager().getComplex());
        this.data = engine.getData();
        this.packRuntime = PackRuntime.of(engine, data);
        picking = new BiomePicking(engine::getDimension, data, rng, packRuntime);
        childSelector = new BiomeChildSelector(packRuntime, IrisBiome.childStyleSeed(rng, 123), this);
        imageMapRuntime = IrisImageMapRuntime.compile(engine);
        double height = engine.getMaxHeight();
        fluidHeight = engine.getDimension().getFluidHeight();
        generators = new HashMap<>();
        generatorBiomes = Collections.newSetFromMap(new IdentityHashMap<>());
        focus = BiomeFocus.of(engine);
        KList<IrisRegion> preparedRegions = new KList<>();

        //@builder
        if (focus.buffetActive()) {
            for (BiomeBuffetLayout.Cell cell : focus.buffet().cells()) {
                prepareRegion(cell.region(), preparedRegions);
                cell.region().getNaturalBiomes(this).forEach(this::registerGenerators);
                registerGenerators(cell.biome());
            }
        } else if (focus.region() != null) {
            prepareRegion(focus.region(), preparedRegions);
            focus.region().getNaturalBiomes(this).forEach(this::registerGenerators);
        } else {
            engine.getDimension().getRegions().forEach(regionKey -> {
                IrisRegion region = data.getRegionLoader().load(regionKey);
                if (region == null || region.isCompatExcluded()) {
                    return;
                }
                prepareRegion(region, preparedRegions);
                region.getNaturalBiomes(this).forEach(this::registerGenerators);
            });
            for (IrisRegion region : imageMapRuntime.getMappedRegions()) {
                prepareRegion(region, preparedRegions);
                region.getNaturalBiomes(this).forEach(this::registerGenerators);
            }
            imageMapRuntime.getMappedBiomes().forEach(this::registerGenerators);
        }
        boolean naturalBiomesFixed = hasFixedNaturalBiomeNoise(engine.getDimension(), generatorBiomes);
        InferredBiomeStreams inferredBiomes = picking.compileAll(preparedRegions);
        GeneratorGroup[] generatorGroups = focus.biome() == null && !focus.buffetActive()
                ? GeneratorGroup.contributing(GeneratorGroup.freeze(generators), baseCapableBiomes(preparedRegions))
                : GeneratorGroup.freeze(generators);
        TerrainGenerators terrainGenerators = TerrainGenerators.freeze(generatorGroups, generatorBiomes, focus.biome());
        RegionBounds regionBounds = !focus.pinsBiomes() && !imageMapRuntime.has(IrisImageMapApplication.BIOME)
                ? RegionBounds.compile(preparedRegions, terrainGenerators.groupCount(), new BoundsReach(), terrainGenerators::groupBounds)
                : null;
        Map<IrisBiome, GeneratorGroup[]> buffetGroups = compileBuffetGeneratorGroups();
        boundsGrid = new NoiseBoundsGrid(terrainGenerators, new TerrainBiomeReads(), regionBounds,
                engine.getDimension().getBiomeBoundsSamplingStep(), focus.buffetActive());
        baseHeight = new BaseTerrainHeight(engine, packRuntime, rng, imageMapRuntime, boundsGrid, buffetGroups, naturalBiomesFixed);
        bakeCache = new ChunkBakeCache(new BakeSource(), detached ? ChunkBakeCache.MINIMUM_CAPACITY
                : ChunkBakeCache.capacityFor(Runtime.getRuntime().maxMemory()));
        rockSource = engine.getDimension().getRockPalette().getLayerGenerator(rng.nextParallelRNG(45), packRuntime).stream()
                .select(engine.getDimension().getRockPalette().getBlockData(data));
        rockStream = new BakedStream<>(bakeCache, BakePlane.ROCK, rockSource);
        fluidSource = engine.getDimension().getFluidPalette().getLayerGenerator(rng.nextParallelRNG(78), packRuntime).stream()
                .select(engine.getDimension().getFluidPalette().getBlockData(data));
        fluidStream = new BakedStream<>(bakeCache, BakePlane.FLUID, fluidSource);
        selection = new BiomeSelection(engine, picking, inferredBiomes, focus, bakeCache, childSelector, imageMapRuntime);
        baseTerrainHeightStream = new BakedDoubleStream(bakeCache, BakePlane.BASE_HEIGHT,
                ProceduralStream.ofDouble(baseHeight::unblendedNaturalHeight));
        boolean terrain3DEnabled = validateTerrain3D(generatorBiomes);
        terrain3D = !terrain3DEnabled ? null : new Terrain3DRuntime(
                new Terrain3DRuntime.Sources(
                        (x, z) -> baseTerrainHeightStream.getDouble(x, z),
                        this::sampleTerrain3DBiome),
                new Terrain3DRuntime.Options(engine.getSeedManager().getTerrain(), engine.getHeight(),
                        fluidHeight, packRuntime, terrain3DEnabled, TERRAIN_COLUMN_CACHE_SIZE));
        unblendedNaturalHeightStream = terrain3DEnabled
                ? ProceduralStream.ofDouble(this::sampleTerrain3DHeight)
                : baseTerrainHeightStream;
        transitionDisplacement = transitionGenerationPlan == null ? null : new TransitionDisplacementField(
                transitionGenerationPlan, new TransitionDisplacementField.Sources(
                (x, z) -> unblendedNaturalHeightStream.getDouble(x, z), engine.getHeight()));
        naturalHeightSource = transitionDisplacement == null
                ? unblendedNaturalHeightStream
                : ProceduralStream.ofDouble((x, z) -> transitionDisplacement.height(
                blockCoordinate(x), blockCoordinate(z), unblendedNaturalHeightStream.getDouble(x, z)));
        naturalHeightStream = new BakedDoubleStream(bakeCache, BakePlane.NATURAL_HEIGHT, naturalHeightSource);
        naturalTrueBiomeSource = focus.pinsBiomes() ? focus.biomes()
                : ProceduralStream.of(this::sampleNaturalTrueBiome, this::sampleNaturalTrueBiome,
                Interpolated.of(value -> 0D, value -> null));
        naturalTrueBiomeStream = new BakedStream<>(bakeCache, BakePlane.NATURAL_TRUE_BIOME, naturalTrueBiomeSource);
        shoreBiomes = new HydrologyShoreBiomes(engine.getDimension(), data, engine.getSeedManager().getBodies());
        biomeLineages = BiomeLineages.compile(!focus.pinsBiomes() ? baseCapableBiomes(preparedRegions) : List.of(), this);
        hydrologyRuntime = HydrologyRuntime.create(engine, this);
        water = new EffectiveWaterField(hydrologyRuntime, transitionGenerationPlan, transitionDisplacement, new NaturalWaterGround());
        fluids = HydrologyFluids.compile(hydrologyRuntime, rng, data, packRuntime);
        KList<IrisRegion> policyRegions = hydrologyRuntime.enabled() ? engine.getDimension().getAllRegions(engine) : new KList<>();
        KList<IrisBiome> policyBiomes = hydrologyRuntime.enabled() ? engine.getDimension().getReachableBiomes(engine) : new KList<>();
        waterVegetation = hydrologyRuntime.enabled() ? HydrologyVegetationSource.create(engine.getDimension(), hydrologyRuntime.settings(), data,
                policyRegions, policyBiomes) : HydrologyVegetationSource.NONE;
        shoreBands = hydrologyRuntime.enabled() && HydrologyShoreBiomes.banded(engine.getDimension(), policyRegions, policyBiomes);
        heightStream = new BakedHeightStream(bakeCache, () -> terrainEngine.getPlatformHooks().isMainThread(),
                this::resolveHydrologyTerrainHeight, this::resolveHydrologyTerrainHeight);
        roundedHeighteightStream = GenerationStreams.contextInjecting(heightStream, engine, (c, x, z) -> c.getHeight().getDouble(x, z))
                .round();
        slopeStream = GenerationStreams.contextInjecting(heightStream, engine, (c, x, z) -> c.getHeight().getDouble(x, z))
                .slope(3);
        naturalSlopeStream = GenerationStreams.cache2DDouble(naturalHeightStream.slope(3), "naturalSlopeStream", engine, cacheSize);
        // Terrain3D column heights resolve the surface biome, so the shore band reads the pre-terrain3D slope or it recurses.
        shoreSlopeStream = terrain3DEnabled ? baseTerrainHeightStream.slope(3) : naturalSlopeStream;
        surfaceBiomeResolver = new SurfaceBiomeResolver(selection.picks(InferredType.LAND), selection.picks(InferredType.SEA),
                selection.picks(InferredType.SHORE), shoreSlopeStream);
        trueBiomeSource = focus.pinsBiomes() ? focus.biomes()
                : heightStream.convertAware2D((terrainHeight, x, z) -> resolveHydrologySurfaceBiome(terrainHeight, x, z));
        trueBiomeStream = new BakedStream<>(bakeCache, BakePlane.TRUE_BIOME, trueBiomeSource);
        waterHeadStream = GenerationStreams.cache2DDouble(ProceduralStream.ofDouble(this::resolveWaterHead), "waterHeadStream", engine, cacheSize);
        waterRoleStream = ProceduralStream.of(this::resolveWaterRole, Interpolated.of(role -> 0D, value -> WaterRole.NONE));
        heightFluidStream = GenerationStreams.cache2DDouble(ProceduralStream.ofDouble((x, z) -> Math.max(
                        heightStream.getDouble(x, z),
                        waterHeadStream.getDouble(x, z)
                )), "heightFluidStream", engine, cacheSize);
        maxHeightStream = ProceduralStream.ofDouble((x, z) -> height);
        //@done
        transformStreams = compileTerrainTransform(engine);
    }

    private TerrainTransformStreams compileTerrainTransform(Engine engine) {
        if (engine.getDimension().getTerrainTransform() == null) {
            return null;
        }
        TerrainTransformer transformer = TerrainTransformRegistry.discover().resolve(engine.getDimension().getTerrainTransform());
        if (transformer == null) {
            return null;
        }
        return new TerrainTransformStreams(
                new TerrainTransformRuntime(new TerrainTransformRuntime.Options(engine, this), transformer),
                new NaturalTerrainUnderTransform());
    }

    /**
     * The Studio-wide cache exists for the runtime a player edits against. Detached runtimes serve
     * historical activations (transition bands, saved-biome queries) and keep the configured size, or
     * every hotload would add another full set of Studio caches to the resident set.
     */
    static int noiseCacheSize(Engine engine, int configuredSize, boolean detached) {
        return engine.isStudio() && !detached ? Math.max(configuredSize, STUDIO_NOISE_CACHE_SIZE) : configuredSize;
    }

    void enablePreparedHydrologyCache(PreparedHydrologyCacheIdentity identity) {
        hydrologyRuntime.persistUnder(identity);
    }

    void openHydrologyPlanStore() {
        hydrologyRuntime.openPlanStore();
    }

    void closeHydrologyPlanStore() {
        hydrologyRuntime.closePlanStore();
    }

    private double sampleTerrain3DHeight(double x, double z) {
        return terrain3D.height(blockCoordinate(x), blockCoordinate(z));
    }

    private IrisBiome sampleTerrain3DBiome(int x, int z) {
        IrisBiome focused = focus.biomeAt(x, z);
        if (focused != null) {
            return focused;
        }
        IrisBiome mapped = imageMapRuntime.sampleBiome(x, z);
        return mapped == null
                ? fixBiomeType(baseTerrainHeightStream.getDouble(x, z), selection.baseBiomes().get(x, z),
                        selection.regions().get(x, z), (double) x, (double) z, fluidHeight)
                : mapped;
    }

    public Terrain3DColumn naturalTerrainColumn(int x, int z) {
        if (terrain3D == null || !terrain3D.active()) {
            return null;
        }
        Terrain3DColumn column = terrain3D.column(x, z);
        if (transitionDisplacement != null && column.shaped()) {
            int offset = (int) Math.round(naturalHeightStream.getDouble(x, z)) - column.topY();
            column = column.displaced(offset, terrainEngine.getHeight());
        }
        return column.shaped() ? column : null;
    }

    public boolean hasTerrain3D() {
        return terrain3D != null && terrain3D.active();
    }

    public Terrain3DColumn terrainColumn(int x, int z) {
        Terrain3DColumn transformed = transformedColumn(x, z);
        if (transformed != null) {
            return transformed;
        }
        return originalTerrainColumn(x, z);
    }

    Terrain3DColumn originalTerrainColumn(int x, int z) {
        if (!hasTerrain3D()) {
            return null;
        }
        if (terrainEngine != null && terrainEngine.answersFromNaturalTerrain(x, z)) {
            return naturalTerrainColumn(x, z);
        }
        return hydrologyOwnsTerrain(x, z) ? null : naturalTerrainColumn(x, z);
    }

    public boolean hydrologyOwnsTerrain(int x, int z) {
        return water.ownsTerrain(x, z);
    }

    public void prepareGenerationWater(int chunkX, int chunkZ) {
        water.prepare(chunkX, chunkZ);
    }

    public boolean isTerrain3DOpening(int x, int y, int z) {
        Terrain3DColumn column = terrainColumn(x, z);
        return column != null && y >= column.minY() && y < column.topY() && !column.isSolid(y)
                && (terrainEngine == null || !terrainEngine.isAdditionalTerrainOwned(x, y, z));
    }

    public boolean isTerrain3DSurface(int x, int y, int z) {
        Terrain3DColumn column = terrainColumn(x, z);
        if (column == null || y < column.minY()) {
            return false;
        }
        if (!column.isSolid(y)) {
            return true;
        }
        int surface = column.surfaceY(y);
        return surface >= y && surface - y < 2;
    }

    public double terrainSurfaceSlope(int x, int surfaceY, int z) {
        Terrain3DColumn column = terrainColumn(x, z);
        if (column == null || surfaceY >= column.topY() || column.surfaceY(surfaceY) != surfaceY) {
            return getSlopeStream().getDouble(x, z);
        }
        return calculateNaturalSlope(surfaceY,
                nearbyTerrainSurfaceHeight(x + 3, surfaceY, z),
                nearbyTerrainSurfaceHeight(x, surfaceY, z + 3));
    }

    private double nearbyTerrainSurfaceHeight(int x, int surfaceY, int z) {
        Terrain3DColumn column = terrainColumn(x, z);
        return column == null ? getHeightStream().getDouble(x, z) : column.nearestSurfaceY(surfaceY);
    }

    public void sampleHydrologyHeights(int[] xs, int[] zs, int from, int to, boolean baseOnly, double[] heights) {
        int count = to - from;
        if (count <= 0) {
            return;
        }
        if (!baseHeight.batched()) {
            ProceduralStream<Double> stream = baseOnly ? baseTerrainHeightStream : naturalHeightStream;
            for (int index = 0; index < count; index++) {
                heights[index] = stream.getDouble(xs[from + index], zs[from + index]);
            }
            return;
        }
        baseHeight.batchMemoized(xs, zs, from, count, heights);
        if (baseOnly || terrain3D == null && transitionDisplacement == null) {
            return;
        }
        for (int index = 0; index < count; index++) {
            heights[index] = naturalHeightStream.getDouble(xs[from + index], zs[from + index]);
        }
    }

    private void prefetchBaseHeights(int chunkX, int chunkZ, long[] naturalMissing) {
        ChunkPlanes.Plane base = bakeCache.plane(BakePlane.BASE_HEIGHT, chunkX, chunkZ);
        int originX = chunkX << 4;
        int originZ = chunkZ << 4;
        long[] compute = new long[4];
        boolean any = false;
        for (int index = 0; index < 256; index++) {
            if ((naturalMissing[index >>> 6] & (1L << (index & 63))) == 0L || base.ready(index)) {
                continue;
            }
            int x = originX + (index & 15);
            int z = originZ + (index >> 4);
            if (terrain3D != null && !terrain3D.requiresBaseHeight(x, z)) {
                continue;
            }
            compute[index >>> 6] |= 1L << (index & 63);
            any = true;
        }
        if (!any) {
            return;
        }
        double[] values = new double[256];
        long revision = ProvisionalSampling.revision();
        baseHeight.bakeChunk(chunkX, chunkZ, compute, values);
        if (revision != ProvisionalSampling.revision()) {
            return;
        }
        for (int index = 0; index < 256; index++) {
            if ((compute[index >>> 6] & (1L << (index & 63))) != 0L) {
                base.storeDouble(index, values[index]);
            }
        }
    }

    private final class BakeSource implements PlaneSource {
        @Override
        public void fill(BakePlane plane, int chunkX, int chunkZ, long[] missing, Object values) {
            switch (plane) {
                case REGION -> objectPlane(selection.regionSource(), chunkX, chunkZ, missing, (Object[]) values);
                case BASE_BIOME -> objectPlane(selection.baseBiomeSource(), chunkX, chunkZ, missing, (Object[]) values);
                case BASE_HEIGHT -> baseHeight.bakeChunk(chunkX, chunkZ, missing, (double[]) values);
                case NATURAL_HEIGHT -> naturalPlane(chunkX, chunkZ, missing, (double[]) values);
                case NATURAL_TRUE_BIOME -> objectPlane(naturalTrueBiomeSource, chunkX, chunkZ, missing, (Object[]) values);
                case HEIGHT -> heightPlane(chunkX, chunkZ, missing, (double[]) values);
                case TRUE_BIOME -> objectPlane(trueBiomeSource, chunkX, chunkZ, missing, (Object[]) values);
                case ROCK -> objectPlane(rockSource, chunkX, chunkZ, missing, (Object[]) values);
                case FLUID -> objectPlane(fluidSource, chunkX, chunkZ, missing, (Object[]) values);
                case CAVE_BIOME -> objectPlane(selection.caveSource(), chunkX, chunkZ, missing, (Object[]) values);
            }
        }

        @Override
        public boolean mainThread() {
            return terrainEngine.getPlatformHooks().isMainThread();
        }

        private void objectPlane(ProceduralStream<?> source, int chunkX, int chunkZ, long[] missing, Object[] values) {
            int originX = chunkX << 4;
            int originZ = chunkZ << 4;
            for (int index = 0; index < 256; index++) {
                if ((missing[index >>> 6] & (1L << (index & 63))) != 0L) {
                    values[index] = source.get(originX + (index & 15), originZ + (index >> 4));
                }
            }
        }

        private void naturalPlane(int chunkX, int chunkZ, long[] missing, double[] values) {
            prefetchBaseHeights(chunkX, chunkZ, missing);
            int originX = chunkX << 4;
            int originZ = chunkZ << 4;
            for (int index = 0; index < 256; index++) {
                if ((missing[index >>> 6] & (1L << (index & 63))) != 0L) {
                    values[index] = naturalHeightSource.getDouble(originX + (index & 15), originZ + (index >> 4));
                }
            }
        }

        private void heightPlane(int chunkX, int chunkZ, long[] missing, double[] values) {
            int originX = chunkX << 4;
            int originZ = chunkZ << 4;
            if (!terrainEngine.getPlatformHooks().isMainThread() && !ChunkBakeCache.inSparseScope()) {
                bakeCache.complete(BakePlane.NATURAL_HEIGHT, chunkX, chunkZ);
            }
            for (int index = 0; index < 256; index++) {
                if ((missing[index >>> 6] & (1L << (index & 63))) != 0L) {
                    values[index] = resolveHydrologyTerrainHeight(originX + (index & 15), originZ + (index >> 4));
                }
            }
        }
    }

    public long[] bakeCensus() {
        return bakeCache.census();
    }

    static double calculateNaturalSlope(double naturalHeight, double easternHeight, double southernHeight) {
        double deltaX = easternHeight - naturalHeight;
        double deltaZ = southernHeight - naturalHeight;
        return Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);
    }

    /** The biome list the given region picks this spot's base biome from. */
    public InferredType baseTypeIn(IrisRegion region, double x, double z) {
        return selection.baseTypeIn(region, x, z);
    }

    /**
     * The noise that picks one of the region's biomes of this type, before rarity splits it. Image maps and the
     * studio biome buffet bypass it.
     */
    public ProceduralStream<Double> biomePickNoiseStream(IrisRegion region, InferredType inferredType) {
        return picking.pickNoise(region, inferredType);
    }

    public double biomePickNoise(IrisRegion region, InferredType inferredType, double x, double z) {
        return biomePickNoiseStream(region, inferredType).getDouble(x, z);
    }

    /**
     * The region's biomes of this type in the order their rarities split the picking noise.
     */
    public KList<IrisBiome> noisePickedBiomes(IrisRegion region, InferredType inferredType) {
        return picking.load(region, inferredType);
    }

    /**
     * The biome the noise picks from the region's biomes of this type, before child biomes or the coast replace it.
     */
    public IrisBiome biomePickedByNoise(IrisRegion region, InferredType inferredType, double x, double z) {
        return selection.picksIn(region, inferredType).get(x, z);
    }

    /**
     * The dimension's regions in the order their rarities split the region noise.
     */
    public KList<IrisRegion> noisePickedRegions() {
        return picking.regions();
    }

    /**
     * The base biome a spot gets in the given region, before the terrain height can move it to another biome list,
     * and the list it was picked from.
     */
    public BiomePick basePickIn(IrisRegion region, double x, double z) {
        return selection.basePickIn(region, x, z);
    }

    /**
     * The surface biome a spot would get if it belonged to the given region, and the biome list it came from, for
     * previewing one region across the map.
     */
    public BiomePick surfacePickAsIfIn(IrisRegion region, double x, double z) {
        BiomePick base = basePickIn(region, x, z);
        if (focus.biome() != null) {
            return base;
        }
        SurfaceBiomeResolver regionSurface = new SurfaceBiomeResolver(
                selection.picksIn(region, InferredType.LAND),
                selection.picksIn(region, InferredType.SEA),
                selection.picksIn(region, InferredType.SHORE),
                shoreSlopeStream);
        IrisBiome surface = regionSurface.resolve(heightStream.getDouble(x, z), base.biome(), region, x, z, fluidHeight);
        return surface == base.biome() ? base : new BiomePick(childSelector.implode(surface, x, z), surface.getInferredType());
    }

    public IrisBiome surfaceBiomeAsIfIn(IrisRegion region, double x, double z) {
        return surfacePickAsIfIn(region, x, z).biome();
    }

    public record BiomePick(IrisBiome biome, InferredType type) {
    }

    public Map<String, ProceduralStream<NativeBlockState>> getWaterFluidStreams() {
        return fluids.profiles();
    }

    public IrisHydrologyMaterials getPondMaterials() {
        return fluids.pondMaterials();
    }

    public NativeBlockState resolveSeaFluid(double x, double z) {
        NativeBlockState historical = historicalSurfaceFluid(x, z);
        return historical != null ? historical : fluidStream.get(x, z);
    }

    private NativeBlockState historicalSurfaceFluid(double x, double z) {
        if (transitionDisplacement == null) {
            return null;
        }
        String historical = transitionDisplacement.fluidStateKey(blockCoordinate(x), blockCoordinate(z));
        if (historical == null || historical.isEmpty()) {
            return null;
        }
        NativeBlockState fluid = terrainEngine.getEnvironment().platform().get().registries().blockOrNull(historical);
        if (fluid == null || !fluid.isFluid()) {
            throw new IllegalStateException("Historical surface fluid is unavailable: " + historical);
        }
        return fluid;
    }

    public NativeBlockState resolveWaterFluid(int x, int z) {
        String profile = water.fluidProfile(x, z);
        if (profile == null) {
            throw new IllegalStateException("Column " + x + "," + z + " has no water fluid in its hydrology raster");
        }
        return resolveWaterFluid(profile, x, z);
    }

    public NativeBlockState resolveWaterFluid(String profile, int x, int z) {
        if (HydrologyCaveCell.SEA_FLUID.equals(profile)) {
            return resolveSeaFluid(x, z);
        }
        ProceduralStream<NativeBlockState> stream = fluids.profile(profile);
        if (stream == null) {
            throw new IllegalArgumentException("Unknown hydrology fluid profile: " + profile);
        }
        return stream.get(x, z);
    }

    public NativeBlockState resolveCaveCellFluid(String profile, int x, int z) {
        if (HydrologyCaveCell.SEA_FLUID.equals(profile)) {
            return resolveSeaFluid(x, z);
        }
        ProceduralStream<NativeBlockState> stream = fluids.profile(profile);
        if (stream != null) {
            return stream.get(x, z);
        }
        IrisLogging.warnOnce("hydrology-cave-cell-fluid:" + profile,
                "Cave water with the unknown fluid profile '%s' uses the dimension fluid instead.", profile);
        return fluidStream.get(x, z);
    }

    public void effectiveWaterHeads(int chunkX, int chunkZ, ChunkWaterRaster[] around, int[] heads) {
        water.heads(chunkX, chunkZ, around, heads);
    }

    public IrisHydrologyMaterials resolveWaterMaterials(int x, int z) {
        if (resolveWaterRole(x, z) == WaterRole.NONE) {
            return null;
        }
        HydrologyTier tier = water.settledRasterAt(x, z).tier(x & 15, z & 15);
        return tier == null ? fluids.pondMaterials() : tier.materials();
    }

    public HydrologyVegetation.Decorators resolveWaterDecorators(int x, int z) {
        if (!waterVegetation.planted()) {
            return HydrologyVegetation.Decorators.EMPTY;
        }
        HydrologyTier tier = water.settledRasterAt(x, z).tier(x & 15, z & 15);
        return waterVegetation.decorators(tier, baseBiomeLineage(x, z), selection.regions().get(x, z));
    }

    public List<IrisBiome> baseBiomeLineage(int x, int z) {
        IrisBiome biome = selection.baseBiomes().get(x, z);
        if (!biomeLineages.inherits(biome)
                || imageMapRuntime.has(IrisImageMapApplication.BIOME) && imageMapRuntime.sampleBiome(x, z) != null) {
            return biomeLineages.root(biome);
        }
        return childLineage(biome, x, z);
    }

    double resolveHydrologyTerrainHeight(double x, double z) {
        long column = water.column(blockCoordinate(x), blockCoordinate(z));
        double natural = naturalHeightStream.getDouble(x, z);
        if (column == EffectiveWater.NATURAL) {
            return natural;
        }
        int ground = EffectiveWater.ground(column);
        return ground == (int) Math.round(natural) ? natural : ground;
    }

    double resolveWaterHead(double x, double z) {
        int blockX = blockCoordinate(x);
        int blockZ = blockCoordinate(z);
        long column = water.column(blockX, blockZ);
        if (column != EffectiveWater.NATURAL && EffectiveWater.head(column) != EffectiveWater.DRY) {
            return EffectiveWater.head(column);
        }
        return transitionFluidHeight(x, z, fluidHeight);
    }

    WaterRole resolveWaterRole(double x, double z) {
        return water.role(blockCoordinate(x), blockCoordinate(z));
    }

    private IrisBiome sampleNaturalTrueBiome(double x, double z) {
        IrisBiome mapped = imageMapRuntime.sampleBiome(x, z);
        return mapped == null
                ? fixBiomeType(naturalHeightStream.getDouble(x, z), selection.baseBiomes().get(x, z), selection.regions().get(x, z), x, z,
                transitionFluidHeight(x, z, fluidHeight))
                : mapped;
    }

    private IrisBiome sampleNaturalTrueBiome(double x, double y, double z) {
        IrisBiome mapped = imageMapRuntime.sampleBiome(x, z);
        return mapped == null
                ? fixBiomeType(naturalHeightStream.getDouble(x, y, z), selection.baseBiomes().get(x, z), selection.regions().get(x, z), x, z,
                transitionFluidHeight(x, z, fluidHeight))
                : mapped;
    }

    private double transitionFluidHeight(double x, double z, double nativeHead) {
        return transitionDisplacement == null ? nativeHead
                : transitionDisplacement.fluidHeight(blockCoordinate(x), blockCoordinate(z), nativeHead);
    }

    /** Whether the column's hydrology can be sampled without waiting for a plan (see Engine.answersFromNaturalTerrain). */
    public boolean isHydrologyPlanned(int x, int z) {
        return water.planned(x, z);
    }

    public boolean isPlatformMainThread() {
        return terrainEngine.getPlatformHooks().isMainThread();
    }

    public ProceduralStream<Double> getRawHeightStream() {
        return heightStream;
    }

    public TerrainTransformRuntime getTerrainTransform() {
        return transformStreams == null ? null : transformStreams.runtime();
    }

    public ProceduralStream<Double> getHeightStream() {
        return transformStreams == null ? heightStream : transformStreams.heightStream();
    }

    ProceduralStream<Double> getRawSlopeStream() {
        return terrainEngine.getDimension().getTerrainTransform() == null ? slopeStream : heightStream.slope(3);
    }

    public ProceduralStream<Integer> getRoundedHeighteightStream() {
        return transformStreams == null ? roundedHeighteightStream : transformStreams.roundedHeightStream();
    }

    public ProceduralStream<Double> getHeightFluidStream() {
        return transformStreams == null ? heightFluidStream : transformStreams.topStream();
    }

    public ProceduralStream<Double> getSlopeStream() {
        return transformStreams == null ? slopeStream : transformStreams.slopeStream();
    }

    public int transformedHeight(int x, int z, boolean ignoreFluid) {
        return transformStreams == null ? TerrainTransformStreams.UNTRANSFORMED : transformStreams.height(x, z, ignoreFluid);
    }

    public Terrain3DColumn transformedColumn(int x, int z) {
        return transformStreams == null ? null : transformStreams.column(x, z);
    }

    public int transformedFluidHeight(int x, int z) {
        return transformStreams == null ? TerrainTransformStreams.UNTRANSFORMED : transformStreams.fluidHeight(x, z);
    }

    private boolean readsReadyTerrainOnly() {
        if (!terrainEngine.getPlatformHooks().isMainThread()) {
            return false;
        }
        IrisContext context = IrisContext.get();
        if (context == null || context.getEngine() != terrainEngine) {
            return true;
        }
        ChunkContext chunk = context.getChunkContext();
        if (chunk != null) {
            return chunk.getComplex() != this || chunk.isNaturalTerrain();
        }
        if (context.getGenerationSessionId() == 0L || terrainEngine.getComplex() != this) {
            return true;
        }
        if (terrainEngine instanceof IrisEngine irisEngine && irisEngine.threadState.assembly() != null
                && irisEngine.threadState.assembly().mode == null) {
            return true;
        }
        return terrainEngine.getMode() == null;
    }

    boolean isNaturalTerrainContext() {
        IrisContext context = IrisContext.get();
        return context != null && context.getChunkContext() != null
                && context.getChunkContext().getComplex() == this
                && context.getChunkContext().isNaturalTerrain();
    }

    public boolean isHistoricalChunk(int chunkX, int chunkZ) {
        return transitionGenerationPlan != null
                && transitionGenerationPlan.boundary().isHistoricalChunk(chunkX, chunkZ);
    }

    public boolean allowsMantleWrite(int blockX, int blockZ) {
        return transitionGenerationPlan == null
                || !transitionGenerationPlan.isHistoricalBlock(blockX, blockZ);
    }

    public boolean allowsMantleChunkWrite(int chunkX, int chunkZ) {
        return transitionGenerationPlan == null
                || !transitionGenerationPlan.boundary().isHistoricalChunk(chunkX, chunkZ);
    }

    public boolean allowsNewDiscreteContentAt(int blockX, int blockZ) {
        return transitionGenerationPlan == null
                || transitionGenerationPlan.allowsNewDiscreteContentAt(blockX, blockZ);
    }

    public boolean allowsNewGenerationChunk(int chunkX, int chunkZ) {
        if (transitionGenerationPlan == null) {
            return true;
        }
        int minimumX = Math.multiplyExact(chunkX, 16);
        int minimumZ = Math.multiplyExact(chunkZ, 16);
        return transitionGenerationPlan.allowsNewFootprint(
                minimumX,
                minimumZ,
                Math.addExact(minimumX, 15),
                Math.addExact(minimumZ, 15));
    }

    public boolean allowsNewGenerationFootprint(
            int minimumX,
            int minimumZ,
            int maximumX,
            int maximumZ
    ) {
        if (transitionGenerationPlan == null) {
            return true;
        }
        if (!transitionGenerationPlan.allowsNewFootprint(minimumX, minimumZ, maximumX, maximumZ)) {
            return false;
        }
        GenerationHistoryRuntimeRouter router = terrainEngine instanceof IrisEngine irisEngine
                ? irisEngine.getGenerationHistoryRuntimeRouter().orElse(null) : null;
        return router == null || router.allowsObjectFootprint(transitionGenerationPlan,
                new ObjectContinuationBundle.Bounds(minimumX, minimumZ, maximumX, maximumZ));
    }

    public Optional<String> historicalPhysicalBiomeKeyAt(int blockX, int blockY, int blockZ) {
        return transitionGenerationPlan == null
                ? Optional.empty()
                : transitionGenerationPlan.historicalPhysicalBiomeKeyAt(blockX, blockY, blockZ);
    }

    private static int blockCoordinate(double coordinate) {
        if (!Double.isFinite(coordinate)) {
            throw new IllegalArgumentException("Generation coordinate must be finite");
        }
        return (int) Math.floor(coordinate);
    }

    /** The natural terrain height of a column, from the natural height stream only: never touches hydrology or its caches. */
    public int naturalTrueHeight(int x, int z) {
        return (int) Math.round(naturalHeight(x, z));
    }

    public double naturalHeight(int x, int z) {
        return naturalHeightStream.getDouble(x, z);
    }

    /** The terrain slope of a column from the natural height stream only: never touches hydrology or its caches. */
    public double naturalSlope(int x, int z) {
        return naturalSlopeStream.getDouble(x, z);
    }

    /** The surface biome a column would have without any river content, from natural streams only. */
    public IrisBiome naturalSurfaceBiome(int x, int z) {
        IrisBiome mapped = imageMapRuntime.sampleBiome(x, z);
        if (mapped != null) {
            return mapped;
        }
        double terrainHeight = naturalHeightStream.getDouble(x, z);
        return fixBiomeType(terrainHeight, selection.baseBiomes().get(x, z), selection.regions().get(x, z), (double) x, (double) z,
                transitionFluidHeight(x, z, fluidHeight));
    }

    public boolean hasWaterOrShore(int x, int z) {
        if (!hydrologyRuntime.enabled()) {
            return false;
        }
        return switch (resolveWaterRole(x, z)) {
            case CHANNEL, POND, MOUTH, CASCADE, WATERFALL, INLET, SHORE, POND_SHORE, DAM -> true;
            case NONE, BANK -> false;
        };
    }

    public ProceduralStream<IrisBiome> getBiomeStream(InferredType type) {
        return selection.picks(type);
    }

    public ProceduralStream<IrisRegion> getRegionStream() {
        return selection.regions();
    }

    public ProceduralStream<Double> getRegionStyleStream() {
        return selection.regionStyle();
    }

    public ProceduralStream<Double> getRegionIdentityStream() {
        return selection.regionIdentity();
    }

    public ProceduralStream<InferredType> getBridgeStream() {
        return selection.continents();
    }

    public ProceduralStream<IrisBiome> getCaveBiomeStream() {
        return selection.picks(InferredType.CAVE);
    }

    public ProceduralStream<IrisBiome> getLandBiomeStream() {
        return selection.picks(InferredType.LAND);
    }

    public ProceduralStream<IrisBiome> getSeaBiomeStream() {
        return selection.picks(InferredType.SEA);
    }

    public ProceduralStream<IrisBiome> getShoreBiomeStream() {
        return selection.picks(InferredType.SHORE);
    }

    public ProceduralStream<IrisBiome> getBaseBiomeStream() {
        return selection.baseBiomes();
    }

    public BiomeBuffetLayout getBiomeBuffet() {
        return focus.buffet();
    }

    public IrisBiome getFocusBiome() {
        return focus.biome();
    }

    public IrisRegion getFocusRegion() {
        return focus.region();
    }

    public ProceduralStream<Double> getOverlayStream() {
        return baseHeight.overlay();
    }

    public SharedCornerBounds getSharedCornerBounds() {
        return boundsGrid.allocatedSharedCorners();
    }

    public double sampleProceduralTerrainHeight(double worldX, double worldZ) {
        return baseHeight.procedural(worldX, worldZ);
    }

    private IrisBiome resolveHydrologySurfaceBiome(double terrainHeight, double x, double z) {
        IrisBiome shore = hydrologyShoreBiome(terrainHeight, x, z);
        if (shore != null) {
            return shore;
        }
        IrisBiome mapped = imageMapRuntime.sampleBiome(x, z);
        if (mapped != null) {
            return mapped;
        }
        IrisBiome base = selection.baseBiomes().get(x, z);
        if (base.getInferredType() == InferredType.LAND && inlandWater(x, z)) {
            return base;
        }
        return fixBiomeType(
                terrainHeight,
                base,
                selection.regions().get(x, z),
                x,
                z,
                transitionFluidHeight(x, z, fluidHeight)
        );
    }

    private boolean inlandWater(double x, double z) {
        int blockX = blockCoordinate(x);
        int blockZ = blockCoordinate(z);
        ChunkWaterRaster raster = water.rasterAt(blockX, blockZ);
        if (raster.empty()) {
            return false;
        }
        WaterRole role = raster.role(blockX & 15, blockZ & 15);
        return role.wet() && role != WaterRole.MOUTH && role != WaterRole.INLET && water.seamWeight(blockX, blockZ) != 0D;
    }

    private IrisBiome hydrologyShoreBiome(double terrainHeight, double x, double z) {
        int blockX = blockCoordinate(x);
        int blockZ = blockCoordinate(z);
        ChunkWaterRaster raster = water.rasterAt(blockX, blockZ);
        if (raster.empty()) {
            return null;
        }
        int distance = raster.shoreDistance(blockX & 15, blockZ & 15);
        if (distance == 0 || distance >= ChunkWaterRaster.MAX_SHORE_DISTANCE || terrainHeight < transitionFluidHeight(x, z, fluidHeight)
                || water.seamWeight(blockX, blockZ) == 0D) {
            return null;
        }
        if (!shoreBands) {
            return null;
        }
        IrisBiome shore = shoreBiomes.select(baseBiomeLineage(blockX, blockZ), selection.regions().get(x, z), blockX, blockZ, distance);
        return shore == null ? null : childSelector.implode(shore, x, z);
    }

    private IrisBiome fixBiomeType(double height, IrisBiome biome, IrisRegion region, double x, double z, double fluidHeight) {
        IrisBiome resolved = surfaceBiomeResolver.resolve(height, biome, region, x, z, fluidHeight);
        return resolved == biome ? biome : childSelector.implode(resolved, x, z);
    }

    private void prepareRegion(IrisRegion region, KList<IrisRegion> preparedRegions) {
        picking.preload(region);
        preparedRegions.add(region);
    }

    private Map<IrisBiome, GeneratorGroup[]> compileBuffetGeneratorGroups() {
        if (!focus.buffetActive()) {
            return Map.of();
        }
        Map<IrisBiome, GeneratorGroup[]> cells = new IdentityHashMap<>();
        for (BiomeBuffetLayout.Cell cell : focus.buffet().cells()) {
            Map<IrisInterpolator, Set<IrisGenerator>> groups = new HashMap<>();
            KList<IrisBiome> biomes = new KList<>(cell.region().getNaturalBiomes(this));
            biomes.add(cell.biome());
            for (IrisBiome biome : biomes) {
                for (IrisBiomeGeneratorLink link : biome.getGenerators()) {
                    IrisGenerator generator = link.getCachedGenerator(this);
                    groups.computeIfAbsent(generator.getInterpolator(), ignored -> new HashSet<>()).add(generator);
                }
            }
            cells.put(cell.biome(), GeneratorGroup.freeze(groups));
        }
        return cells;
    }

    private void registerGenerators(IrisBiome biome) {
        generatorBiomes.add(biome);
        biome.getGenerators().forEach(c -> registerGenerator(c.getCachedGenerator(this)));
    }

    private void registerGenerator(IrisGenerator cachedGenerator) {
        generators.computeIfAbsent(cachedGenerator.getInterpolator(), (k) -> new HashSet<>()).add(cachedGenerator);
    }

    private Collection<IrisBiome> baseCapableBiomes(KList<IrisRegion> regions) {
        Set<IrisBiome> reached = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<IrisBiome> pending = new ArrayDeque<>();
        for (IrisRegion region : regions) {
            pending.addAll(picking.load(region, InferredType.LAND));
            pending.addAll(picking.load(region, InferredType.SEA));
        }
        pending.addAll(imageMapRuntime.getMappedBiomes());
        while (!pending.isEmpty()) {
            IrisBiome biome = pending.poll();
            if (!reached.add(biome)) {
                continue;
            }
            for (IrisBiome child : biome.getRealChildren(this)) {
                if (child != null) {
                    pending.add(child);
                }
            }
        }
        return reached;
    }

    private List<IrisBiome> childLineage(IrisBiome biome, int x, int z) {
        IrisBiome[] rootFirst = new IrisBiome[IrisBiome.CHILD_HOPS + 1];
        IrisBiome current = selection.pickedBaseBiome(x, z);
        rootFirst[0] = current;
        int size = 1;
        for (int hop = 0; hop < IrisBiome.CHILD_HOPS && !current.getChildren().isEmpty(); hop++) {
            IrisBiome picked = childSelector.pickChild(current, x, z);
            if (picked == current) {
                break;
            }
            rootFirst[size++] = picked;
            current = picked;
        }
        if (current != biome) {
            throw new IllegalStateException("The child chain at " + x + "," + z + " ends at biome " + current.getLoadKey()
                    + ", but the base biome there is " + biome.getLoadKey());
        }
        IrisBiome[] leafFirst = new IrisBiome[size];
        for (int index = 0; index < size; index++) {
            leafFirst[index] = rootFirst[size - 1 - index];
        }
        return biomeLineages.chain(leafFirst);
    }

    /** Validates every biome's 3D terrain and answers whether any of them turns it on. */
    private static boolean validateTerrain3D(Iterable<IrisBiome> biomes) {
        boolean enabled = false;
        for (IrisBiome biome : biomes) {
            if (biome.getTerrain3D() != null) {
                biome.getTerrain3D().validate();
                enabled |= biome.getTerrain3D().isEnabled();
            }
        }
        return enabled;
    }

    static boolean hasFixedNaturalBiomeNoise(IrisDimension dimension, Iterable<IrisBiome> biomes) {
        if (!BiomeChildSelector.hasFixedNoise(dimension.getRegionStyle()) || !BiomeChildSelector.hasFixedNoise(dimension.getContinentalStyle())
                || !BiomeChildSelector.hasFixedNoise(dimension.getLandBiomeStyle()) || !BiomeChildSelector.hasFixedNoise(dimension.getSeaBiomeStyle())) {
            return false;
        }
        for (IrisBiome biome : biomes) {
            if (!biome.getChildren().isEmpty() && !BiomeChildSelector.hasFixedNoise(biome.getChildStyle())) {
                return false;
            }
        }
        return true;
    }

    private final class TerrainBiomeReads implements TerrainBiomes {
        @Override
        public ProceduralStream<IrisBiome> baseBiomes() {
            return selection.baseBiomes();
        }

        @Override
        public IrisRegion region(double x, double z) {
            return selection.contextRegionAt(x, z);
        }

        @Override
        public InferredType baseType(IrisRegion region, double x, double z) {
            return baseTypeIn(region, x, z);
        }

        @Override
        public IrisBiome pickedBiome(IrisRegion region, InferredType type, double x, double z) {
            return selection.picksIn(region, type).get(x, z);
        }

        @Override
        public IrisBiome implode(IrisBiome biome, double x, double z) {
            return childSelector.implode(biome, x, z);
        }

        @Override
        public IrisBiome focusedBiome(double x, double z) {
            return focus.biomeAt(x, z);
        }
    }

    private final class NaturalWaterGround implements EffectiveWaterField.NaturalGround {
        @Override
        public int trueHeight(int x, int z) {
            return naturalTrueHeight(x, z);
        }

        @Override
        public Terrain3DColumn column(int x, int z) {
            return naturalTerrainColumn(x, z);
        }

        @Override
        public double seaLevel(int x, int z) {
            return transitionFluidHeight(x, z, fluidHeight);
        }
    }

    private final class BoundsReach implements RegionBounds.Reach {
        @Override
        public List<IrisBiome> picks(IrisRegion region, InferredType type) {
            return picking.load(region, type);
        }

        @Override
        public Collection<IrisBiome> descendants(IrisBiome biome) {
            Set<IrisBiome> reached = Collections.newSetFromMap(new IdentityHashMap<>());
            ArrayDeque<IrisBiome> pending = new ArrayDeque<>();
            pending.add(biome);
            while (!pending.isEmpty()) {
                IrisBiome next = pending.poll();
                if (!reached.add(next)) {
                    continue;
                }
                for (IrisBiome child : next.getRealChildren(IrisComplex.this)) {
                    if (child != null) {
                        pending.add(child);
                    }
                }
            }
            return reached;
        }
    }

    /** The natural streams a transformed column falls back to, read from this complex when the column is sampled. */
    private final class NaturalTerrainUnderTransform implements TerrainTransformStreams.NaturalTerrain {
        @Override
        public boolean generatesNaturalTerrain() {
            return isNaturalTerrainContext();
        }

        @Override
        public boolean readsReadyTerrainOnly() {
            return IrisComplex.this.readsReadyTerrainOnly();
        }

        @Override
        public double height(double x, double z) {
            return heightStream.getDouble(x, z);
        }

        @Override
        public int roundedHeight(double x, double z) {
            return roundedHeighteightStream.get(x, z);
        }

        @Override
        public double top(double x, double z) {
            return heightFluidStream.getDouble(x, z);
        }

        @Override
        public double slope(double x, double z) {
            return slopeStream.getDouble(x, z);
        }
    }

    public void close() {
        if (transformStreams != null) {
            transformStreams.close();
        }
        hydrologyRuntime.close();
        if (terrain3D != null) {
            terrain3D.clear();
        }
        bakeCache.clear();
        if (transitionDisplacement != null) {
            transitionDisplacement.clear();
        }
    }
}
