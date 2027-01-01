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
import art.arcane.iris.generation.bake.GeneratorEvaluations;
import art.arcane.iris.generation.bake.PlaneSource;
import art.arcane.iris.generation.noise.TerrainBatchScratch;
import art.arcane.iris.generation.stream.BakedDoubleStream;
import art.arcane.iris.generation.stream.BakedHeightStream;
import art.arcane.iris.generation.stream.BakedStream;
import art.arcane.iris.generation.stream.GenerationStreams;
import art.arcane.iris.generation.stream.CachedStream2D;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.datapack.terrain.LandBeard;
import art.arcane.iris.generation.subterrain.SubterrainBounds;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.subterrain.SubterrainRasterizer;


import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.structure.object.IrisDragonCrystal;
import art.arcane.iris.structure.object.IrisDragonGateway;
import art.arcane.iris.structure.object.IrisStaticObjectLayer;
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
import art.arcane.iris.generation.hydrology.grid.GridCompute;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.raster.BankPaint;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.FluidSeams;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.image.IrisImageMapApplication;
import art.arcane.iris.generation.image.IrisImageMapRuntime;
import art.arcane.iris.generation.image.LandmarkPlanner;
import art.arcane.iris.generation.land.BareTerrainFiles;
import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRegions;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.mantle.ObjectContinuationBundle;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.terrain.ContinentGenerator;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionModeType;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.ChunkedDataCache;
import art.arcane.iris.generation.terrain.transform.TerrainTransformRegistry;
import art.arcane.iris.generation.terrain.transform.TerrainTransformRuntime;
import art.arcane.iris.generation.terrain.transform.TerrainTransformer;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.PackTerrainFiles;
import art.arcane.iris.generation.terrain.RegionSelection;
import art.arcane.iris.generation.terrain.TerrainFiles;
import art.arcane.iris.generation.noise.IrisShapedGeneratorStyle;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.generation.terrain.Terrain3DRuntime;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.cache.AtomicCache;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeDragonCrystal;
import art.arcane.volmlib.nativelib.terrain.NativeDragonGateway;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.interpolation.RoundSamples;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import lombok.AccessLevel;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

@Data
@EqualsAndHashCode(exclude = {"data", "boundsSampler", "sharedBaseHeights", "sharedBoundsBiomes", "roundLinks", "contextRegionStream", "regionLinks", "baseHeights", "bakeCache", "regionSource", "baseBiomeSource", "caveSource", "rockSource", "fluidSource", "inferredByType", "naturalHeightSource", "naturalTrueBiomeSource", "trueBiomeSource", "terrainGenerators", "biomeLayout", "terrainFiles", "imageMapRuntime", "terrainEngine", "terrain3D", "land", "landRegions", "landStreams", "irisHeightStream", "irisRegionStream", "hydrologyRuntime", "shoreBiomes", "waterVegetation", "effectiveChunks", "settledWater", "biomeLineages", "islandBiomes", "staticObjects", "dragonCrystals", "dragonGateways"})
@ToString(exclude = {"data", "boundsSampler", "sharedBaseHeights", "sharedBoundsBiomes", "roundLinks", "contextRegionStream", "regionLinks", "baseHeights", "bakeCache", "regionSource", "baseBiomeSource", "caveSource", "rockSource", "fluidSource", "inferredByType", "naturalHeightSource", "naturalTrueBiomeSource", "trueBiomeSource", "terrainGenerators", "biomeLayout", "terrainFiles", "imageMapRuntime", "terrainEngine", "terrain3D", "land", "landRegions", "landStreams", "irisHeightStream", "irisRegionStream", "hydrologyRuntime", "shoreBiomes", "waterVegetation", "effectiveChunks", "settledWater", "biomeLineages", "islandBiomes", "staticObjects", "dragonCrystals", "dragonGateways"})
public class IrisComplex implements DataProvider {
    private static final long NEGATIVE_ZERO_BITS = Double.doubleToRawLongBits(-0D);
    private static final AtomicLong lastBoundsFailureLog = new AtomicLong(0L);
    private static final int BEACH_HEIGHT = 3;
    private static final double SEAM_DAM_REACH = GenerationBlend.newEpochWeight(1D, TransitionDisplacementField.SEAM_BLEND_WIDTH);
    private static final int CONTAINMENT_DISTANCE = 2;
    /** Rock that stays between a room of Iris and the land of another dimension, whose lakes would run in. */
    private static final int LAND_WALL = 6;
    private static final List<InferredType> INFERRED_BIOME_PREPARATION_ORDER =
            List.of(InferredType.LAND, InferredType.CAVE, InferredType.SEA, InferredType.SHORE);
    @Getter(AccessLevel.NONE)
    private final transient ThreadSlots<BoundsSampler> boundsSampler = new ThreadSlots<>(BoundsSampler::new);
    @Getter(AccessLevel.NONE)
    private final transient ThreadSlots<EffectiveWater.Chunks> effectiveChunks = new ThreadSlots<>(() -> new EffectiveWater.Chunks(false));
    @Getter(AccessLevel.NONE)
    private final transient EffectiveWater.Settled settledWater;
    private transient volatile SharedBaseHeights sharedBaseHeights;
    private transient volatile SharedBoundsBiomes sharedBoundsBiomes;
    private transient volatile RoundLinks roundLinks;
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
    private final transient TerrainGenerators terrainGenerators;
    @Getter(AccessLevel.NONE)
    private final transient TerrainFiles terrainFiles;
    @Getter(AccessLevel.NONE)
    private final transient BiomeLayout biomeLayout;
    @Getter(AccessLevel.NONE)
    private final transient IslandBiomes islandBiomes;
    private final TransitionGenerationPlan transitionGenerationPlan;
    private RNG rng;
    private double fluidHeight;
    private IrisData data;
    private final transient PackRuntime packRuntime;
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
    @Getter(AccessLevel.NONE)
    private final transient boolean reuseNaturalBaseBiome;
    private ProceduralStream<IrisBiome> naturalTrueBiomeStream;
    private ProceduralStream<IrisBiome> trueBiomeStream;
    private ProceduralStream<Double> naturalHeightStream;
    private ProceduralStream<Double> baseTerrainHeightStream;
    @Getter(AccessLevel.PACKAGE)
    private final transient BaseHeights baseHeights;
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
    private ProceduralStream<Double> overlayStream;
    private ProceduralStream<Double> heightFluidStream;
    private ProceduralStream<Double> slopeStream;
    private ProceduralStream<Double> naturalSlopeStream;
    private ProceduralStream<Double> shoreSlopeStream;
    private ProceduralStream<Double> waterHeadStream;
    private ProceduralStream<WaterRole> waterRoleStream;
    private ProceduralStream<NativeBlockState> rockStream;
    private ProceduralStream<NativeBlockState> fluidStream;
    private final Map<String, ProceduralStream<NativeBlockState>> waterFluidStreams;
    private final IrisHydrologyMaterials pondMaterials;
    @Getter(AccessLevel.NONE)
    private final transient HydrologyVegetationSource waterVegetation;
    private IrisBiome focusBiome;
    private IrisRegion focusRegion;
    @Getter(AccessLevel.NONE)
    private final transient RegionLinks regionLinks;
    @Getter(AccessLevel.NONE)
    private final transient ProceduralStream<IrisRegion> contextRegionStream;
    private Set<IrisBiome> generatorBiomes;
    /** Null in a dimension whose regions have no land of other dimensions. */
    @Setter(AccessLevel.NONE)
    private final transient LandRuntime land;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient LandRegions landRegions;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient LandStreams landStreams;
    /** The ground without any land, for planning. The same as {@link #naturalHeightStream} where no region has land. */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient ProceduralStream<Double> irisHeightStream;
    @Setter(AccessLevel.NONE)
    private final transient HydrologyRuntime hydrologyRuntime;
    @Getter(AccessLevel.NONE)
    private final transient GridCompute.Lease compute;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient boolean heightBatch;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient boolean chunkHeightBatch;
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

    public IrisComplex(Engine engine) {
        this(engine, false, null);
    }

    public IrisComplex(Engine engine, TransitionGenerationPlan transitionGenerationPlan) {
        this(engine, false, transitionGenerationPlan);
    }

    @Getter(AccessLevel.NONE)
    private final transient IrisComplex landmarkTerrain;
    @Getter(AccessLevel.NONE)
    private final transient AtomicCache<IrisStaticObjectLayer> staticObjects = new AtomicCache<>();
    @Getter(AccessLevel.NONE)
    private final transient AtomicCache<List<NativeDragonCrystal>> dragonCrystals = new AtomicCache<>();
    @Getter(AccessLevel.NONE)
    private final transient AtomicCache<List<NativeDragonGateway>> dragonGateways = new AtomicCache<>();

    IrisComplex(Engine engine, boolean simple, TransitionGenerationPlan transitionGenerationPlan) {
        this(engine, transitionGenerationPlan, null);
    }

