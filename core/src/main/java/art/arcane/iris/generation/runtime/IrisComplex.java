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
import art.arcane.iris.generation.stream.RarityStream;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.subterrain.SubterrainRasterizer;


import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.studio.generation.BiomeBuffetLayout;
import art.arcane.iris.world.history.BoundaryColumnGeometry;
import art.arcane.iris.world.history.BoundaryGeometryInfluence;
import art.arcane.iris.world.history.GenerationBlend;
import art.arcane.iris.world.history.TransitionGenerationPlan;
import art.arcane.iris.world.history.TransitionDisplacementField;
import art.arcane.iris.world.history.TransitionGeometryBlender;
import art.arcane.iris.generation.decoration.HydrologyVegetation;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.FluidSeams;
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
import art.arcane.iris.generation.terrain.ContinentGenerator;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.terrain.transform.TerrainTransformRegistry;
import art.arcane.iris.generation.terrain.transform.TerrainTransformRuntime;
import art.arcane.iris.generation.terrain.transform.TerrainTransformer;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.RegionSelection;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.generation.terrain.Terrain3DRuntime;
import art.arcane.iris.spi.IrisPlatforms;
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
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;

@Data
@EqualsAndHashCode(exclude = {"data", "contextRegionStream", "boundsGrid", "baseHeight", "bakeCache", "regionSource", "baseBiomeSource", "caveSource", "rockSource", "fluidSource", "childSelector", "surfaceBiomeResolver", "inferredByType", "naturalHeightSource", "naturalTrueBiomeSource", "trueBiomeSource", "inferredBiomeStreams", "imageMapRuntime", "terrainEngine", "terrain3D", "hydrologyRuntime", "shoreBiomes", "waterVegetation", "effectiveChunks", "biomeLineages"})
@ToString(exclude = {"data", "contextRegionStream", "boundsGrid", "baseHeight", "bakeCache", "regionSource", "baseBiomeSource", "caveSource", "rockSource", "fluidSource", "childSelector", "surfaceBiomeResolver", "inferredByType", "naturalHeightSource", "naturalTrueBiomeSource", "trueBiomeSource", "inferredBiomeStreams", "imageMapRuntime", "terrainEngine", "terrain3D", "hydrologyRuntime", "shoreBiomes", "waterVegetation", "effectiveChunks", "biomeLineages"})
public final class IrisComplex implements DataProvider {
    private static final int STUDIO_NOISE_CACHE_SIZE = 32_768;
    private static final int TERRAIN_COLUMN_CACHE_SIZE = 524_288;
    private static final double SEAM_DAM_REACH = GenerationBlend.newEpochWeight(1D, TransitionDisplacementField.SEAM_BLEND_WIDTH);
    private static final int CONTAINMENT_DISTANCE = 2;
    private static final InferredType[] INFERRED_BIOME_PREPARATION_ORDER = {
            InferredType.LAND,
            InferredType.CAVE,
            InferredType.SEA,
            InferredType.SHORE
    };
    /**
     * The biome stream of a sea or shore list a region leaves empty. It answers null everywhere, which tells the
     * surface resolution to keep the column's own biome instead of converting it.
     */
    static final ProceduralStream<IrisBiome> NO_BIOMES = ProceduralStream.of((x, z) -> null,
            Interpolated.of(value -> 0D, value -> null));
    @Getter(AccessLevel.NONE)
    private final transient ThreadSlots<EffectiveWater.Chunks> effectiveChunks = new ThreadSlots<>(EffectiveWater.Chunks::new);
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient NoiseBoundsGrid boundsGrid;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient BaseTerrainHeight baseHeight;
    @Getter(AccessLevel.NONE)
    private final transient ChunkBakeCache bakeCache;
    @Getter(AccessLevel.NONE)
    private final transient Map<InferredType, ProceduralStream<IrisBiome>> inferredByType;
    @Getter(AccessLevel.NONE)
    private final transient ProceduralStream<IrisRegion> regionSource;
    @Getter(AccessLevel.NONE)
    private final transient ProceduralStream<IrisBiome> baseBiomeSource;
    @Getter(AccessLevel.NONE)
    private final transient ProceduralStream<IrisBiome> caveSource;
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
    @Getter(AccessLevel.NONE)
    private final transient Map<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> inferredBiomeStreams;
    private final TransitionGenerationPlan transitionGenerationPlan;
    @Getter(AccessLevel.NONE)
    private final transient boolean detached;
    private RNG rng;
    private double fluidHeight;
    private IrisData data;
    private final transient PackRuntime packRuntime;
    private Map<IrisInterpolator, Set<IrisGenerator>> generators;
    private ProceduralStream<IrisRegion> regionStream;
    private ProceduralStream<Double> regionStyleStream;
    private ProceduralStream<Double> regionIdentityStream;
    private ProceduralStream<InferredType> bridgeStream;
    @Getter(AccessLevel.NONE)
    private ProceduralStream<InferredType> baseTypeStream;
    private ProceduralStream<IrisBiome> landBiomeStream;
    private ProceduralStream<IrisBiome> caveBiomeStream;
    private ProceduralStream<IrisBiome> seaBiomeStream;
    private ProceduralStream<IrisBiome> shoreBiomeStream;
    private ProceduralStream<IrisBiome> baseBiomeStream;
    private ProceduralStream<IrisBiome> naturalTrueBiomeStream;
    private ProceduralStream<IrisBiome> trueBiomeStream;
    private ProceduralStream<Double> naturalHeightStream;
    private ProceduralStream<Double> baseTerrainHeightStream;
    @Getter(AccessLevel.NONE)
    private final transient Engine terrainEngine;
    @Setter(AccessLevel.NONE)
    private final transient TerrainTransformRuntime terrainTransform;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient ProceduralStream<Double> transformedHeightStream;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient ProceduralStream<Integer> transformedRoundedHeightStream;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient ProceduralStream<Double> transformedTopStream;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient ProceduralStream<Double> transformedSlopeStream;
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
    private final Map<String, ProceduralStream<NativeBlockState>> waterFluidStreams;
    private final IrisHydrologyMaterials pondMaterials;
    @Getter(AccessLevel.NONE)
    private final transient HydrologyVegetationSource waterVegetation;
    private final BiomeBuffetLayout biomeBuffet;
    private IrisBiome focusBiome;
    private IrisRegion focusRegion;
    @Getter(AccessLevel.NONE)
    private final transient ProceduralStream<IrisRegion> contextRegionStream;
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
                (x, z) -> regionStream.get(x, z).getLoadKey()),
                bounds -> transitionGenerationPlan == null || transitionGenerationPlan.allowsNewFootprint(
                        bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ()));
        this.detached = detached;
        this.transitionGenerationPlan = transitionGenerationPlan;
        int cacheSize = noiseCacheSize(engine, IrisSettings.get().getPerformance().getNoiseCacheSize(), detached);
        IrisBiome emptyBiome = new IrisBiome().setInferredType(InferredType.CAVE);
        this.rng = new RNG(engine.getSeedManager().getComplex());
        this.data = engine.getData();
        this.packRuntime = PackRuntime.of(engine, data);
        childSelector = new BiomeChildSelector(packRuntime, IrisBiome.childStyleSeed(rng, 123), this);
        imageMapRuntime = IrisImageMapRuntime.compile(engine);
        double height = engine.getMaxHeight();
        fluidHeight = engine.getDimension().getFluidHeight();
        generators = new HashMap<>();
        generatorBiomes = Collections.newSetFromMap(new IdentityHashMap<>());
        // A registrant the version-content gate excluded never enters a pool, focus included.
        biomeBuffet = engine.isStudio() && "bukkit".equals(IrisPlatforms.get().platformName())
                && engine.getDimension().getStudioMode().biomeSizeChunks() > 0
                ? new BiomeBuffetLayout(engine.getDimension(), engine) : null;
        boolean buffetActive = biomeBuffet != null && !biomeBuffet.cells().isEmpty();
        focusBiome = buffetActive ? null : compatUsable(engine.getFocus());
        focusRegion = buffetActive ? null : compatUsable(engine.getFocusRegion());
        Map<InferredType, ProceduralStream<IrisBiome>> inferredStreams = new EnumMap<>(InferredType.class);
        inferredByType = inferredStreams;
        KList<IrisRegion> preparedRegions = new KList<>();

        if (focusBiome != null) {
            focusBiome = focusBiome.withInferredType(InferredType.LAND);
            focusRegion = engine.getDimension().resolveFocusRegion(focusBiome, engine);
        }

        ProceduralStream<IrisBiome> focusedBiomes = buffetActive
                ? ProceduralStream.of((x, z) -> biomeBuffet.terrain(x, z).biome(),
                        Interpolated.of(value -> 0D, value -> biomeBuffet.cells().getFirst().biome()))
                : focusBiome == null ? null : ProceduralStream.of((x, z) -> focusBiome,
                        Interpolated.of(value -> 0D, value -> focusBiome));
        ProceduralStream<IrisRegion> focusedRegions = buffetActive
                ? ProceduralStream.of((x, z) -> biomeBuffet.terrain(x, z).region(),
                        Interpolated.of(value -> 0D, value -> biomeBuffet.cells().getFirst().region()))
                : focusRegion == null ? null : ProceduralStream.of((x, z) -> focusRegion,
                        Interpolated.of(value -> 0D, value -> focusRegion));

        //@builder
        if (buffetActive) {
            for (BiomeBuffetLayout.Cell cell : biomeBuffet.cells()) {
                prepareInferredBiomes(cell.region(), preparedRegions);
                cell.region().getNaturalBiomes(this).forEach(this::registerGenerators);
                registerGenerators(cell.biome());
            }
        } else if (focusRegion != null) {
            prepareInferredBiomes(focusRegion, preparedRegions);
            focusRegion.getNaturalBiomes(this).forEach(this::registerGenerators);
        } else {
            engine.getDimension().getRegions().forEach(regionKey -> {
                IrisRegion region = data.getRegionLoader().load(regionKey);
                if (region == null || region.isCompatExcluded()) {
                    return;
                }
                prepareInferredBiomes(region, preparedRegions);
                region.getNaturalBiomes(this).forEach(this::registerGenerators);
            });
            for (IrisRegion region : imageMapRuntime.getMappedRegions()) {
                prepareInferredBiomes(region, preparedRegions);
                region.getNaturalBiomes(this).forEach(this::registerGenerators);
            }
            imageMapRuntime.getMappedBiomes().forEach(this::registerGenerators);
        }
        boolean naturalBiomesFixed = hasFixedNaturalBiomeNoise(engine.getDimension(), generatorBiomes);
        inferredBiomeStreams = compileInferredBiomeStreams(
                preparedRegions,
                (region, inferredType) -> compileInferredBiomeStream(engine, region, inferredType, emptyBiome)
        );
        GeneratorGroup[] generatorGroups = focusBiome == null && !buffetActive
                ? GeneratorGroup.contributing(GeneratorGroup.freeze(generators), baseCapableBiomes(preparedRegions))
                : GeneratorGroup.freeze(generators);
        TerrainGenerators terrainGenerators = TerrainGenerators.freeze(generatorGroups, generatorBiomes, focusBiome);
        RegionBounds regionBounds = focusedBiomes == null && !imageMapRuntime.has(IrisImageMapApplication.BIOME)
                ? RegionBounds.compile(preparedRegions, terrainGenerators.groupCount(), new BoundsReach(), terrainGenerators::groupBounds)
                : null;
        Map<IrisBiome, GeneratorGroup[]> buffetGroups = compileBuffetGeneratorGroups();
        boundsGrid = new NoiseBoundsGrid(terrainGenerators, new TerrainBiomeReads(), regionBounds,
                engine.getDimension().getBiomeBoundsSamplingStep(), buffetActive);
        baseHeight = new BaseTerrainHeight(engine, packRuntime, rng, imageMapRuntime, boundsGrid, buffetGroups, naturalBiomesFixed);
        bakeCache = new ChunkBakeCache(new BakeSource(), detached ? ChunkBakeCache.MINIMUM_CAPACITY
                : ChunkBakeCache.capacityFor(Runtime.getRuntime().maxMemory()));
        rockSource = engine.getDimension().getRockPalette().getLayerGenerator(rng.nextParallelRNG(45), packRuntime).stream()
                .select(engine.getDimension().getRockPalette().getBlockData(data));
        rockStream = new BakedStream<>(bakeCache, BakePlane.ROCK, rockSource);
        fluidSource = engine.getDimension().getFluidPalette().getLayerGenerator(rng.nextParallelRNG(78), packRuntime).stream()
                .select(engine.getDimension().getFluidPalette().getBlockData(data));
        fluidStream = new BakedStream<>(bakeCache, BakePlane.FLUID, fluidSource);
        regionStyleStream = engine.getDimension().getRegionStyle().create(rng.nextParallelRNG(883), packRuntime).stream()
                .zoom(engine.getDimension().getRegionZoom());
        regionIdentityStream = regionStyleStream.fit(Integer.MIN_VALUE, Integer.MAX_VALUE);
        regionSource = focusedRegions != null ? focusedRegions
                : RegionSelection.select(new RegionSelection.Options(
                        engine.getDimension(), data, regionStyleStream, imageMapRuntime, null));
        regionStream = focusedRegions != null ? focusedRegions : new BakedStream<>(bakeCache, BakePlane.REGION, regionSource);
        contextRegionStream = GenerationStreams.contextInjecting(regionStream, engine, (c, x, z) -> c.getRegion().get(x, z));
        caveSource = contextRegionStream
                .convert((r) -> createInferredBiomeStream(r, InferredType.CAVE))
                .convertAware2D(ProceduralStream::get);
        caveBiomeStream = new BakedStream<>(bakeCache, BakePlane.CAVE_BIOME, caveSource);
        inferredStreams.put(InferredType.CAVE, caveBiomeStream);
        landBiomeStream = contextRegionStream
                .convert((r) -> createInferredBiomeStream(r, InferredType.LAND))
                .convertAware2D(ProceduralStream::get);
        inferredStreams.put(InferredType.LAND, landBiomeStream);
        seaBiomeStream = contextRegionStream
                .convert((r) -> createInferredBiomeStream(r, InferredType.SEA))
                .convertAware2D(ProceduralStream::get);
        inferredStreams.put(InferredType.SEA, seaBiomeStream);
        shoreBiomeStream = contextRegionStream
                .convert((r) -> createInferredBiomeStream(r, InferredType.SHORE))
                .convertAware2D(ProceduralStream::get);
        inferredStreams.put(InferredType.SHORE, shoreBiomeStream);
        bridgeStream = focusedBiomes != null ? focusedBiomes.convert(IrisBiome::getInferredType) :
                ContinentGenerator.create(engine.getDimension(), rng, packRuntime).stream()
                        .convert((v) -> v >= engine.getDimension().getLandChance() ? InferredType.SEA : InferredType.LAND);
        // A region without sea biomes picks its continental sea from its land biomes.
        baseTypeStream = focusedBiomes != null || !lacks(inferredBiomeStreams, InferredType.SEA) ? bridgeStream
                : ProceduralStream.of(
                        (x, z) -> baseType(inferredBiomeStreams, contextRegionStream.get(x, z), bridgeStream.get(x, z)),
                        (x, y, z) -> baseType(inferredBiomeStreams, contextRegionStream.get(x, z), bridgeStream.get(x, y, z)),
                        Interpolated.of(value -> 0D, value -> null));
        ProceduralStream<IrisBiome> proceduralBaseBiomeStream = focusedBiomes != null ? focusedBiomes
                : ProceduralStream.of(this::proceduralBaseBiome,
                        (x, y, z) -> childSelector.implode(inferredByType.get(baseTypeStream.get(x, y, z)).get(x, z), x, z),
                        Interpolated.of(value -> 0D, value -> null));
        baseBiomeSource = focusedBiomes != null || !imageMapRuntime.has(IrisImageMapApplication.BIOME)
                ? proceduralBaseBiomeStream : ProceduralStream.of((x, z) -> {
                    IrisBiome mapped = imageMapRuntime.sampleBiome(x, z);
                    return mapped == null ? proceduralBaseBiomeStream.get(x, z) : mapped;
                }, (x, y, z) -> {
                    IrisBiome mapped = imageMapRuntime.sampleBiome(x, z);
                    return mapped == null ? proceduralBaseBiomeStream.get(x, y, z) : mapped;
                }, proceduralBaseBiomeStream);
        baseBiomeStream = focusedBiomes != null ? focusedBiomes : new BakedStream<>(bakeCache, BakePlane.BASE_BIOME, baseBiomeSource);
        baseTerrainHeightStream = new BakedDoubleStream(bakeCache, BakePlane.BASE_HEIGHT,
                ProceduralStream.ofDouble(baseHeight::unblendedNaturalHeight));
        boolean terrain3DEnabled = false;
        for (IrisBiome biome : generatorBiomes) {
            if (biome.getTerrain3D() != null) {
                biome.getTerrain3D().validate();
                terrain3DEnabled |= biome.getTerrain3D().isEnabled();
            }
        }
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
        naturalTrueBiomeSource = focusedBiomes != null ? focusedBiomes
                : ProceduralStream.of(this::sampleNaturalTrueBiome, this::sampleNaturalTrueBiome,
                Interpolated.of(value -> 0D, value -> null));
        naturalTrueBiomeStream = new BakedStream<>(bakeCache, BakePlane.NATURAL_TRUE_BIOME, naturalTrueBiomeSource);
        shoreBiomes = new HydrologyShoreBiomes(engine.getDimension(), data, engine.getSeedManager().getBodies());
        biomeLineages = BiomeLineages.compile(focusedBiomes == null ? baseCapableBiomes(preparedRegions) : List.of(), this);
        hydrologyRuntime = HydrologyRuntime.create(engine, this);
        waterFluidStreams = hydrologyRuntime.enabled() ? createWaterFluidStreams(hydrologyRuntime.settings().fluids(), hydrologyRuntime.settings().seams().values()) : Map.of();
        pondMaterials = hydrologyRuntime.enabled() ? hydrologyRuntime.settings().ponds().materials() : null;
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
        surfaceBiomeResolver = new SurfaceBiomeResolver(landBiomeStream, seaBiomeStream, shoreBiomeStream, shoreSlopeStream);
        trueBiomeSource = focusedBiomes != null ? focusedBiomes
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
        TerrainTransformer transformer = engine.getDimension().getTerrainTransform() == null ? null
                : TerrainTransformRegistry.discover().resolve(engine.getDimension().getTerrainTransform());
        terrainTransform = transformer == null ? null
                : new TerrainTransformRuntime(new TerrainTransformRuntime.Options(engine, this), transformer);
        transformedHeightStream = transformer == null ? null : ProceduralStream.ofDouble((x, z) -> {
            int transformed = transformedHeight((int) Math.floor(x), (int) Math.floor(z), true);
            return transformed == Integer.MIN_VALUE ? heightStream.getDouble(x, z) : transformed;
        });
        transformedRoundedHeightStream = transformer == null ? null : ProceduralStream.ofDouble((x, z) -> {
            int transformed = transformedHeight((int) Math.floor(x), (int) Math.floor(z), true);
            return transformed == Integer.MIN_VALUE ? roundedHeighteightStream.get(x, z) : transformed;
        }).round();
        transformedTopStream = transformer == null ? null : ProceduralStream.ofDouble((x, z) -> {
            int transformed = transformedHeight((int) Math.floor(x), (int) Math.floor(z), false);
            return transformed == Integer.MIN_VALUE ? heightFluidStream.getDouble(x, z) : transformed;
        });
        ProceduralStream<Double> effectiveSlope = transformer == null ? null : transformedHeightStream.slope(3);
        transformedSlopeStream = transformer == null ? null : ProceduralStream.ofDouble((x, z) ->
                isNaturalTerrainContext() ? slopeStream.getDouble(x, z) : effectiveSlope.getDouble(x, z));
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

    private IrisBiome focusedBiomeAt(double x, double z) {
        BiomeBuffetLayout.Cell cell = biomeBuffet == null ? null : biomeBuffet.terrain(x, z);
        return cell == null ? focusBiome : cell.biome();
    }

    private IrisBiome sampleTerrain3DBiome(int x, int z) {
        IrisBiome focused = focusedBiomeAt(x, z);
        if (focused != null) {
            return focused;
        }
        IrisBiome mapped = imageMapRuntime.sampleBiome(x, z);
        return mapped == null
                ? fixBiomeType(baseTerrainHeightStream.getDouble(x, z), baseBiomeStream.get(x, z),
                        regionStream.get(x, z), (double) x, (double) z, fluidHeight)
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
        EffectiveWater.Chunk chunk = effectiveChunk(x >> 4, z >> 4);
        if (chunk != null) {
            return chunk.owned(x & 15, z & 15);
        }
        ChunkWaterRaster raster = hydrologyRasterAt(x, z);
        if (raster.empty()) {
            return false;
        }
        double weight = seamWeight(x, z);
        if (weight == 0D) {
            return false;
        }
        return raster.shoreDistance(x & 15, z & 15) <= CONTAINMENT_DISTANCE || owns(raster, x, z, effectiveColumn(raster, x, z, weight));
    }

    private boolean owns(ChunkWaterRaster raster, int x, int z, long column) {
        return raster.shoreDistance(x & 15, z & 15) <= CONTAINMENT_DISTANCE || EffectiveWater.head(column) != EffectiveWater.DRY
                || EffectiveWater.ground(column) != naturalTrueHeight(x, z);
    }

    private static WaterRole effectiveRole(ChunkWaterRaster raster, int x, int z, long column) {
        boolean rasterWet = raster.waterHead(x & 15, z & 15) != EffectiveWater.DRY;
        return rasterWet && EffectiveWater.head(column) == EffectiveWater.DRY ? WaterRole.NONE : raster.role(x & 15, z & 15);
    }

    public void prepareGenerationWater(int chunkX, int chunkZ) {
        if (!hydrologyRuntime.enabled()) {
            return;
        }
        ChunkWaterRaster[] around = new ChunkWaterRaster[9];
        for (int slot = 0; slot < around.length; slot++) {
            int rasterX = chunkX + slot % 3 - 1;
            int rasterZ = chunkZ + slot / 3 - 1;
            around[slot] = hydrologyRuntime.raster(rasterX, rasterZ);
            if (around[slot].provisional()) {
                throw new IllegalStateException("Chunk " + chunkX + "," + chunkZ + " cannot be generated: the water raster of chunk "
                        + rasterX + "," + rasterZ + " is not planned on this thread. Hydrology generates only off the server thread.");
            }
        }
        effectiveChunks.get().put(chunkX, chunkZ, buildEffectiveChunk(chunkX, chunkZ, around));
    }

    private EffectiveWater.Chunk effectiveChunk(int chunkX, int chunkZ) {
        HydrologyRuntime runtime = hydrologyRuntime;
        if (!runtime.enabled()) {
            return EffectiveWater.Chunk.EMPTY;
        }
        EffectiveWater.Chunks known = effectiveChunks.get();
        EffectiveWater.Chunk chunk = known.get(chunkX, chunkZ);
        if (chunk != null) {
            return chunk;
        }
        ChunkWaterRaster[] around = new ChunkWaterRaster[9];
        around[4] = runtime.raster(chunkX, chunkZ);
        if (around[4].provisional()) {
            ProvisionalSampling.mark();
            return EffectiveWater.Chunk.EMPTY;
        }
        if (!around[4].empty()) {
            for (int slot = 0; slot < around.length; slot++) {
                if (slot == 4) {
                    continue;
                }
                around[slot] = runtime.raster(chunkX + slot % 3 - 1, chunkZ + slot / 3 - 1);
                if (around[slot].provisional()) {
                    ProvisionalSampling.mark();
                    return null;
                }
            }
        }
        chunk = buildEffectiveChunk(chunkX, chunkZ, around);
        known.put(chunkX, chunkZ, chunk);
        return chunk;
    }

    private EffectiveWater.Chunk buildEffectiveChunk(int chunkX, int chunkZ, ChunkWaterRaster[] around) {
        ChunkWaterRaster own = around[4];
        if (own.empty()) {
            return EffectiveWater.Chunk.EMPTY;
        }
        long[] columns = new long[256];
        EffectiveWater.settleGrid(chunkX << 4, chunkZ << 4, 16, 16, rasterColumns(chunkX, chunkZ, around), columns);
        WaterRole[] roles = new WaterRole[256];
        boolean[] owned = new boolean[256];
        for (int index = 0; index < columns.length; index++) {
            int x = (chunkX << 4) + (index & 15);
            int z = (chunkZ << 4) + (index >> 4);
            if (seamWeight(x, z) == 0D) {
                columns[index] = EffectiveWater.NATURAL;
                roles[index] = WaterRole.NONE;
                continue;
            }
            roles[index] = effectiveRole(own, x, z, columns[index]);
            owned[index] = owns(own, x, z, columns[index]);
        }
        return new EffectiveWater.Chunk(columns, roles, owned, own, sealedFluids(chunkX, chunkZ, around));
    }

    private String[] sealedFluids(int chunkX, int chunkZ, ChunkWaterRaster[] around) {
        HydrologySettings settings = hydrologyRuntime.settings();
        if (settings.seams().isEmpty()) {
            return null;
        }
        return FluidSeams.seal(settings.seams(), settings.seed(), chunkX, chunkZ, new FluidSeams.Columns() {
            @Override
            public String fluid(int x, int z) {
                ChunkWaterRaster raster = around[aroundSlot(chunkX, chunkZ, x, z)];
                if (raster.empty() || seamWeight(x, z) == 0D || !raster.role(x & 15, z & 15).wet()) {
                    return null;
                }
                return raster.fluid(x & 15, z & 15);
            }

            @Override
            public boolean sea(int x, int z) {
                ChunkWaterRaster raster = around[aroundSlot(chunkX, chunkZ, x, z)];
                int ground = raster.empty() || seamWeight(x, z) == 0D ? naturalTrueHeight(x, z) : raster.terrainHeight(x & 15, z & 15);
                return ground < transitionFluidHeight(x, z, fluidHeight);
            }
        });
    }

    private long waterColumn(int blockX, int blockZ) {
        EffectiveWater.Chunk chunk = effectiveChunk(blockX >> 4, blockZ >> 4);
        if (chunk != null) {
            return chunk.column(blockX & 15, blockZ & 15);
        }
        ChunkWaterRaster raster = hydrologyRasterAt(blockX, blockZ);
        if (raster.empty()) {
            return EffectiveWater.NATURAL;
        }
        double weight = seamWeight(blockX, blockZ);
        return weight == 0D ? EffectiveWater.NATURAL : effectiveColumn(raster, blockX, blockZ, weight);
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

    private IrisBiome proceduralBaseBiome(double x, double z) {
        return childSelector.implode(inferredByType.get(baseTypeStream.get(x, z)).get(x, z), x, z);
    }

    private final class BakeSource implements PlaneSource {
        @Override
        public void fill(BakePlane plane, int chunkX, int chunkZ, long[] missing, Object values) {
            switch (plane) {
                case REGION -> objectPlane(regionSource, chunkX, chunkZ, missing, (Object[]) values);
                case BASE_BIOME -> objectPlane(baseBiomeSource, chunkX, chunkZ, missing, (Object[]) values);
                case BASE_HEIGHT -> baseHeight.bakeChunk(chunkX, chunkZ, missing, (double[]) values);
                case NATURAL_HEIGHT -> naturalPlane(chunkX, chunkZ, missing, (double[]) values);
                case NATURAL_TRUE_BIOME -> objectPlane(naturalTrueBiomeSource, chunkX, chunkZ, missing, (Object[]) values);
                case HEIGHT -> heightPlane(chunkX, chunkZ, missing, (double[]) values);
                case TRUE_BIOME -> objectPlane(trueBiomeSource, chunkX, chunkZ, missing, (Object[]) values);
                case ROCK -> objectPlane(rockSource, chunkX, chunkZ, missing, (Object[]) values);
                case FLUID -> objectPlane(fluidSource, chunkX, chunkZ, missing, (Object[]) values);
                case CAVE_BIOME -> objectPlane(caveSource, chunkX, chunkZ, missing, (Object[]) values);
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

    private ProceduralStream<IrisBiome> createInferredBiomeStream(
            IrisRegion region,
            InferredType inferredType
    ) {
        return preparedInferredBiomeStream(inferredBiomeStreams, region, inferredType);
    }

    private ProceduralStream<IrisBiome> compileInferredBiomeStream(
            Engine engine,
            IrisRegion region,
            InferredType inferredType,
            IrisBiome emptyBiome
    ) {
        ProceduralStream<Double> noise = biomePickNoiseStream(engine.getDimension(), region, inferredType);
        KList<IrisBiome> biomes = loadInferredBiomes(biomeKeys(region, inferredType), inferredType);
        return switch (inferredType) {
            case CAVE -> new RarityStream<>(noise, biomes).onNull(emptyBiome);
            case LAND -> new RarityStream<>(noise, requireLandBiomes(region, biomes));
            case SEA, SHORE -> biomes.isEmpty() ? NO_BIOMES : new RarityStream<>(noise, biomes);
        };
    }

    /**
     * Every region needs a land biome: the surface falls back to land wherever it leaves sea or shore, and a region
     * without sea biomes picks its continental sea from land too.
     */
    static KList<IrisBiome> requireLandBiomes(IrisRegion region, KList<IrisBiome> landBiomes) {
        if (!landBiomes.isEmpty()) {
            return landBiomes;
        }
        String regionKey = region.getLoadKey() == null || region.getLoadKey().isBlank() ? "<unkeyed>" : region.getLoadKey();
        throw new IllegalStateException(region.getLandBiomes().isEmpty()
                ? "Region '" + regionKey + "' has no landBiomes; every region needs at least one land biome."
                : "Region '" + regionKey + "' has no landBiomes this Minecraft version can generate; every listed land biome is excluded.");
    }

    /** Whether any prepared region left the given biome list empty. */
    static boolean lacks(Map<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> streams, InferredType inferredType) {
        for (Map<InferredType, ProceduralStream<IrisBiome>> regionStreams : streams.values()) {
            if (regionStreams.get(inferredType) == NO_BIOMES) {
                return true;
            }
        }
        return false;
    }

    /** The biome list a spot's base biome comes from: the continent's choice, or land where the region has no sea. */
    static InferredType baseType(
            Map<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> streams,
            IrisRegion region,
            InferredType continent
    ) {
        return continent == InferredType.SEA && preparedInferredBiomeStream(streams, region, InferredType.SEA) == NO_BIOMES
                ? InferredType.LAND
                : continent;
    }

    /** The biome list the given region picks this spot's base biome from. */
    public InferredType baseTypeIn(IrisRegion region, double x, double z) {
        return baseTypeStream == bridgeStream ? bridgeStream.get(x, z) : baseType(inferredBiomeStreams, region, bridgeStream.get(x, z));
    }

    private ProceduralStream<Double> biomePickNoiseStream(IrisDimension dimension, IrisRegion region, InferredType inferredType) {
        return switch (inferredType) {
            case CAVE -> dimension.getCaveBiomeStyle()
                    .create(rng.nextParallelRNG(InferredType.CAVE.ordinal()), packRuntime).stream()
                    .zoom(dimension.getBiomeZoom())
                    .zoom(region.getCaveBiomeZoom());
            case LAND -> dimension.getLandBiomeStyle()
                    .create(rng.nextParallelRNG(InferredType.LAND.ordinal()), packRuntime).stream()
                    .zoom(dimension.getBiomeZoom())
                    .zoom(dimension.getLandZoom())
                    .zoom(region.getLandBiomeZoom());
            case SEA -> dimension.getSeaBiomeStyle()
                    .create(rng.nextParallelRNG(InferredType.SEA.ordinal()), packRuntime).stream()
                    .zoom(dimension.getBiomeZoom())
                    .zoom(dimension.getSeaZoom())
                    .zoom(region.getSeaBiomeZoom());
            case SHORE -> dimension.getShoreBiomeStyle()
                    .create(rng.nextParallelRNG(InferredType.SHORE.ordinal()), packRuntime).stream()
                    .zoom(dimension.getBiomeZoom())
                    .zoom(region.getShoreBiomeZoom());
        };
    }

    private static KList<String> biomeKeys(IrisRegion region, InferredType inferredType) {
        return switch (inferredType) {
            case CAVE -> region.getCaveBiomes();
            case LAND -> region.getLandBiomes();
            case SEA -> region.getSeaBiomes();
            case SHORE -> region.getShoreBiomes();
        };
    }

    /**
     * The noise that picks one of the region's biomes of this type, before rarity splits it. Image maps and the
     * studio biome buffet bypass it.
     */
    public ProceduralStream<Double> biomePickNoiseStream(IrisRegion region, InferredType inferredType) {
        return biomePickNoiseStream(terrainEngine.getDimension(), region, inferredType);
    }

    public double biomePickNoise(IrisRegion region, InferredType inferredType, double x, double z) {
        return biomePickNoiseStream(region, inferredType).getDouble(x, z);
    }

    /**
     * The region's biomes of this type in the order their rarities split the picking noise.
     */
    public KList<IrisBiome> noisePickedBiomes(IrisRegion region, InferredType inferredType) {
        return loadInferredBiomes(biomeKeys(region, inferredType), inferredType);
    }

    /**
     * The biome the noise picks from the region's biomes of this type, before child biomes or the coast replace it.
     */
    public IrisBiome biomePickedByNoise(IrisRegion region, InferredType inferredType, double x, double z) {
        return createInferredBiomeStream(region, inferredType).get(x, z);
    }

    /**
     * The dimension's regions in the order their rarities split the region noise.
     */
    public KList<IrisRegion> noisePickedRegions() {
        KList<IrisRegion> regions = new KList<>();
        for (IrisRegion region : data.getRegionLoader().loadAll(terrainEngine.getDimension().getRegions())) {
            if (!region.isCompatExcluded()) {
                regions.add(region);
            }
        }
        return regions;
    }

    /**
     * The base biome a spot gets in the given region, before the terrain height can move it to another biome list,
     * and the list it was picked from.
     */
    public BiomePick basePickIn(IrisRegion region, double x, double z) {
        if (focusBiome != null) {
            return new BiomePick(focusBiome, focusBiome.getInferredType());
        }
        InferredType type = baseTypeIn(region, x, z);
        return new BiomePick(childSelector.implode(createInferredBiomeStream(region, type).get(x, z), x, z), type);
    }

    /**
     * The surface biome a spot would get if it belonged to the given region, and the biome list it came from, for
     * previewing one region across the map.
     */
    public BiomePick surfacePickAsIfIn(IrisRegion region, double x, double z) {
        BiomePick base = basePickIn(region, x, z);
        if (focusBiome != null) {
            return base;
        }
        SurfaceBiomeResolver regionSurface = new SurfaceBiomeResolver(
                createInferredBiomeStream(region, InferredType.LAND),
                createInferredBiomeStream(region, InferredType.SEA),
                createInferredBiomeStream(region, InferredType.SHORE),
                shoreSlopeStream);
        IrisBiome surface = regionSurface.resolve(heightStream.getDouble(x, z), base.biome(), region, x, z, fluidHeight);
        return surface == base.biome() ? base : new BiomePick(childSelector.implode(surface, x, z), surface.getInferredType());
    }

    public IrisBiome surfaceBiomeAsIfIn(IrisRegion region, double x, double z) {
        return surfacePickAsIfIn(region, x, z).biome();
    }

    public record BiomePick(IrisBiome biome, InferredType type) {
    }

    private Map<String, ProceduralStream<NativeBlockState>> createWaterFluidStreams(Map<String, IrisMaterialPalette> fluids,
                                                                                   Collection<String> seams) {
        Map<String, ProceduralStream<NativeBlockState>> streams = new HashMap<>();
        int index = 0;
        for (Map.Entry<String, IrisMaterialPalette> fluid : fluids.entrySet()) {
            streams.put(fluid.getKey(), configuredFluidStream(fluid.getValue(), rng.nextParallelRNG(10900 + index),
                    "hydrology fluid " + fluid.getKey(), seams.contains(fluid.getKey())));
            index++;
        }
        return Map.copyOf(streams);
    }

    private ProceduralStream<NativeBlockState> configuredFluidStream(
            IrisMaterialPalette palette,
            RNG fluidRng,
            String configurationName,
            boolean allowSolids
    ) {
        Objects.requireNonNull(palette, configurationName + " fluidPalette must be configured");
        KList<NativeBlockState> blocks = palette.getBlockData(data);
        if (blocks.isEmpty()) {
            throw new IllegalArgumentException(
                    configurationName + " fluidPalette must resolve at least one fluid block");
        }
        for (NativeBlockState block : blocks) {
            if (block == null || !allowSolids && !block.isFluid()) {
                throw new IllegalArgumentException(
                        configurationName + " fluidPalette may contain only fluid blocks");
            }
        }
        return palette.getLayerGenerator(fluidRng, packRuntime).stream().select(blocks);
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
        NativeBlockState fluid = IrisPlatforms.get().registries().blockOrNull(historical);
        if (fluid == null || !fluid.isFluid()) {
            throw new IllegalStateException("Historical surface fluid is unavailable: " + historical);
        }
        return fluid;
    }

    public NativeBlockState resolveWaterFluid(int x, int z) {
        EffectiveWater.Chunk chunk = effectiveChunk(x >> 4, z >> 4);
        String profile = chunk != null && chunk.raster() != null ? chunk.fluid(x & 15, z & 15) : hydrologyRasterAt(x, z).fluid(x & 15, z & 15);
        if (profile == null) {
            throw new IllegalStateException("Column " + x + "," + z + " has no water fluid in its hydrology raster");
        }
        return resolveWaterFluid(profile, x, z);
    }

    public NativeBlockState resolveWaterFluid(String profile, int x, int z) {
        if (HydrologyCaveCell.SEA_FLUID.equals(profile)) {
            return resolveSeaFluid(x, z);
        }
        ProceduralStream<NativeBlockState> stream = waterFluidStreams.get(profile);
        if (stream == null) {
            throw new IllegalArgumentException("Unknown hydrology fluid profile: " + profile);
        }
        return stream.get(x, z);
    }

    public NativeBlockState resolveCaveCellFluid(String profile, int x, int z) {
        if (HydrologyCaveCell.SEA_FLUID.equals(profile)) {
            return resolveSeaFluid(x, z);
        }
        ProceduralStream<NativeBlockState> stream = waterFluidStreams.get(profile);
        if (stream != null) {
            return stream.get(x, z);
        }
        IrisLogging.warnOnce("hydrology-cave-cell-fluid:" + profile,
                "Cave water with the unknown fluid profile '%s' uses the dimension fluid instead.", profile);
        return fluidStream.get(x, z);
    }

    public void effectiveWaterHeads(int chunkX, int chunkZ, ChunkWaterRaster[] around, int[] heads) {
        int size = 18;
        long[] settled = new long[size * size];
        EffectiveWater.settleGrid((chunkX << 4) - 1, (chunkZ << 4) - 1, size, size, rasterColumns(chunkX, chunkZ, around), settled);
        for (int index = 0; index < settled.length; index++) {
            heads[index] = EffectiveWater.head(settled[index]);
        }
    }

    private EffectiveWater.Columns rasterColumns(int chunkX, int chunkZ, ChunkWaterRaster[] around) {
        return new EffectiveWater.Columns() {
            @Override
            public long pre(int x, int z) {
                ChunkWaterRaster raster = around[aroundSlot(chunkX, chunkZ, x, z)];
                if (raster == null || raster.empty()) {
                    return EffectiveWater.column(0, EffectiveWater.DRY);
                }
                double weight = seamWeight(x, z);
                return weight == 0D ? EffectiveWater.column(0, EffectiveWater.DRY) : preColumn(raster, x, z, weight);
            }

            @Override
            public boolean rasterWet(int x, int z) {
                ChunkWaterRaster raster = around[aroundSlot(chunkX, chunkZ, x, z)];
                return raster != null && raster.waterHead(x & 15, z & 15) != EffectiveWater.DRY && seamWeight(x, z) != 0D;
            }
        };
    }

    private static int aroundSlot(int chunkX, int chunkZ, int x, int z) {
        return ((z >> 4) - chunkZ + 1) * 3 + (x >> 4) - chunkX + 1;
    }

    public IrisHydrologyMaterials resolveWaterMaterials(int x, int z) {
        if (resolveWaterRole(x, z) == WaterRole.NONE) {
            return null;
        }
        HydrologyTier tier = chunkRasterAt(x, z).tier(x & 15, z & 15);
        return tier == null ? pondMaterials : tier.materials();
    }

    public HydrologyVegetation.Decorators resolveWaterDecorators(int x, int z) {
        if (!waterVegetation.planted()) {
            return HydrologyVegetation.Decorators.EMPTY;
        }
        HydrologyTier tier = chunkRasterAt(x, z).tier(x & 15, z & 15);
        return waterVegetation.decorators(tier, baseBiomeLineage(x, z), regionStream.get(x, z));
    }

    public List<IrisBiome> baseBiomeLineage(int x, int z) {
        IrisBiome biome = baseBiomeStream.get(x, z);
        if (!biomeLineages.inherits(biome)
                || imageMapRuntime.has(IrisImageMapApplication.BIOME) && imageMapRuntime.sampleBiome(x, z) != null) {
            return biomeLineages.root(biome);
        }
        return childLineage(biome, x, z);
    }

    private ChunkWaterRaster chunkRasterAt(int blockX, int blockZ) {
        EffectiveWater.Chunk chunk = effectiveChunk(blockX >> 4, blockZ >> 4);
        return chunk != null && chunk.raster() != null ? chunk.raster() : hydrologyRasterAt(blockX, blockZ);
    }

    double resolveHydrologyTerrainHeight(double x, double z) {
        long column = waterColumn(blockCoordinate(x), blockCoordinate(z));
        double natural = naturalHeightStream.getDouble(x, z);
        if (column == EffectiveWater.NATURAL) {
            return natural;
        }
        int ground = EffectiveWater.ground(column);
        return ground == (int) Math.round(natural) ? natural : ground;
    }

    private ChunkWaterRaster hydrologyRasterAt(int blockX, int blockZ) {
        ChunkWaterRaster raster = hydrologyRuntime.rasterAt(blockX, blockZ);
        if (raster.provisional()) {
            ProvisionalSampling.mark();
        }
        return raster;
    }

    private double seamWeight(int blockX, int blockZ) {
        return transitionDisplacement == null ? 1D : transitionDisplacement.seamWeight(blockX, blockZ);
    }

    private int seamGround(ChunkWaterRaster raster, int blockX, int blockZ, double weight) {
        int terrain = raster.terrainHeight(blockX & 15, blockZ & 15);
        if (weight == 1D) {
            return terrain;
        }
        int naturalHeight = naturalTrueHeight(blockX, blockZ);
        return terrain >= naturalHeight ? terrain : GenerationBlend.interpolateHeight(naturalHeight, terrain, weight);
    }

    private long effectiveColumn(ChunkWaterRaster raster, int blockX, int blockZ, double weight) {
        long column = preColumn(raster, blockX, blockZ, weight);
        if (raster.waterHead(blockX & 15, blockZ & 15) == EffectiveWater.DRY) {
            return column;
        }
        return EffectiveWater.settle(column, neighbourColumn(blockX + 1, blockZ), neighbourColumn(blockX - 1, blockZ),
                neighbourColumn(blockX, blockZ + 1), neighbourColumn(blockX, blockZ - 1));
    }

    private long neighbourColumn(int blockX, int blockZ) {
        ChunkWaterRaster raster = hydrologyRasterAt(blockX, blockZ);
        if (raster.empty() || raster.waterHead(blockX & 15, blockZ & 15) == EffectiveWater.DRY) {
            return EffectiveWater.column(0, EffectiveWater.DRY);
        }
        double weight = seamWeight(blockX, blockZ);
        return weight == 0D ? EffectiveWater.column(0, EffectiveWater.DRY) : preColumn(raster, blockX, blockZ, weight);
    }

    private long preColumn(ChunkWaterRaster raster, int blockX, int blockZ, double weight) {
        int ground = seamGround(raster, blockX, blockZ, weight);
        int head = raster.waterHead(blockX & 15, blockZ & 15);
        if (head == EffectiveWater.DRY || ground >= head) {
            return EffectiveWater.column(ground, EffectiveWater.DRY);
        }
        return weight <= SEAM_DAM_REACH && seamDammed(blockX, blockZ, ground, head) ? EffectiveWater.column(head + 1, EffectiveWater.DRY)
                : EffectiveWater.column(ground, head);
    }

    private boolean seamDammed(int blockX, int blockZ, int ground, int head) {
        return damNeighbour(blockX + 1, blockZ, ground, head) || damNeighbour(blockX - 1, blockZ, ground, head)
                || damNeighbour(blockX, blockZ + 1, ground, head) || damNeighbour(blockX, blockZ - 1, ground, head);
    }

    private boolean damNeighbour(int blockX, int blockZ, int ground, int head) {
        if (seamWeight(blockX, blockZ) != 0D) {
            return false;
        }
        BoundaryGeometryInfluence influence = transitionGenerationPlan == null
                ? BoundaryGeometryInfluence.none() : transitionGenerationPlan.geometryAt(blockX, blockZ);
        if (influence.newTerrainWeight() == 1D || influence.contributions().isEmpty()) {
            return naturalTrueHeight(blockX, blockZ) < head;
        }
        BoundaryColumnGeometry layout = influence.contributions().get(0).geometry();
        return TransitionGeometryBlender.anyBlendedVoxel(influence, paintedNaturalColumn(blockX, blockZ, layout.minimumY(), layout.height()),
                ground + 1, head, (y, voxel) -> voxel.phase() != BoundaryColumnGeometry.Phase.SOLID || savedProtected(influence, y));
    }

    private static boolean savedProtected(BoundaryGeometryInfluence influence, int y) {
        for (BoundaryGeometryInfluence.Contribution contribution : influence.contributions()) {
            BoundaryColumnGeometry saved = contribution.geometry();
            if (saved.voxelAt(saved.minimumY() + y).protectedContent()) {
                return true;
            }
        }
        return false;
    }

    private BoundaryColumnGeometry paintedNaturalColumn(int blockX, int blockZ, int minimumY, int height) {
        int ground = naturalTrueHeight(blockX, blockZ);
        int fluid = Math.max(ground, (int) Math.round(transitionFluidHeight(blockX, blockZ, fluidHeight)));
        Terrain3DColumn column = naturalTerrainColumn(blockX, blockZ);
        PaintedColumnRuns runs = PaintedColumnRuns.start(height);
        for (int y = 0; y < height; y++) {
            runs.add(y > ground ? y <= fluid ? PaintedColumnRuns.FLUID : PaintedColumnRuns.AIR
                    : column == null || column.isSolid(y) ? PaintedColumnRuns.GROUND : PaintedColumnRuns.AIR);
        }
        return runs.build(minimumY);
    }

    double resolveWaterHead(double x, double z) {
        int blockX = blockCoordinate(x);
        int blockZ = blockCoordinate(z);
        long column = waterColumn(blockX, blockZ);
        if (column != EffectiveWater.NATURAL && EffectiveWater.head(column) != EffectiveWater.DRY) {
            return EffectiveWater.head(column);
        }
        return transitionFluidHeight(x, z, fluidHeight);
    }

    WaterRole resolveWaterRole(double x, double z) {
        int blockX = blockCoordinate(x);
        int blockZ = blockCoordinate(z);
        EffectiveWater.Chunk chunk = effectiveChunk(blockX >> 4, blockZ >> 4);
        if (chunk != null) {
            return chunk.role(blockX & 15, blockZ & 15);
        }
        ChunkWaterRaster raster = hydrologyRasterAt(blockX, blockZ);
        if (raster.empty() || seamWeight(blockX, blockZ) == 0D) {
            return WaterRole.NONE;
        }
        if (raster.waterHead(blockX & 15, blockZ & 15) == EffectiveWater.DRY) {
            return raster.role(blockX & 15, blockZ & 15);
        }
        return effectiveRole(raster, blockX, blockZ, effectiveColumn(raster, blockX, blockZ, seamWeight(blockX, blockZ)));
    }

    private IrisBiome sampleNaturalTrueBiome(double x, double z) {
        IrisBiome mapped = imageMapRuntime.sampleBiome(x, z);
        return mapped == null
                ? fixBiomeType(naturalHeightStream.getDouble(x, z), baseBiomeStream.get(x, z), regionStream.get(x, z), x, z,
                transitionFluidHeight(x, z, fluidHeight))
                : mapped;
    }

    private IrisBiome sampleNaturalTrueBiome(double x, double y, double z) {
        IrisBiome mapped = imageMapRuntime.sampleBiome(x, z);
        return mapped == null
                ? fixBiomeType(naturalHeightStream.getDouble(x, y, z), baseBiomeStream.get(x, z), regionStream.get(x, z), x, z,
                transitionFluidHeight(x, z, fluidHeight))
                : mapped;
    }

    private double transitionFluidHeight(double x, double z, double nativeHead) {
        return transitionDisplacement == null ? nativeHead
                : transitionDisplacement.fluidHeight(blockCoordinate(x), blockCoordinate(z), nativeHead);
    }

    /** Whether the column's hydrology can be sampled without waiting for a plan (see Engine.answersFromNaturalTerrain). */
    public boolean isHydrologyPlanned(int x, int z) {
        return !hydrologyRasterAt(x, z).provisional();
    }

    public boolean isPlatformMainThread() {
        return terrainEngine.getPlatformHooks().isMainThread();
    }

    public ProceduralStream<Double> getRawHeightStream() {
        return heightStream;
    }

    public ProceduralStream<Double> getHeightStream() {
        return terrainTransform == null ? heightStream : transformedHeightStream;
    }

    ProceduralStream<Double> getRawSlopeStream() {
        return terrainEngine.getDimension().getTerrainTransform() == null ? slopeStream : heightStream.slope(3);
    }

    public ProceduralStream<Integer> getRoundedHeighteightStream() {
        return terrainTransform == null ? roundedHeighteightStream : transformedRoundedHeightStream;
    }

    public ProceduralStream<Double> getHeightFluidStream() {
        return terrainTransform == null ? heightFluidStream : transformedTopStream;
    }

    public ProceduralStream<Double> getSlopeStream() {
        return terrainTransform == null ? slopeStream : transformedSlopeStream;
    }

    public int transformedHeight(int x, int z, boolean ignoreFluid) {
        if (terrainTransform == null || isNaturalTerrainContext()) {
            return Integer.MIN_VALUE;
        }
        return readsReadyTerrainOnly()
                ? terrainTransform.readyHeight(x, z, ignoreFluid)
                : terrainTransform.height(x, z, ignoreFluid);
    }

    public Terrain3DColumn transformedColumn(int x, int z) {
        if (terrainTransform == null || isNaturalTerrainContext()) {
            return null;
        }
        return readsReadyTerrainOnly()
                ? terrainTransform.readyColumn(x, z) : terrainTransform.column(x, z);
    }

    public int transformedFluidHeight(int x, int z) {
        if (terrainTransform == null || isNaturalTerrainContext()) {
            return Integer.MIN_VALUE;
        }
        return readsReadyTerrainOnly()
                ? terrainTransform.readyFluidHeight(x, z) : terrainTransform.fluidHeight(x, z);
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
        return fixBiomeType(terrainHeight, baseBiomeStream.get(x, z), regionStream.get(x, z), (double) x, (double) z,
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
        switch (type) {
            case CAVE:
                return caveBiomeStream;
            case LAND:
                return landBiomeStream;
            case SEA:
                return seaBiomeStream;
            case SHORE:
                return shoreBiomeStream;
            default:
                break;
        }

        return null;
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
        IrisBiome base = baseBiomeStream.get(x, z);
        if (base.getInferredType() == InferredType.LAND && inlandWater(x, z)) {
            return base;
        }
        return fixBiomeType(
                terrainHeight,
                base,
                regionStream.get(x, z),
                x,
                z,
                transitionFluidHeight(x, z, fluidHeight)
        );
    }

    private boolean inlandWater(double x, double z) {
        int blockX = blockCoordinate(x);
        int blockZ = blockCoordinate(z);
        ChunkWaterRaster raster = hydrologyRasterAt(blockX, blockZ);
        if (raster.empty()) {
            return false;
        }
        WaterRole role = raster.role(blockX & 15, blockZ & 15);
        return role.wet() && role != WaterRole.MOUTH && role != WaterRole.INLET && seamWeight(blockX, blockZ) != 0D;
    }

    private IrisBiome hydrologyShoreBiome(double terrainHeight, double x, double z) {
        int blockX = blockCoordinate(x);
        int blockZ = blockCoordinate(z);
        ChunkWaterRaster raster = hydrologyRasterAt(blockX, blockZ);
        if (raster.empty()) {
            return null;
        }
        int distance = raster.shoreDistance(blockX & 15, blockZ & 15);
        if (distance == 0 || distance >= ChunkWaterRaster.MAX_SHORE_DISTANCE || terrainHeight < transitionFluidHeight(x, z, fluidHeight)
                || seamWeight(blockX, blockZ) == 0D) {
            return null;
        }
        if (!shoreBands) {
            return null;
        }
        IrisBiome shore = shoreBiomes.select(baseBiomeLineage(blockX, blockZ), regionStream.get(x, z), blockX, blockZ, distance);
        return shore == null ? null : childSelector.implode(shore, x, z);
    }

    private IrisBiome fixBiomeType(double height, IrisBiome biome, IrisRegion region, double x, double z, double fluidHeight) {
        IrisBiome resolved = surfaceBiomeResolver.resolve(height, biome, region, x, z, fluidHeight);
        return resolved == biome ? biome : childSelector.implode(resolved, x, z);
    }

    private void prepareInferredBiomes(IrisRegion region, KList<IrisRegion> preparedRegions) {
        loadInferredBiomes(region.getLandBiomes(), InferredType.LAND);
        loadInferredBiomes(region.getCaveBiomes(), InferredType.CAVE);
        loadInferredBiomes(region.getSeaBiomes(), InferredType.SEA);
        loadInferredBiomes(region.getShoreBiomes(), InferredType.SHORE);
        preparedRegions.add(region);
    }

    static Map<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> compileInferredBiomeStreams(
            Iterable<IrisRegion> regions,
            BiFunction<IrisRegion, InferredType, ProceduralStream<IrisBiome>> compiler
    ) {
        IdentityHashMap<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> compiled = new IdentityHashMap<>();
        for (IrisRegion region : regions) {
            if (compiled.containsKey(region)) {
                continue;
            }
            EnumMap<InferredType, ProceduralStream<IrisBiome>> regionStreams = new EnumMap<>(InferredType.class);
            for (InferredType inferredType : INFERRED_BIOME_PREPARATION_ORDER) {
                regionStreams.put(inferredType, Objects.requireNonNull(compiler.apply(region, inferredType)));
            }
            compiled.put(region, Collections.unmodifiableMap(regionStreams));
        }
        return Collections.unmodifiableMap(compiled);
    }

    static ProceduralStream<IrisBiome> preparedInferredBiomeStream(
            Map<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> streams,
            IrisRegion region,
            InferredType inferredType
    ) {
        Map<InferredType, ProceduralStream<IrisBiome>> regionStreams = streams.get(region);
        if (regionStreams == null) {
            String regionKey = region == null || region.getLoadKey() == null || region.getLoadKey().isBlank()
                    ? "<unkeyed>"
                    : region.getLoadKey();
            throw new IllegalStateException("Inferred-biome streams were not prepared for region '"
                    + regionKey + "'.");
        }
        ProceduralStream<IrisBiome> stream = regionStreams.get(inferredType);
        if (stream == null) {
            throw new IllegalStateException("Inferred-biome stream was not prepared for type " + inferredType + ".");
        }
        return stream;
    }

    private KList<IrisBiome> loadInferredBiomes(KList<String> keys, InferredType type) {
        KList<IrisBiome> inferred = new KList<>();
        for (IrisBiome biome : data.getBiomeLoader().loadAll(keys)) {
            // Excluded biomes cannot generate on this Minecraft version, so they leave the selection pool.
            if (biome.isCompatExcluded()) {
                continue;
            }
            inferred.add(biome.withInferredType(type));
        }
        return inferred;
    }

    private static <T extends IrisRegistrant> T compatUsable(T registrant) {
        return registrant == null || registrant.isCompatExcluded() ? null : registrant;
    }

    private Map<IrisBiome, GeneratorGroup[]> compileBuffetGeneratorGroups() {
        if (biomeBuffet == null || biomeBuffet.cells().isEmpty()) {
            return Map.of();
        }
        Map<IrisBiome, GeneratorGroup[]> cells = new IdentityHashMap<>();
        for (BiomeBuffetLayout.Cell cell : biomeBuffet.cells()) {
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
            pending.addAll(loadInferredBiomes(region.getLandBiomes(), InferredType.LAND));
            pending.addAll(loadInferredBiomes(region.getSeaBiomes(), InferredType.SEA));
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
        IrisBiome current = inferredByType.get(baseTypeStream.get(x, z)).get(x, z);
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
            return baseBiomeStream;
        }

        @Override
        public IrisRegion region(double x, double z) {
            return contextRegionStream.get(x, z);
        }

        @Override
        public InferredType baseType(IrisRegion region, double x, double z) {
            return baseTypeIn(region, x, z);
        }

        @Override
        public IrisBiome pickedBiome(IrisRegion region, InferredType type, double x, double z) {
            return createInferredBiomeStream(region, type).get(x, z);
        }

        @Override
        public IrisBiome implode(IrisBiome biome, double x, double z) {
            return childSelector.implode(biome, x, z);
        }

        @Override
        public IrisBiome focusedBiome(double x, double z) {
            return focusedBiomeAt(x, z);
        }
    }

    private final class BoundsReach implements RegionBounds.Reach {
        @Override
        public List<IrisBiome> picks(IrisRegion region, InferredType type) {
            return loadInferredBiomes(biomeKeys(region, type), type);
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

    public void close() {
        if (terrainTransform != null) {
            terrainTransform.close();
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