    private IrisComplex(Engine engine, TransitionGenerationPlan transitionGenerationPlan, IrisImageMapRuntime fixedMaps) {
        terrainEngine = engine;
        if (engine.getDimension().allowsSubterrainFeatures()) {
            SubterrainRasterizer.validateMaterials(engine.getDimension().getSubterrainFeatures(), engine.getData());
        }
        subterrainPlanner = new SubterrainPlanner(new SubterrainPlanner.Options(
                engine.getDimension().allowsSubterrainFeatures() ? engine.getDimension().getSubterrainFeatures() : List.of(),
                engine.getSeedManager().getBodies(),
                engine.getDimension().getMinHeight(), engine.getDimension().getMaxHeight(),
                (x, z) -> regionStream.get(x, z).getLoadKey(),
                block -> ContentGate.stateOrNull(engine.getData(), block)),
                this::allowsSubterrainRoom);
        this.transitionGenerationPlan = transitionGenerationPlan;
        UUID focusUUID = UUID.nameUUIDFromBytes("focus".getBytes());
        this.rng = new RNG(engine.getSeedManager().getComplex());
        this.data = engine.getData();
        this.packRuntime = PackRuntime.of(engine, data);
        PackTerrainFiles packFiles = new PackTerrainFiles(this);
        imageMapRuntime = fixedMaps == null ? IrisImageMapRuntime.compile(engine) : fixedMaps;
        if (fixedMaps == null && !engine.getDimension().getLandmarks().isEmpty()) {
            // A separate terrain graph owns its own biome and height caches. It never observes a template
            // or the host chunk's injected region, even while a template is being scored on that thread.
            landmarkTerrain = new IrisComplex(engine, transitionGenerationPlan, imageMapRuntime);
            try {
                imageMapRuntime = imageMapRuntime.withLandmarks(new LandmarkPlanner(engine.getDimension(), data,
                        engine.getSeedManager().getSeed(), landmarkTerrain.landmarkProbes(engine.getMinHeight())));
            } catch (RuntimeException error) {
                landmarkTerrain.close();
                throw error;
            }
        } else {
            landmarkTerrain = null;
        }
        double height = engine.getMaxHeight();
        fluidHeight = engine.getDimension().getFluidHeight();
        generatorBiomes = Collections.newSetFromMap(new IdentityHashMap<>());
        // A registrant the version-content gate excluded never enters a pool, focus included.
        focusBiome = compatUsable(engine.getFocus());
        focusRegion = compatUsable(engine.getFocusRegion());
        Map<InferredType, ProceduralStream<IrisBiome>> inferredStreams = new EnumMap<>(InferredType.class);
        inferredByType = inferredStreams;
        KList<IrisRegion> preparedRegions = new KList<>();
        KList<IrisRegion> regionsWithLand = new KList<>();

        if (focusBiome != null) {
            focusBiome = focusBiome.withInferredType(InferredType.LAND);
            focusRegion = engine.getDimension().resolveFocusRegion(focusBiome, engine);
        }

        ProceduralStream<IrisBiome> focusedBiomes = focusBiome == null ? null
                : ProceduralStream.of((x, z) -> focusBiome, Interpolated.of(value -> 0D, value -> focusBiome));
        ProceduralStream<IrisRegion> focusedRegions = focusRegion == null ? null
                : ProceduralStream.of((x, z) -> focusRegion, Interpolated.of(value -> 0D, value -> focusRegion));

        //@builder
        if (focusRegion != null) {
            prepareRegion(packFiles, focusRegion, preparedRegions, regionsWithLand);
        } else {
            engine.getDimension().getRegionKeys().forEach(regionKey -> {
                IrisRegion region = data.getRegionLoader().load(regionKey);
                if (region == null || region.isCompatExcluded()) {
                    return;
                }
                prepareRegion(packFiles, region, preparedRegions, regionsWithLand);
            });
            for (IrisRegion region : imageMapRuntime.getMappedRegions()) {
                prepareRegion(packFiles, region, preparedRegions, regionsWithLand);
            }
            generatorBiomes.addAll(imageMapRuntime.getMappedBiomes());
        }
        LandRegions.BareRegion bare = regionsWithLand.isEmpty()
                || focusRegion == null && !LandRegions.needsBare(engine.getDimension(), packFiles) ? null : LandRegions.BareRegion.create();
        terrainFiles = bare == null ? packFiles : new BareTerrainFiles(packFiles, bare);
        if (bare != null) {
            preparedRegions.add(bare.region());
            generatorBiomes.add(bare.biome());
        }
        reuseNaturalBaseBiome = BiomeLayout.hasFixedNoise(engine.getDimension(), generatorBiomes);
        biomeLayout = new BiomeLayout(new BiomeLayout.Source(terrainFiles, packRuntime, rng,
                new BiomePickFields(engine.getDimension(), packRuntime, rng)), preparedRegions, INFERRED_BIOME_PREPARATION_ORDER);
        terrainGenerators = TerrainGenerators.compile(baseBiomes(preparedRegions), terrainFiles::generator);
        chunkHeightBatch = engine.getDimension().getTerrainSamplingStep() == 1;
        heightBatch = heightBatchSupported(engine.getDimension());
        overlayStream = BaseHeights.overlay(engine.getDimension(), rng, packRuntime);
        baseHeights = new BaseHeights(terrainGenerators, generator -> packRuntime, new BaseHeights.Ground(
                engine.getSeedManager().getHeight(), engine.getDimension().getBiomeBoundsSamplingStep(),
                engine.getDimension().getTerrainSamplingStep(), fluidHeight, engine.getHeight(), overlayStream,
                null), this::sampleBounds);
        bakeCache = new ChunkBakeCache(new BakeSource());
        budgeted(bakeCache.participant());
        rockSource = engine.getDimension().getRockPalette().getLayerGenerator(rng.nextParallelRNG(45), packRuntime).stream()
                .select(engine.getDimension().getRockPalette().getBlockData(data));
        rockStream = new BakedStream<>(bakeCache, BakePlane.ROCK, rockSource);
        fluidSource = engine.getDimension().getFluidPalette().getLayerGenerator(rng.nextParallelRNG(78), packRuntime).stream()
                .select(engine.getDimension().getFluidPalette().getBlockData(data));
        fluidStream = new BakedStream<>(bakeCache, BakePlane.FLUID, fluidSource);
        regionStyleStream = RegionSelection.noise(engine.getDimension(), rng, packRuntime);
        regionIdentityStream = regionStyleStream.fit(Integer.MIN_VALUE, Integer.MAX_VALUE);
        ProceduralStream<IrisRegion> pickedRegions = focusedRegions != null ? focusedRegions
                : RegionSelection.select(new RegionSelection.Options(
                        engine.getDimension(), data, regionStyleStream, imageMapRuntime, null));
        landRegions = regionsWithLand.isEmpty() ? null : new LandRegions(new LandRegions.Options(engine.getDimension(), packFiles,
                regionStyleStream, pickedRegions, regionsWithLand, bare, MemoryBudget.get()));
        regionSource = landRegions == null ? pickedRegions : ProceduralStream.of(landRegions::own, pickedRegions);
        regionStream = focusedRegions != null && landRegions == null ? focusedRegions
                : new BakedStream<>(bakeCache, BakePlane.REGION, regionSource);
        contextRegionStream = fixedMaps != null || landRegions != null ? regionStream : GenerationStreams.contextInjecting(regionStream, engine, this, (c, x, z) -> c.getRegion().get(x, z));
        caveSource = contextRegionStream
                .convert((r) -> biomeLayout.regions().stream(r, InferredType.CAVE))
                .convertAware2D((stream, x, z) -> biomeLayout.implode(stream.get(x, z), x, z));
        caveBiomeStream = new BakedStream<>(bakeCache, BakePlane.CAVE_BIOME, caveSource);
        inferredStreams.put(InferredType.CAVE, caveBiomeStream);
        landBiomeStream = contextRegionStream
                .convert((r) -> biomeLayout.regions().stream(r, InferredType.LAND))
                .convertAware2D(ProceduralStream::get);
        inferredStreams.put(InferredType.LAND, landBiomeStream);
        seaBiomeStream = contextRegionStream
                .convert((r) -> biomeLayout.regions().stream(r, InferredType.SEA))
                .convertAware2D(ProceduralStream::get);
        inferredStreams.put(InferredType.SEA, seaBiomeStream);
        shoreBiomeStream = contextRegionStream
                .convert((r) -> biomeLayout.regions().stream(r, InferredType.SHORE))
                .convertAware2D(ProceduralStream::get);
        inferredStreams.put(InferredType.SHORE, shoreBiomeStream);
        bridgeStream = focusedBiomes != null ? focusedBiomes.convert(IrisBiome::getInferredType) :
                ContinentGenerator.types(engine.getDimension(), rng, packRuntime);
        regionLinks = focusedBiomes == null && !imageMapRuntime.has(IrisImageMapApplication.BIOME)
                ? new RegionLinks(preparedRegions, terrainGenerators, biomeLayout, bridgeStream) : null;
        // A region without sea biomes picks its continental sea from its land biomes.
        baseTypeStream = focusedBiomes != null || !biomeLayout.regions().sealess() ? bridgeStream
                : ProceduralStream.of(
                        (x, z) -> biomeLayout.regions().baseType(contextRegionStream.get(x, z), bridgeStream.get(x, z)),
                        (x, y, z) -> biomeLayout.regions().baseType(contextRegionStream.get(x, z), bridgeStream.get(x, y, z)),
                        Interpolated.of(value -> 0D, value -> null));
        ProceduralStream<IrisBiome> proceduralBaseBiomeStream = focusedBiomes != null ? focusedBiomes
                : ProceduralStream.of(this::proceduralBaseBiome,
                        (x, y, z) -> biomeLayout.implode(inferredByType.get(baseTypeStream.get(x, y, z)).get(x, z), x, z),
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
                ProceduralStream.ofDouble(this::sampleUnblendedNaturalTerrainHeight));
        boolean terrain3DEnabled = false;
        for (IrisBiome biome : generatorBiomes) {
            if (biome.getTerrain3D() != null) {
                biome.getTerrain3D().validate();
                terrain3DEnabled |= biome.getTerrain3D().isEnabled();
            }
        }
        terrain3D = !terrain3DEnabled ? null : new Terrain3DRuntime(
                new Terrain3DRuntime.Sources(new Terrain3DHeights(), this::sampleTerrain3DBiome),
                new Terrain3DRuntime.Options(engine.getSeedManager().getTerrain(), engine.getHeight(),
                        fluidHeight, packRuntime, terrain3DEnabled));
        unblendedNaturalHeightStream = terrain3DEnabled
                ? ProceduralStream.ofDouble(this::sampleTerrain3DHeight)
                : baseTerrainHeightStream;
        transitionDisplacement = transitionGenerationPlan == null ? null : new TransitionDisplacementField(
                transitionGenerationPlan, new TransitionDisplacementField.Sources(
                (x, z) -> unblendedNaturalHeightStream.getDouble(x, z), engine.getHeight()));
        ProceduralStream<Double> irisHeight = transitionDisplacement == null
                ? unblendedNaturalHeightStream
                : ProceduralStream.ofDouble((x, z) -> transitionDisplacement.height(
                blockCoordinate(x), blockCoordinate(z), unblendedNaturalHeightStream.getDouble(x, z)));
        land = LandRuntime.create(new LandRuntime.Options(engine.getDimension(), engine.getSeedManager().getSeed(), landRegions,
                (x, z) -> irisHeight.getDouble(x, z) + engine.getMinHeight(), MemoryBudget.get(),
                dimension -> engine.getPlatformHooks().landSource(engine).files(dimension),
                landmarkTerrain == null ? null : landmarkTerrain.land));
        landStreams = land == null ? null : new LandStreams(land, landRegions, new LandStreams.Shown(regionStream, baseBiomeStream,
                landBiomeStream, seaBiomeStream, shoreBiomeStream, caveBiomeStream), new LandStreams.World(engine.getMinHeight(), engine.getMaxHeight(), fluidHeight), fixedMaps != null,
                () -> terrainEngine.getPlatformHooks().isMainThread());
        if (land != null && fixedMaps == null) {
            land.beards(this::landBeard);
        }
        naturalHeightSource = land == null ? irisHeight : ProceduralStream.ofDouble((x, z) -> {
            double ground = landStreams.ground(blockCoordinate(x), blockCoordinate(z));
            return Double.isNaN(ground) ? landStreams.bent(x, z, irisHeight.getDouble(x, z)) : ground;
        });
        naturalHeightStream = new BakedDoubleStream(bakeCache, BakePlane.NATURAL_HEIGHT, naturalHeightSource);
        irisHeightStream = land == null ? naturalHeightStream : irisHeight;
        naturalTrueBiomeSource = focusedBiomes != null ? focusedBiomes
                : ProceduralStream.of(this::sampleNaturalTrueBiome, this::sampleNaturalTrueBiome,
                Interpolated.of(value -> 0D, value -> null));
        naturalTrueBiomeStream = new BakedStream<>(bakeCache, BakePlane.NATURAL_TRUE_BIOME, naturalTrueBiomeSource);
        shoreBiomes = new HydrologyShoreBiomes(engine.getDimension(), data, engine.getSeedManager().getBodies());
        biomeLineages = BiomeLineages.compile(focusedBiomes == null ? baseCapableBiomes(preparedRegions) : List.of(), this);
        hydrologyRuntime = HydrologyRuntime.create(engine, this);
        // Columns at the edge of an existing world, or on land from another dimension, depend on more than the raster.
        settledWater = hydrologyRuntime.enabled() && land == null && transitionDisplacement == null
                ? budgeted(new EffectiveWater.Settled()) : null;
        waterFluidStreams = hydrologyRuntime.enabled() ? createWaterFluidStreams(hydrologyRuntime.settings().fluids(), hydrologyRuntime.settings().seams().values()) : Map.of();
        pondMaterials = hydrologyRuntime.enabled() ? hydrologyRuntime.settings().ponds().materials() : null;
        KList<IrisRegion> policyRegions = hydrologyRuntime.enabled() ? engine.getDimension().getAllRegions(engine) : new KList<>();
        KList<IrisBiome> policyBiomes = hydrologyRuntime.enabled() ? engine.getDimension().getReachableBiomes(engine) : new KList<>();
        waterVegetation = hydrologyRuntime.enabled() ? HydrologyVegetationSource.create(engine.getDimension(), hydrologyRuntime.settings(), data,
                policyRegions, policyBiomes) : HydrologyVegetationSource.NONE;
        shoreBands = hydrologyRuntime.enabled() && HydrologyShoreBiomes.banded(engine.getDimension(), policyRegions, policyBiomes);
        List<IrisBiome> unlisted = new ArrayList<>(imageMapRuntime.getMappedBiomes());
        unlisted.addAll(focusBiome != null ? List.of(focusBiome)
                : shoreBands ? HydrologyShoreBiomes.listed(engine.getDimension(), policyRegions, policyBiomes, data) : List.of());
        islandBiomes = IslandBiomes.compile(preparedRegions, biomeLayout, unlisted);
        heightStream = new BakedHeightStream(bakeCache, () -> terrainEngine.getPlatformHooks().isMainThread(),
                this::resolveHydrologyTerrainHeight, this::resolveHydrologyTerrainHeight);
        roundedHeighteightStream = GenerationStreams.contextInjecting(heightStream, engine, this, (c, x, z) -> c.getHeight().getDouble(x, z))
                .round();
        slopeStream = GenerationStreams.contextInjecting(heightStream, engine, this, (c, x, z) -> c.getHeight().getDouble(x, z))
                .slope(3);
        naturalSlopeStream = budgeted(GenerationStreams.cache2DDouble(naturalHeightStream.slope(3), "naturalSlopeStream", engine));
        // Terrain3D column heights resolve the surface biome, so the shore band reads the pre-terrain3D slope or it recurses.
        shoreSlopeStream = terrain3DEnabled ? baseTerrainHeightStream.slope(3) : naturalSlopeStream;
        trueBiomeSource = focusedBiomes != null ? focusedBiomes
                : heightStream.convertAware2D((terrainHeight, x, z) -> resolveHydrologySurfaceBiome(terrainHeight, x, z));
        trueBiomeStream = new BakedStream<>(bakeCache, BakePlane.TRUE_BIOME, trueBiomeSource);
        waterHeadStream = budgeted(GenerationStreams.cache2DDouble(ProceduralStream.ofDouble(this::resolveWaterHead), "waterHeadStream", engine));
        waterRoleStream = ProceduralStream.of(this::resolveWaterRole, Interpolated.of(role -> 0D, value -> WaterRole.NONE));
        heightFluidStream = budgeted(GenerationStreams.cache2DDouble(ProceduralStream.ofDouble((x, z) -> Math.max(
                        heightStream.getDouble(x, z),
                        waterHeadStream.getDouble(x, z)
                )), "heightFluidStream", engine));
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
        IrisDimension dimension = engine.getDimension();
        boolean surfaces = dimension.getMode() != null && dimension.getMode().getType() == IrisDimensionModeType.OVERWORLD;
        compute = hydrologyRuntime.enabled() || dimension.isCarvingEnabled() || terrain3DEnabled || surfaces
                ? GridCompute.acquire() : null;
    }

    /** Forgets everything that was read from land chunks, which are made anew. */
    void forgetLand() {
        if (land == null) {
            return;
        }
        land.beards(this::landBeard);
        bakeCache.clear();
        for (ProceduralStream<Double> cached : List.of(naturalSlopeStream, waterHeadStream, heightFluidStream)) {
            // Without room everything goes, and the budget gives the room back.
            if (cached instanceof MemoryBudget.Participant cache) {
                cache.limit(0L);
            }
        }
    }

    private LandBeard landBeard(Land source, int chunkX, int chunkZ) {
        LandRuntime.Beards beards = terrainEngine.getLandBeards();
        return beards == null ? null : beards.of(source, chunkX, chunkZ);
    }

    /**
     * Registers a cache of this complex under the memory budget; {@link #close()} takes it out again.
     */
    private static <P extends MemoryBudget.Participant> P budgeted(P participant) {
        MemoryBudget.get().register(participant);
        return participant;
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
        if (focusBiome != null) {
            return focusBiome;
        }
        IrisBiome mapped = imageMapRuntime.sampleBiome(x, z);
        return mapped == null
                ? fixBiomeType(baseTerrainHeightStream.getDouble(x, z), baseBiomeStream.get(x, z),
                        regionStream.get(x, z), (double) x, (double) z, fluidHeight)
                : mapped;
    }

    public Terrain3DColumn naturalTerrainColumn(int x, int z) {
        if (terrain3D == null || !terrain3D.active() || landStreams != null && landStreams.isLand(x, z)) {
            return null;
        }
        Terrain3DColumn column = terrain3D.column(x, z);
        if ((transitionDisplacement != null || landStreams != null) && column.shaped()) {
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

    /**
     * Shows this thread an outline of the water around a block until the scope is closed, see {@link HydrologyRuntime#outline}.
     * All streams that depend on water follow it and memoize nothing in the meantime.
     */
    public HydrologyRuntime.OutlineScope outlineWater(int blockX, int blockZ) {
        HydrologyRuntime.OutlineScope outline = hydrologyRuntime.outline(blockX, blockZ);
        effectiveChunks.set(new EffectiveWater.Chunks(true));
        return () -> {
            effectiveChunks.remove();
            outline.close();
        };
    }

    public void prepareGenerationWater(int chunkX, int chunkZ) {
        if (!hydrologyRuntime.enabled()) {
            return;
        }
        if (effectiveChunks.get().outlined()) {
            throw new IllegalStateException("Chunk " + chunkX + "," + chunkZ + " cannot be generated from an outline of its water.");
        }
        if (isLandChunk(chunkX, chunkZ)) {
            effectiveChunks.get().put(chunkX, chunkZ, EffectiveWater.Chunk.EMPTY);
            return;
        }
        ChunkWaterRaster[] rasters = new ChunkWaterRaster[9];
        for (int slot = 0; slot < rasters.length; slot++) {
            int rasterX = chunkX + slot % 3 - 1;
            int rasterZ = chunkZ + slot / 3 - 1;
            rasters[slot] = waterRaster(rasterX, rasterZ);
            if (rasters[slot].provisional()) {
                throw new IllegalStateException("Chunk " + chunkX + "," + chunkZ + " cannot be generated: the water raster of chunk "
                        + rasterX + "," + rasterZ + " is not planned on this thread. Hydrology generates only off the server thread.");
            }
        }
        effectiveChunks.get().put(chunkX, chunkZ, settledChunk(chunkX, chunkZ,
                new RastersAround(chunkX, chunkZ, this::waterRaster, rasters), false));
        if (!terrainEngine.isPreview()) {
            hydrologyRuntime.prepareAhead(chunkX, chunkZ);
        }
    }

    /** The water that Iris plans for a chunk. Nothing is planned for one that is all land. */
    private ChunkWaterRaster waterRaster(int chunkX, int chunkZ) {
        return isLandChunk(chunkX, chunkZ) ? ChunkWaterRaster.EMPTY : hydrologyRuntime.raster(chunkX, chunkZ);
    }

    private boolean isLandChunk(int chunkX, int chunkZ) {
        return land != null && land.plan().reach(chunkX, chunkZ) == LandPlan.Reach.LAND;
    }

    private EffectiveWater.Chunk effectiveChunk(int chunkX, int chunkZ) {
        HydrologyRuntime runtime = hydrologyRuntime;
        if (!runtime.enabled()) {
            return EffectiveWater.Chunk.EMPTY;
        }
        EffectiveWater.Chunks known = effectiveChunks.get();
        EffectiveWater.Chunk chunk = known.get(chunkX, chunkZ);
        if (chunk != null) {
            if (known.outlined()) {
                ProvisionalSampling.mark();
            }
            return chunk;
        }
        RastersAround around = new RastersAround(chunkX, chunkZ, this::waterRaster);
        if (around.own().provisional()) {
            ProvisionalSampling.mark();
            return EffectiveWater.Chunk.EMPTY;
        }
        chunk = settledChunk(chunkX, chunkZ, around, known.outlined());
        if (around.provisional()) {
            ProvisionalSampling.mark();
            return null;
        }
        known.put(chunkX, chunkZ, chunk);
        return chunk;
    }

    private EffectiveWater.Chunk settledChunk(int chunkX, int chunkZ, RastersAround around, boolean outlined) {
        if (settledWater == null || outlined) {
            return buildEffectiveChunk(chunkX, chunkZ, around);
        }
        ChunkWaterRaster raster = around.own();
        if (raster.empty()) {
            return EffectiveWater.Chunk.EMPTY;
        }
        EffectiveWater.Chunk ready = settledWater.get(chunkX, chunkZ, raster);
        if (ready != null) {
            return ready;
        }
        long revision = ProvisionalSampling.revision();
        long started = System.nanoTime();
        EffectiveWater.Chunk chunk = buildEffectiveChunk(chunkX, chunkZ, around);
        if (!around.provisional() && revision == ProvisionalSampling.revision()) {
            settledWater.put(chunkX, chunkZ, chunk, System.nanoTime() - started);
        }
        return chunk;
    }

    private EffectiveWater.Chunk buildEffectiveChunk(int chunkX, int chunkZ, RastersAround around) {
        ChunkWaterRaster own = around.own();
        if (own.empty()) {
            return EffectiveWater.Chunk.EMPTY;
        }
        long[] columns = new long[256];
        EffectiveWater.settleGrid(chunkX << 4, chunkZ << 4, 16, 16, rasterColumns(around), columns);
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

    private String[] sealedFluids(int chunkX, int chunkZ, RastersAround around) {
        HydrologySettings settings = hydrologyRuntime.settings();
        if (settings.seams().isEmpty()) {
            return null;
        }
        return FluidSeams.seal(settings.seams(), settings.seed(), chunkX, chunkZ, new FluidSeams.Columns() {
            @Override
            public String fluid(int x, int z) {
                ChunkWaterRaster raster = around.at(x, z);
                if (raster.empty() || seamWeight(x, z) == 0D || !raster.role(x & 15, z & 15).wet()) {
                    return null;
                }
                return raster.fluid(x & 15, z & 15);
            }

            @Override
            public boolean sea(int x, int z) {
                ChunkWaterRaster raster = around.at(x, z);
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
        return isTerrain3DOpening(terrainColumn(x, z), x, y, z);
    }

    /** Reuse the sampled column when inspecting several heights in the same generation pass. */
    public boolean isTerrain3DOpening(Terrain3DColumn column, int x, int y, int z) {
        return column != null && y >= column.minY() && y < column.topY() && !column.isSolid(y)
                && (terrainEngine == null || !terrainEngine.isAdditionalTerrainOwned(x, y, z));
    }

    public boolean isTerrain3DSurface(int x, int y, int z) {
        Terrain3DColumn column = terrainColumn(x, z);
        return column != null && column.isSurface(y);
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

    private boolean heightBatchSupported(IrisDimension dimension) {
        if (!chunkHeightBatch || !reuseNaturalBaseBiome) {
            return false;
        }
        for (IrisGenerator generator : terrainGenerators.generators()) {
            if (!generator.supportsBatch()) {
                return false;
            }
        }
        for (IrisShapedGeneratorStyle overlay : dimension.getOverlayNoise()) {
            if (overlay.getClass() != IrisShapedGeneratorStyle.class) {
                return false;
            }
            for (IrisGeneratorStyle style = overlay.getGenerator(); style != null; style = style.getFracture()) {
                if (style.getClass() != IrisGeneratorStyle.class || style.getExpression() != null) {
                    return false;
                }
            }
        }
        return true;
    }

    private long batchBaseHeights(HeightScratch scratch, double[] xs, double[] zs, int size, double[] values) {
        long evaluations = baseHeights.fill(scratch, xs, zs, size, values);
        for (int index = 0; index < size; index++) {
            values[index] = imageMapRuntime.sampleTerrainHeight(xs[index], zs[index], values[index]);
        }
        return evaluations;
    }

    /** The heights that rivers are planned with. They leave out the land of other dimensions. */
    public void sampleHydrologyHeights(int[] xs, int[] zs, int from, int to, boolean baseOnly, double[] heights) {
        int count = to - from;
        if (count <= 0) {
            return;
        }
        if (!heightBatch) {
            ProceduralStream<Double> stream = baseOnly ? baseTerrainHeightStream : irisHeightStream;
            for (int index = 0; index < count; index++) {
                heights[index] = stream.getDouble(xs[from + index], zs[from + index]);
            }
            return;
        }
        fillBaseHeights(xs, zs, from, count, heights);
        if (baseOnly || terrain3D == null && transitionDisplacement == null) {
            return;
        }
        if (terrain3D != null) {
            terrain3D.prepare(xs, zs, from, to);
        }
        for (int index = 0; index < count; index++) {
            heights[index] = irisHeightStream.getDouble(xs[from + index], zs[from + index]);
        }
    }

    /** Works out the base heights together that nobody has kept. */
    private void fillBaseHeights(int[] xs, int[] zs, int from, int count, double[] heights) {
        SharedBaseHeights memo = sharedBaseHeights();
        HeightScratch heightScratch = HeightScratch.POOL.borrow();
        TerrainBatchScratch scratch = heightScratch.noise;
        int mark = scratch.mark();
        int indexMark = scratch.indexMark();
        try {
            double[] batchXs = scratch.buffer(count);
            double[] batchZs = scratch.buffer(count);
            double[] computed = scratch.buffer(count);
            int[] slots = scratch.indices(count);
            int missing = 0;
            for (int index = 0; index < count; index++) {
                int x = xs[from + index];
                int z = zs[from + index];
                double known = memo.get(x, z);
                if (Double.isNaN(known)) {
                    int column = (z & 15) << 4 | x & 15;
                    ChunkPlanes.Plane baked = bakeCache.readyPlane(BakePlane.BASE_HEIGHT, x >> 4, z >> 4, column);
                    known = baked == null ? Double.NaN : baked.doubleAt(column);
                }
                if (Double.isNaN(known)) {
                    batchXs[missing] = x;
                    batchZs[missing] = z;
                    slots[missing++] = index;
                } else {
                    heights[index] = known;
                }
            }
            if (missing > 0) {
                long start = System.nanoTime();
                GeneratorEvaluations.batched(batchBaseHeights(heightScratch, batchXs, batchZs, missing, computed));
                memo.missed(missing, System.nanoTime() - start);
                for (int index = 0; index < missing; index++) {
                    heights[slots[index]] = computed[index];
                    memo.put((int) batchXs[index], (int) batchZs[index], computed[index]);
                }
            }
        } finally {
            scratch.reset(mark);
            scratch.resetIndices(indexMark);
            HeightScratch.POOL.release(heightScratch);
        }
    }

    private final class Terrain3DHeights implements Terrain3DRuntime.BaseHeightSource {
        @Override
        public double sample(int x, int z) {
            return baseTerrainHeightStream.getDouble(x, z);
        }

        @Override
        public void sample(int[] xs, int[] zs, int count, double[] heights) {
            if (heightBatch && count > 1) {
                fillBaseHeights(xs, zs, 0, count, heights);
            } else {
                Terrain3DRuntime.BaseHeightSource.super.sample(xs, zs, count, heights);
            }
        }
    }

    private void bakeBaseHeights(int chunkX, int chunkZ, long[] missing, double[] values) {
        int originX = chunkX << 4;
        int originZ = chunkZ << 4;
        if (!chunkHeightBatch) {
            for (int index = 0; index < 256; index++) {
                if ((missing[index >>> 6] & (1L << (index & 63))) != 0L) {
                    values[index] = sampleUnblendedNaturalTerrainHeight(originX + (index & 15), originZ + (index >> 4));
                }
            }
            return;
        }
        HeightScratch heightScratch = HeightScratch.POOL.borrow();
        TerrainBatchScratch scratch = heightScratch.noise;
        int mark = scratch.mark();
        int indexMark = scratch.indexMark();
        try {
            double[] xs = scratch.buffer(256);
            double[] zs = scratch.buffer(256);
            double[] heights = scratch.buffer(256);
            int[] columns = scratch.indices(256);
            int count = 0;
            for (int index = 0; index < 256; index++) {
                if ((missing[index >>> 6] & (1L << (index & 63))) != 0L) {
                    xs[count] = originX + (index & 15);
                    zs[count] = originZ + (index >> 4);
                    columns[count++] = index;
                }
            }
            if (count == 0) {
                return;
            }
            GeneratorEvaluations.bakedChunk(batchBaseHeights(heightScratch, xs, zs, count, heights));
            for (int index = 0; index < count; index++) {
                values[columns[index]] = heights[index];
            }
        } finally {
            scratch.reset(mark);
            scratch.resetIndices(indexMark);
            HeightScratch.POOL.release(heightScratch);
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
        long start = System.nanoTime();
        bakeBaseHeights(chunkX, chunkZ, compute, values);
        bakeCache.missed(Long.bitCount(compute[0]) + Long.bitCount(compute[1]) + Long.bitCount(compute[2])
                + Long.bitCount(compute[3]), System.nanoTime() - start);
        if (revision != ProvisionalSampling.revision()) {
            return;
        }
        for (int index = 0; index < 256; index++) {
            if ((compute[index >>> 6] & (1L << (index & 63))) != 0L) {
                base.storeDouble(index, values[index]);
            }
        }
    }

    private void prepareTerrain3D(int originX, int originZ, long[] missing) {
        if (terrain3D == null) {
            return;
        }
        int[] xs = new int[256];
        int[] zs = new int[256];
        int count = 0;
        for (int index = 0; index < 256; index++) {
            if ((missing[index >>> 6] & (1L << (index & 63))) != 0L) {
                xs[count] = originX + (index & 15);
                zs[count++] = originZ + (index >> 4);
            }
        }
        terrain3D.prepare(xs, zs, 0, count);
        terrain3D.projectChunk(originX, originZ, xs, zs, count);
    }

    private IrisBiome proceduralBaseBiome(double x, double z) {
        return biomeLayout.implode(inferredByType.get(baseTypeStream.get(x, z)).get(x, z), x, z);
    }

    private final class BakeSource implements PlaneSource {
        @Override
        public void fill(BakePlane plane, int chunkX, int chunkZ, long[] missing, Object values) {
            switch (plane) {
                case REGION -> objectPlane(regionSource, chunkX, chunkZ, missing, (Object[]) values);
                case BASE_BIOME -> objectPlane(baseBiomeSource, chunkX, chunkZ, missing, (Object[]) values);
                case BASE_HEIGHT -> bakeBaseHeights(chunkX, chunkZ, missing, (double[]) values);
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
            int originX = chunkX << 4;
            int originZ = chunkZ << 4;
            if (!isLandChunk(chunkX, chunkZ)) {
                prefetchBaseHeights(chunkX, chunkZ, missing);
                prepareTerrain3D(originX, originZ, missing);
            }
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

    /** Prepares the same cache entries generation consumes, without acquiring a mantle writer. */
    void prepareColumns(int chunkX, int chunkZ) {
        if (!isHistoricalChunk(chunkX, chunkZ) && bakeCache.memoAllowed()) {
            bakeCache.complete(BakePlane.BASE_HEIGHT, chunkX, chunkZ);
            waterRaster(chunkX, chunkZ);
        }
    }

    public long[] bakeCensus() {
        return bakeCache.census();
    }

    private double sampleUnblendedNaturalTerrainHeight(double x, double z) {
        if (!memoColumn(x) || !memoColumn(z)) {
            return imageMapRuntime.sampleTerrainHeight(x, z, baseHeights.get(x, z));
        }
        SharedBaseHeights memo = sharedBaseHeights();
        double known = memo.get((int) x, (int) z);
        if (!Double.isNaN(known)) {
            return known;
        }
        long start = System.nanoTime();
        double height = imageMapRuntime.sampleTerrainHeight(x, z, baseHeights.get(x, z));
        memo.missed(1L, System.nanoTime() - start);
        memo.put((int) x, (int) z, height);
        return height;
    }

    private static boolean memoColumn(double coordinate) {
        return (int) coordinate == coordinate && Double.doubleToRawLongBits(coordinate) != NEGATIVE_ZERO_BITS;
    }

    static double calculateNaturalSlope(double naturalHeight, double easternHeight, double southernHeight) {
        double deltaX = easternHeight - naturalHeight;
        double deltaZ = southernHeight - naturalHeight;
        return Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);
    }

    /** The biome list the given region picks this spot's base biome from. */
    public InferredType baseTypeIn(IrisRegion region, double x, double z) {
        if (landStreams != null && region.getLand() != null) {
            return landStreams.biomeAsIfIn(region, blockCoordinate(x), blockCoordinate(z)).getInferredType();
        }
        return baseTypeStream == bridgeStream ? bridgeStream.get(x, z) : biomeLayout.regions().baseType(region, bridgeStream.get(x, z));
    }

    /**
     * The noise that picks one of the region's biomes of this type, before rarity splits it. Image maps bypass
     * it.
     */
    public ProceduralStream<Double> biomePickNoiseStream(IrisRegion region, InferredType inferredType) {
        return biomeLayout.pickNoise(region, inferredType);
    }

    public double biomePickNoise(IrisRegion region, InferredType inferredType, double x, double z) {
        return biomePickNoiseStream(region, inferredType).getDouble(x, z);
    }

    /**
     * The region's biomes of this type in the order their rarities split the picking noise.
     */
    public KList<IrisBiome> noisePickedBiomes(IrisRegion region, InferredType inferredType) {
        return terrainFiles.biomes(region, inferredType);
    }

    /**
     * The dimension's regions in the order their rarities split the region noise.
     */
    public KList<IrisRegion> noisePickedRegions() {
        return terrainFiles.regions(terrainEngine.getDimension());
    }

    /**
     * The base biome a spot gets in the given region, before the terrain height can move it to another biome list,
     * and the list it was picked from.
     */
    public BiomePick basePickIn(IrisRegion region, double x, double z) {
        if (focusBiome != null) {
            return new BiomePick(focusBiome, focusBiome.getInferredType());
        }
        if (landStreams != null && region.getLand() != null) {
            IrisBiome biome = landStreams.biomeAsIfIn(region, blockCoordinate(x), blockCoordinate(z));
            return new BiomePick(biome, biome.getInferredType());
        }
        InferredType type = baseTypeIn(region, x, z);
        return new BiomePick(biomeLayout.implode(biomeLayout.regions().stream(region, type).get(x, z), x, z), type);
    }

    /**
     * The surface biome a spot would get if it belonged to the given region, and the biome list it came from, for
     * previewing one region across the map.
     */
    public BiomePick surfacePickAsIfIn(IrisRegion region, double x, double z) {
        BiomePick base = basePickIn(region, x, z);
        if (focusBiome != null || landStreams != null && region.getLand() != null) {
            return base;
        }
        IrisBiome surface = SurfaceBiomes.resolve(heightStream.getDouble(x, z), base.biome(), region, x, z, fluidHeight,
                biomeLayout.regions().stream(region, InferredType.LAND),
                biomeLayout.regions().stream(region, InferredType.SEA),
                biomeLayout.regions().stream(region, InferredType.SHORE),
                shoreSlopeStream);
        return surface == base.biome() ? base : new BiomePick(biomeLayout.implode(surface, x, z), surface.getInferredType());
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

    public void effectiveWaterHeads(int chunkX, int chunkZ, ChunkWaterRaster[] rasters, int[] heads) {
        int size = 18;
        long[] settled = new long[size * size];
        EffectiveWater.settleGrid((chunkX << 4) - 1, (chunkZ << 4) - 1, size, size,
                rasterColumns(new RastersAround(chunkX, chunkZ, this::waterRaster, rasters)), settled);
        for (int index = 0; index < settled.length; index++) {
            heads[index] = EffectiveWater.head(settled[index]);
        }
    }

    private EffectiveWater.Columns rasterColumns(RastersAround around) {
        return new EffectiveWater.Columns() {
            @Override
            public long pre(int x, int z) {
                ChunkWaterRaster raster = around.at(x, z);
                if (raster.empty()) {
                    return EffectiveWater.column(0, EffectiveWater.DRY);
                }
                double weight = seamWeight(x, z);
                return weight == 0D ? EffectiveWater.column(0, EffectiveWater.DRY) : preColumn(raster, x, z, weight);
            }

            @Override
            public boolean rasterWet(int x, int z) {
                ChunkWaterRaster raster = around.at(x, z);
                return raster.waterHead(x & 15, z & 15) != EffectiveWater.DRY && seamWeight(x, z) != 0D;
            }
        };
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

    /** Whether a channel whose tier covers its cuts lowered this dry column, so its layers read the slope the ground had before the cut. */
    public boolean coversCut(int x, int z, int surfaceY) {
        WaterRole role = resolveWaterRole(x, z);
        if (role == WaterRole.NONE || role.wet()) {
            return false;
        }
        HydrologyTier tier = chunkRasterAt(x, z).tier(x & 15, z & 15);
        return tier != null && tier.form().coverCuts() && surfaceY < naturalTrueHeight(x, z);
    }

    /**
     * Whether a contour channel paints its whole bank here, also where the ground kept its natural height. Near sea level the biome would
     * put a beach or sea floor through the bank, in rows that follow the terrain steps.
     */
    public boolean paintsWholeBank(int x, int z, int surfaceY) {
        if (surfaceY > Math.round(transitionFluidHeight(x, z, fluidHeight)) + BEACH_HEIGHT) {
            return false;
        }
        HydrologyTier tier = chunkRasterAt(x, z).tier(x & 15, z & 15);
        return tier != null && tier.form().contoured();
    }

    /** Whether this far up the bank of a contour channel the biome's own ground shows instead of the bank palette. */
    public boolean bankPaintFaded(int x, int z) {
        ChunkWaterRaster raster = chunkRasterAt(x, z);
        HydrologyTier tier = raster.tier(x & 15, z & 15);
        return tier != null && tier.form().contoured()
                && !BankPaint.covers(hydrologyRuntime.settings().seed(), x, z, raster.shoreDistance(x & 15, z & 15));
    }

    public boolean isRiverRock(int x, int z) {
        return chunkRasterAt(x, z).rock(x & 15, z & 15);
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

    /** A map-only correction relative to the usual height stream. */
    public double previewBankOffset(double x, double z) {
        if (terrainTransform != null || !hydrologyRuntime.enabled()) {
            return 0D;
        }
        int blockX = blockCoordinate(x);
        int blockZ = blockCoordinate(z);
        EffectiveWater.Chunk chunk = effectiveChunk(blockX >> 4, blockZ >> 4);
        if (chunk == null || chunk.raster() == null || seamWeight(blockX, blockZ) != 1D) {
            return 0D;
        }
        return chunk.raster().bankOffset(blockX & 15, blockZ & 15);
    }

    private ChunkWaterRaster hydrologyRasterAt(int blockX, int blockZ) {
        if (land != null && land.plan().waterWeight(blockX, blockZ) == 0D) {
            return ChunkWaterRaster.EMPTY;
        }
        ChunkWaterRaster raster = hydrologyRuntime.rasterAt(blockX, blockZ);
        if (raster.provisional()) {
            ProvisionalSampling.mark();
        }
        return raster;
    }

    private double seamWeight(int blockX, int blockZ) {
        double weight = transitionDisplacement == null ? 1D : transitionDisplacement.seamWeight(blockX, blockZ);
        return land == null ? weight : weight * land.plan().waterWeight(blockX, blockZ);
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
        double standing = landStreams == null ? Double.NaN : landStreams.waterHead(blockX, blockZ);
        if (!Double.isNaN(standing)) {
            return standing;
        }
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

    /** The biome that stands for the land's own at its ground, or null in a column of Iris. */
    private IrisBiome landBiomeAt(double x, double z) {
        return landStreams == null ? null : landStreams.biome(blockCoordinate(x), blockCoordinate(z));
    }

    /**
     * The biome that stands for the land's own at a height, or null in a column of Iris.
     *
     * @param y counts from the world's bottom
     */
    public IrisBiome landBiomeAt(int x, int y, int z) {
        return landStreams == null ? null : landStreams.biome(x, y, z);
    }

    private IrisBiome sampleNaturalTrueBiome(double x, double z) {
        IrisBiome ofLand = landBiomeAt(x, z);
        if (ofLand != null) {
            return ofLand;
        }
        IrisBiome mapped = imageMapRuntime.sampleBiome(x, z);
        return mapped == null
                ? fixBiomeType(naturalHeightStream.getDouble(x, z), baseBiomeStream.get(x, z), regionStream.get(x, z), x, z,
                transitionFluidHeight(x, z, fluidHeight))
                : mapped;
    }

    private IrisBiome sampleNaturalTrueBiome(double x, double y, double z) {
        IrisBiome ofLand = landBiomeAt(x, z);
        if (ofLand != null) {
            return ofLand;
        }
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

    /** The region that shows. {@link #getIrisRegionStream} leaves out regions with land. */
    public ProceduralStream<IrisRegion> getRegionStream() {
        return landStreams == null ? regionStream : landStreams.shown().region();
    }

    /** The region that Iris picks for itself, also where the land of another dimension shows. For planning. */
    public ProceduralStream<IrisRegion> getIrisRegionStream() {
        return regionStream;
    }

    public ProceduralStream<IrisBiome> getBaseBiomeStream() {
        return landStreams == null ? baseBiomeStream : landStreams.shown().base();
    }

    /** The base biome that Iris picks for itself, also where the land of another dimension shows. For planning. */
    public ProceduralStream<IrisBiome> getIrisBaseBiomeStream() {
        return baseBiomeStream;
    }

    public ProceduralStream<IrisBiome> getLandBiomeStream() {
        return landStreams == null ? landBiomeStream : landStreams.shown().land();
    }

    public ProceduralStream<IrisBiome> getSeaBiomeStream() {
        return landStreams == null ? seaBiomeStream : landStreams.shown().sea();
    }

    public ProceduralStream<IrisBiome> getShoreBiomeStream() {
        return landStreams == null ? shoreBiomeStream : landStreams.shown().shore();
    }

    public ProceduralStream<IrisBiome> getCaveBiomeStream() {
        return landStreams == null ? caveBiomeStream : landStreams.shown().cave();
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
                && transitionGenerationPlan.isHistoricalChunk(chunkX, chunkZ);
    }

    public boolean allowsMantleWrite(int blockX, int blockZ) {
        return transitionGenerationPlan == null
                || !transitionGenerationPlan.isHistoricalBlock(blockX, blockZ);
    }

    public boolean allowsMantleChunkWrite(int chunkX, int chunkZ) {
        return transitionGenerationPlan == null
                || !transitionGenerationPlan.isHistoricalChunk(chunkX, chunkZ);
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
        IrisBiome ofLand = landBiomeAt(x, z);
        if (ofLand != null) {
            return ofLand;
        }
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
            case CHANNEL, POND, MOUTH, CASCADE, WATERFALL, INLET, SHORE, POND_SHORE, DAM, SILL -> true;
            case NONE, BANK -> false;
        };
    }

    private IrisBiome resolveHydrologySurfaceBiome(double terrainHeight, double x, double z) {
        IrisBiome ofLand = landBiomeAt(x, z);
        if (ofLand != null) {
            return ofLand;
        }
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

    /** Every biome {@link #getTrueBiomeStream} may answer with here, whatever rivers come by; none of them are planned for it. */
    public KList<IrisBiome> possibleTrueBiomes(int x, int z) {
        IrisBiome ofLand = landBiomeAt(x, z);
        if (ofLand != null) {
            return new KList<>(ofLand);
        }
        IrisBiome base = baseBiomeStream.get(x, z);
        if (focusBiome != null) {
            return new KList<>(base);
        }
        KList<IrisBiome> possible = new KList<>();
        IrisRegion region = regionStream.get(x, z);
        if (shoreBands && !SurfaceBiomes.wetland(base)) {
            addPossible(possible, shoreBiomes.select(baseBiomeLineage(x, z), region, x, z, 1), x, z);
        }
        IrisBiome mapped = imageMapRuntime.sampleBiome(x, z);
        if (mapped != null) {
            possible.add(mapped);
            return possible;
        }
        possible.add(base);
        if (!base.isLand()) {
            addPossible(possible, landBiomeStream.get(x, z), x, z);
        }
        if (!base.isAquatic()) {
            addPossible(possible, seaBiomeStream.get(x, z), x, z);
        }
        if (!base.isShore()) {
            addPossible(possible, shoreBiomeStream.get(x, z), x, z);
        }
        return possible;
    }

    /** Whether the true biome of any column of the chunk has floating islands. Only columns that can show one resolve it. */
    public boolean hasFloatingIslands(int chunkX, int chunkZ) {
        ChunkedDataCache<IrisRegion> regions = new ChunkedDataCache<>(regionStream, chunkX << 4, chunkZ << 4, true);
        ChunkedDataCache<IrisBiome> bases = new ChunkedDataCache<>(baseBiomeStream, chunkX << 4, chunkZ << 4, true);
        regions.fill();
        boolean based = false;
        for (int index = 0; index < 256; index++) {
            int x = (chunkX << 4) + (index & 15);
            int z = (chunkZ << 4) + (index >> 4);
            IrisBiome ofLand = landBiomeAt(x, z);
            if (ofLand != null) {
                if (IslandBiomes.carries(ofLand)) {
                    return true;
                }
                continue;
            }
            IrisRegion region = regions.get(index & 15, index >> 4);
            if (!islandBiomes.in(region)) {
                continue;
            }
            if (!based) {
                bases.fill();
                based = true;
            }
            if (mayHaveFloatingIslands(bases.get(index & 15, index >> 4), region, x, z) && IslandBiomes.carries(trueBiomeStream.get(x, z))) {
                return true;
            }
        }
        return false;
    }

    private boolean mayHaveFloatingIslands(IrisBiome base, IrisRegion region, int x, int z) {
        if (islandBiomes.everywhere()) {
            return IslandBiomes.anyCarries(possibleTrueBiomes(x, z));
        }
        if (IslandBiomes.carries(base)) {
            return true;
        }
        for (InferredType type : islandBiomes.lists(region)) {
            if (type != base.getInferredType() && IslandBiomes.carries(biomeLayout.implode(inferredByType.get(type).get(x, z), x, z))) {
                return true;
            }
        }
        return false;
    }

    private void addPossible(KList<IrisBiome> possible, IrisBiome biome, int x, int z) {
        if (biome != null) {
            possible.add(biomeLayout.implode(biome, x, z));
        }
    }

    /** Whether rivers may set the ground apart from its {@link #naturalTrueHeight}. */
    public boolean hasRivers() {
        return hydrologyRuntime.enabled() && terrainTransform == null;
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
        if (!shoreBands || SurfaceBiomes.wetland(baseBiomeStream.get(x, z))) {
            return null;
        }
        IrisBiome shore = shoreBiomes.select(baseBiomeLineage(blockX, blockZ), regionStream.get(x, z), blockX, blockZ, distance);
        return shore == null ? null : biomeLayout.implode(shore, x, z);
    }

    private IrisBiome fixBiomeType(double height, IrisBiome biome, IrisRegion region, double x, double z, double fluidHeight) {
        IrisBiome resolved = SurfaceBiomes.resolve(
                height,
                biome,
                region,
                x,
                z,
                fluidHeight,
                landBiomeStream,
                seaBiomeStream,
                shoreBiomeStream,
                shoreSlopeStream);
        return resolved == biome ? biome : biomeLayout.implode(resolved, x, z);
    }

    public boolean belowSurfaceFloor(int x, int z) {
        if (focusBiome != null || landStreams != null && landStreams.isLand(x, z)) {
            return false;
        }
        return SurfaceBiomes.belowSurfaceFloor(heightStream.getDouble(x, z), trueBiomeStream.get(x, z),
                transitionFluidHeight(x, z, fluidHeight));
    }

    GeneratorBounds sampleBounds(BoundsBlend blend, double x, double z) {
        BoundsSampler slot = boundsSampler.get();
        BoundsSampler sampler = slot.isInUse() ? new BoundsSampler() : slot;
        sampler.bind(this);
        try {
            blend.begin();
            for (int group = 0; group < terrainGenerators.groups(); group++) {
                blend.add(terrainGenerators, group, x, z, sampler);
            }
            return blend.result();
        } finally {
            sampler.release();
        }
    }

    private SharedBaseHeights sharedBaseHeights() {
        SharedBaseHeights shared = sharedBaseHeights;
        if (shared == null) {
            synchronized (this) {
                shared = sharedBaseHeights;
                if (shared == null) {
                    shared = budgeted(new SharedBaseHeights());
                    sharedBaseHeights = shared;
                }
            }
        }
        return shared;
    }

    private SharedBoundsBiomes sharedBoundsBiomes(ProceduralStream<IrisBiome> source) {
        SharedBoundsBiomes shared = sharedBoundsBiomes;
        if (shared != null && shared.source() == source) {
            return shared;
        }
        synchronized (this) {
            shared = sharedBoundsBiomes;
            if (shared == null || shared.source() != source) {
                if (shared != null) {
                    MemoryBudget.get().unregister(shared);
                }
                shared = budgeted(new SharedBoundsBiomes(source));
                sharedBoundsBiomes = shared;
            }
            return shared;
        }
    }

    private RoundLinks roundLinks(ProceduralStream<IrisBiome> source) {
        RoundLinks shared = roundLinks;
        if (shared != null && shared.source() == source) {
            return shared;
        }
        synchronized (this) {
            shared = roundLinks;
            if (shared == null || shared.source() != source) {
                if (shared != null) {
                    MemoryBudget.get().unregister(shared.participant());
                }
                shared = new RoundLinks(source);
                budgeted(shared.participant());
                roundLinks = shared;
            }
            return shared;
        }
    }

    /** A focus biome shows everywhere, so the land of its region stays away. */
    private void prepareRegion(TerrainFiles files, IrisRegion region, KList<IrisRegion> prepared, KList<IrisRegion> withLand) {
        if (region.getLand() != null && focusBiome == null) {
            withLand.add(region);
            return;
        }
        for (InferredType type : INFERRED_BIOME_PREPARATION_ORDER) {
            files.biomes(region, type);
        }
        prepared.add(region);
        generatorBiomes.addAll(region.getNaturalBiomes(this));
    }

    private boolean allowsSubterrainRoom(SubterrainBounds bounds) {
        return (transitionGenerationPlan == null || transitionGenerationPlan.allowsNewFootprint(
                bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ()))
                && (land == null || !land.plan().touches(bounds.minX() - LAND_WALL, bounds.minZ() - LAND_WALL,
                bounds.maxX() + LAND_WALL, bounds.maxZ() + LAND_WALL));
    }

    private static <T extends IrisRegistrant> T compatUsable(T registrant) {
        return registrant == null || registrant.isCompatExcluded() ? null : registrant;
    }

    public IrisStaticObjectLayer getStaticObjects() {
        return staticObjects.aquireOrThrow(() -> IrisStaticObjectLayer.compile(terrainEngine.getDimension(), data, regionStream));
    }

    public List<NativeDragonCrystal> getDragonCrystals() {
        return dragonCrystals.aquireOrThrow(() -> IrisDragonCrystal.resolve(terrainEngine.getDimension(), regionStream));
    }

    public List<NativeDragonGateway> getDragonGateways() {
        return dragonGateways.aquireOrThrow(() -> IrisDragonGateway.resolve(terrainEngine.getDimension(), regionStream));
    }

    private Collection<IrisBiome> baseBiomes(KList<IrisRegion> regions) {
        return focusBiome == null ? baseCapableBiomes(regions) : List.of(focusBiome);
    }

    private Collection<IrisBiome> baseCapableBiomes(KList<IrisRegion> regions) {
        KList<IrisBiome> listed = new KList<>();
        for (IrisRegion region : regions) {
            listed.addAll(terrainFiles.biomes(region, InferredType.LAND));
            listed.addAll(terrainFiles.biomes(region, InferredType.SEA));
        }
        listed.addAll(imageMapRuntime.getMappedBiomes());
        return biomeLayout.reachable(listed);
    }

    private List<IrisBiome> childLineage(IrisBiome biome, int x, int z) {
        IrisBiome[] rootFirst = new IrisBiome[IrisBiome.CHILD_HOPS + 1];
        IrisBiome current = inferredByType.get(baseTypeStream.get(x, z)).get(x, z);
        rootFirst[0] = current;
        int size = 1;
        for (int hop = 0; hop < IrisBiome.CHILD_HOPS && !current.getChildren().isEmpty(); hop++) {
            IrisBiome picked = biomeLayout.child(current, x, z);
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

    /**
     * Reusable per-thread source of the ranges around a place. {@link #bind} keeps the biome samples of the previous
     * pass while the biome stream stays the same.
     * <p>
     * Single threaded and non reentrant by contract, matching the thread local sample caches in
     * IrisInterpolation that this source is invoked through. If a nested pass ever does appear,
     * {@link #isInUse()} makes the caller fall back to a freshly allocated sampler.
     */
    private static final class BoundsSampler implements BoundsBlend.Links, RegionLinks.Memory {
        private static final int RECENT_BLOCKS = 16;

        private final CoordinateBiomeCache sampleCache = new CoordinateBiomeCache(4096);
        private RoundLinks.Block[] recentBlocks;
        private WeakReference<ProceduralStream<IrisBiome>> sampleSource = new WeakReference<>(null);
        private IrisComplex complex;
        private SharedBoundsBiomes sharedBiomes;
        private RoundLinks sharedLinks;
        private BakedStream<IrisBiome> bakedBiomes;
        private RegionLinks regional;
        private boolean integerCoordinates;
        private boolean inUse;
        private int failures;

        private boolean isInUse() {
            return inUse;
        }

        private void bind(IrisComplex complex) {
            this.complex = complex;
            this.integerCoordinates = complex.baseBiomeStream instanceof BakedStream<?>
                    || complex.baseBiomeStream instanceof CachedStream2D<?>;
            this.sharedBiomes = integerCoordinates ? complex.sharedBoundsBiomes(complex.baseBiomeStream) : null;
            this.sharedLinks = complex.roundLinks(complex.baseBiomeStream);
            this.bakedBiomes = complex.regionLinks != null && complex.baseBiomeStream instanceof BakedStream<IrisBiome> baked
                    ? baked : null;
            this.regional = bakedBiomes == null ? null : complex.regionLinks;
            this.inUse = true;
            if (sampleSource.get() != complex.baseBiomeStream) {
                sampleCache.clear();
                // The sampler belongs to one complex, whose generators are final, so only the stream can change.
                recentBlocks = null;
                sampleSource = new WeakReference<>(complex.baseBiomeStream);
            }
        }

        private void release() {
            complex = null;
            sharedBiomes = null;
            sharedLinks = null;
            bakedBiomes = null;
            regional = null;
            inUse = false;
        }

        @Override
        public RoundLinks.Block block(int group, long row, long column) {
            if (recentBlocks == null) {
                recentBlocks = new RoundLinks.Block[complex.terrainGenerators.groups() * RECENT_BLOCKS];
            }
            int slot = group * RECENT_BLOCKS + ((int) row & 3) * 4 + ((int) column & 3);
            RoundLinks.Block recent = recentBlocks[slot];
            if (recent != null && recent.is(group, row, column)) {
                return recent;
            }
            RoundLinks.Block block = sharedLinks.get(group, row, column);
            if (block == null) {
                int failuresBefore = failures;
                long start = System.nanoTime();
                double scale = complex.terrainGenerators.interpolator(group).getHorizontalScale();
                ChunkBakeCache.enterSparse();
                try {
                    block = new RoundLinks.Block(group, row, column, (pointRow, pointColumn) -> {
                        double x = RoundSamples.x(pointRow, pointColumn, scale);
                        double z = RoundSamples.z(pointRow, pointColumn, scale);
                        try {
                            return sample(group, null, x, z, this::pass);
                        } catch (Throwable e) {
                            return failed(x, z, e);
                        }
                    });
                } finally {
                    ChunkBakeCache.exitSparse();
                }
                if (failures != failuresBefore) {
                    return block;
                }
                block = sharedLinks.put(block, System.nanoTime() - start);
            }
            recentBlocks[slot] = block;
            return block;
        }

        @Override
        public GeneratorBounds at(int group, double xx, double zz) {
            try {
                double sampleX = integerCoordinates ? (int) xx : xx;
                double sampleZ = integerCoordinates ? (int) zz : zz;
                Object known = sampleCache.get(sampleX, sampleZ);
                SharedBoundsBiomes missedShared = null;
                if (known == null && sharedBiomes != null) {
                    known = sharedBiomes.get((int) sampleX, (int) sampleZ);
                    if (known != null) {
                        sampleCache.put(sampleX, sampleZ, known);
                    } else {
                        missedShared = sharedBiomes;
                    }
                }
                if (known instanceof IrisBiome biome) {
                    return bounds(group, biome);
                }
                long start = System.nanoTime();
                ChunkBakeCache.enterSparse();
                try {
                    return sample(group, known, xx, zz, this);
                } finally {
                    ChunkBakeCache.exitSparse();
                    if (missedShared != null) {
                        missedShared.missed(System.nanoTime() - start);
                    }
                }
            } catch (Throwable e) {
                return failed(xx, zz, e);
            }
        }

        private GeneratorBounds failed(double x, double z, Throwable e) {
            GenerationFailures.rethrowEngineFailure(e);
            failures++;
            long now = System.currentTimeMillis();
            long last = lastBoundsFailureLog.get();
            // The five second gate keeps this off the hot path; the once key keeps it out of a log
            // scan for the rest of the generation, where the same cause repeats for every column.
            if (now - last >= 5000L && lastBoundsFailureLog.compareAndSet(last, now)
                    && IrisLogging.warnOnce("biome-bounds:" + e.getClass().getName() + ":" + e.getMessage(),
                    "Failed to sample interpolated biome bounds at " + x + " " + z + ", flattening height to zero: " + e.getClass().getSimpleName() + ": " + e.getMessage())) {
                IrisLogging.reportError(e);
            }
            return GeneratorBounds.NONE;
        }

        private GeneratorBounds sample(int group, Object known, double xx, double zz, RegionLinks.Memory memory) {
            double x = integerCoordinates ? (int) xx : xx;
            double z = integerCoordinates ? (int) zz : zz;
            return regional == null ? bounds(group, memory.remember(x, z, complex.baseBiomeStream.get(xx, zz)))
                    : regionalBounds(group, known, x, z, memory);
        }

        /** The points of a block are asked for once, so nothing keeps their biomes. */
        private <T> T pass(double x, double z, T sample) {
            return sample;
        }

        private GeneratorBounds regionalBounds(int group, Object known, double x, double z, RegionLinks.Memory memory) {
            RegionBounds.Pick pick = known instanceof RegionBounds.Pick picked ? picked : null;
            IrisRegion region = pick != null ? pick.region() : known instanceof IrisRegion cached ? cached : null;
            if (region == null) {
                IrisBiome baked = bakedBiomes.baked((int) x, (int) z);
                if (baked != null) {
                    return bounds(group, memory.remember(x, z, baked));
                }
                region = memory.remember(x, z, complex.contextRegionStream.get(x, z));
            }
            return regional.at(group, region, pick, x, z, memory);
        }

        private GeneratorBounds bounds(int group, IrisBiome biome) {
            return complex.terrainGenerators.links(group, biome);
        }

        @Override
        public <T> T remember(double x, double z, T sample) {
            if (sharedBiomes != null) {
                sharedBiomes.put((int) x, (int) z, sample);
            }
            sampleCache.put(x, z, sample);
            return sample;
        }
    }

    /**
     * Bounded biome memo keyed on the packed coordinate bits, replacing a linear scan that was
     * quadratic in the number of columns a wide starcast touches. Single threaded by contract.
     * The arrays wait for the first put, because a round blend on the grid stores nothing here.
     */
    private static final class CoordinateBiomeCache {
        private final int mask;
        private long[] xBits;
        private long[] zBits;
        private Object[] values;

        private CoordinateBiomeCache(int capacity) {
            mask = capacity - 1;
        }

        private void clear() {
            if (values != null) {
                Arrays.fill(values, null);
            }
        }

        private Object get(double x, double z) {
            if (values == null) {
                return null;
            }
            long xb = Double.doubleToLongBits(x);
            long zb = Double.doubleToLongBits(z);
            int slot = mix(xb, zb) & mask;
            return xBits[slot] == xb && zBits[slot] == zb ? values[slot] : null;
        }

        private void put(double x, double z, Object sample) {
            if (values == null) {
                xBits = new long[mask + 1];
                zBits = new long[mask + 1];
                values = new Object[mask + 1];
            }
            long xb = Double.doubleToLongBits(x);
            long zb = Double.doubleToLongBits(z);
            int slot = mix(xb, zb) & mask;
            xBits[slot] = xb;
            zBits[slot] = zb;
            values[slot] = sample;
        }

        private int mix(long xb, long zb) {
            long hash = xb * 0x9E3779B97F4A7C15L;
            hash ^= Long.rotateLeft(zb * 0xC2B2AE3D27D4EB4FL, 32);
            hash ^= (hash >>> 33);
            hash *= 0xff51afd7ed558ccdL;
            hash ^= (hash >>> 33);
            return (int) hash;
        }
    }

    private LandmarkPlanner.Terrain landmarkProbes(int minimumY) {
        return new LandmarkPlanner.Terrain() {
            @Override
            public double height(int x, int z) {
                return minimumY + naturalHeightStream.getDouble(x, z);
            }

            @Override
            public String biome(int x, int z) {
                return naturalTrueBiomeStream.get(x, z).getLoadKey();
            }

            @Override
            public boolean allows(int x, int z, int radius) {
                return allowsNewGenerationFootprint(x - radius, z - radius, x + radius, z + radius);
            }
        };
    }

    public void close() {
        try {
            if (landmarkTerrain != null) {
                landmarkTerrain.close();
            }
            if (terrainTransform != null) {
                terrainTransform.close();
            }
            hydrologyRuntime.close();
        } finally {
            if (compute != null) {
                compute.close();
            }
        }
        if (land != null) {
            land.close();
            landRegions.close();
        }
        if (terrain3D != null) {
            terrain3D.clear();
        }
        bakeCache.clear();
        if (transitionDisplacement != null) {
            transitionDisplacement.clear();
        }
        MemoryBudget budget = MemoryBudget.get();
        budget.unregister(bakeCache.participant());
        if (roundLinks != null) {
            budget.unregister(roundLinks.participant());
        }
        for (Object cached : new Object[]{settledWater, naturalSlopeStream, waterHeadStream, heightFluidStream, sharedBaseHeights,
                sharedBoundsBiomes}) {
            if (cached instanceof MemoryBudget.Participant participant) {
                budget.unregister(participant);
            }
        }
    }
}
