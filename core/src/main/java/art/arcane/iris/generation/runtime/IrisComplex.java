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
import art.arcane.iris.generation.bake.TerrainProgram;
import art.arcane.iris.generation.noise.TerrainBatchScratch;
import art.arcane.iris.generation.stream.BakedDoubleStream;
import art.arcane.iris.generation.stream.BakedHeightStream;
import art.arcane.iris.generation.stream.BakedStream;
import art.arcane.iris.generation.stream.GenerationStreams;
import art.arcane.iris.generation.stream.RarityStream;
import art.arcane.iris.generation.stream.CachedStream2D;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.stream.WeightedStream;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.subterrain.SubterrainRasterizer;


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
import art.arcane.iris.generation.hydrology.raster.BankPaint;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.FluidSeams;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.image.IrisImageMapApplication;
import art.arcane.iris.generation.image.IrisImageMapRuntime;
import art.arcane.iris.generation.image.LandmarkPlanner;
import art.arcane.iris.generation.mantle.ObjectContinuationBundle;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.pack.value.IrisRaritySelection;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.terrain.ContinentGenerator;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.terrain.transform.TerrainTransformRegistry;
import art.arcane.iris.generation.terrain.transform.TerrainTransformRuntime;
import art.arcane.iris.generation.terrain.transform.TerrainTransformer;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.RegionSelection;
import art.arcane.iris.generation.noise.IrisShapedGeneratorStyle;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.generation.terrain.Terrain3DRuntime;
import art.arcane.iris.generation.terrain.ProceduralTerrainHeightSampler;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.interpolation.IrisInterpolation;
import art.arcane.volmlib.util.interpolation.RoundSamples;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import lombok.AccessLevel;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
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
import java.util.function.BiFunction;

@Data
@EqualsAndHashCode(exclude = {"data", "boundsSampler", "sharedCornerBounds", "sharedBaseHeights", "sharedBoundsBiomes", "regionBounds", "contextRegionStream", "terrainProgram", "bakeCache", "regionSource", "baseBiomeSource", "caveSource", "rockSource", "fluidSource", "childStyleSeed", "inferredByType", "naturalHeightSource", "naturalTrueBiomeSource", "trueBiomeSource", "terrainGenerators", "inferredBiomeStreams", "imageMapRuntime", "terrainEngine", "terrain3D", "hydrologyRuntime", "shoreBiomes", "waterVegetation", "effectiveChunks", "biomeLineages"})
@ToString(exclude = {"data", "boundsSampler", "sharedCornerBounds", "sharedBaseHeights", "sharedBoundsBiomes", "regionBounds", "contextRegionStream", "terrainProgram", "bakeCache", "regionSource", "baseBiomeSource", "caveSource", "rockSource", "fluidSource", "childStyleSeed", "inferredByType", "naturalHeightSource", "naturalTrueBiomeSource", "trueBiomeSource", "terrainGenerators", "inferredBiomeStreams", "imageMapRuntime", "terrainEngine", "terrain3D", "hydrologyRuntime", "shoreBiomes", "waterVegetation", "effectiveChunks", "biomeLineages"})
public class IrisComplex implements DataProvider {
    private static final long NEGATIVE_ZERO_BITS = Double.doubleToRawLongBits(-0D);
    private static final AtomicLong lastBoundsFailureLog = new AtomicLong(0L);
    private static final int BEACH_HEIGHT = 3;
    /** Holds an area of about 1450 by 1450 blocks at the 4-block grid, in at most some 30 MB. */
    private static final int SHARED_CORNER_BOUNDS_CAPACITY = 1 << 17;
    /** The slope streams measure the rise across a run of this many blocks, so gradient is slope over run. */
    private static final double SLOPE_RUN = 3D;
    /** A sheer coast would let shoreMinimumWidth buy unbounded height, so the shore band stops climbing here. */
    private static final double MAX_SHORE_BAND_GRADIENT = 3D;
    private static final double SEAM_DAM_REACH = GenerationBlend.newEpochWeight(1D, TransitionDisplacementField.SEAM_BLEND_WIDTH);
    private static final int CONTAINMENT_DISTANCE = 2;
    static final double SHORE_NOISE_LOWEST = -0.5D;
    static final double SHORE_NOISE_HIGHEST = 1.5D;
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
    private final transient ThreadSlots<BoundsSampler> boundsSampler = new ThreadSlots<>(BoundsSampler::new);
    @Getter(AccessLevel.NONE)
    private final transient ThreadSlots<EffectiveWater.Chunks> effectiveChunks = new ThreadSlots<>(() -> new EffectiveWater.Chunks(false));
    @Getter(AccessLevel.NONE)
    private final int biomeBoundsSamplingStep;
    private transient volatile SharedCornerBounds sharedCornerBounds;
    private transient volatile SharedBaseHeights sharedBaseHeights;
    private transient volatile SharedBoundsBiomes sharedBoundsBiomes;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private transient volatile TerrainProgram terrainProgram;
    @Getter(AccessLevel.NONE)
    private final transient ChunkBakeCache bakeCache;
    @Getter(AccessLevel.NONE)
    private final transient long childStyleSeed;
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
    private final transient Map<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> inferredBiomeStreams;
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
    @Getter(AccessLevel.NONE)
    private final ProceduralTerrainHeightSampler proceduralTerrainHeight;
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
    private ProceduralStream<Double> overlayStream;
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
    private final transient RegionBounds regionBounds;
    @Getter(AccessLevel.NONE)
    private final transient ProceduralStream<IrisRegion> contextRegionStream;
    private Set<IrisBiome> generatorBiomes;
    @Setter(AccessLevel.NONE)
    private final transient HydrologyRuntime hydrologyRuntime;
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
    private final transient BiomePickFields biomePickFields;
    // Copy-on-write: reads happen per column on every burst thread; the synchronizedMap
    // monitor was taken on every HIT. Writes are once per biome and bounded, so a fresh map
    // per insert is cheap. Identity keying is load-bearing (IrisBiome is mutable/value-hashed).
    private volatile IdentityHashMap<IrisBiome, ChildSelectionPlan> childSelectionPlans = new IdentityHashMap<>();
    private final Object childSelectionPlanLock = new Object();

    public IrisComplex(Engine engine) {
        this(engine, false, null);
    }

    public IrisComplex(Engine engine, boolean simple) {
        this(engine, simple, null);
    }

    public IrisComplex(Engine engine, TransitionGenerationPlan transitionGenerationPlan) {
        this(engine, false, transitionGenerationPlan);
    }

    @Getter(AccessLevel.NONE)
    private final transient IrisComplex landmarkTerrain;

    IrisComplex(Engine engine, boolean simple, TransitionGenerationPlan transitionGenerationPlan) {
        this(engine, transitionGenerationPlan, null);
    }

    private IrisComplex(Engine engine, TransitionGenerationPlan transitionGenerationPlan, IrisImageMapRuntime fixedMaps) {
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
        biomeBoundsSamplingStep = engine.getDimension().getBiomeBoundsSamplingStep();
        this.transitionGenerationPlan = transitionGenerationPlan;
        IrisBiome emptyBiome = new IrisBiome().setInferredType(InferredType.CAVE);
        UUID focusUUID = UUID.nameUUIDFromBytes("focus".getBytes());
        this.rng = new RNG(engine.getSeedManager().getComplex());
        childStyleSeed = IrisBiome.childStyleSeed(rng, 123);
        this.data = engine.getData();
        this.packRuntime = PackRuntime.of(engine, data);
        biomePickFields = new BiomePickFields(engine.getDimension(), packRuntime, rng);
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
                generatorBiomes.addAll(cell.region().getNaturalBiomes(this));
                generatorBiomes.add(cell.biome());
            }
        } else if (focusRegion != null) {
            prepareInferredBiomes(focusRegion, preparedRegions);
            generatorBiomes.addAll(focusRegion.getNaturalBiomes(this));
        } else {
            engine.getDimension().getRegionKeys().forEach(regionKey -> {
                IrisRegion region = data.getRegionLoader().load(regionKey);
                if (region == null || region.isCompatExcluded()) {
                    return;
                }
                prepareInferredBiomes(region, preparedRegions);
                generatorBiomes.addAll(region.getNaturalBiomes(this));
            });
            for (IrisRegion region : imageMapRuntime.getMappedRegions()) {
                prepareInferredBiomes(region, preparedRegions);
                generatorBiomes.addAll(region.getNaturalBiomes(this));
            }
            generatorBiomes.addAll(imageMapRuntime.getMappedBiomes());
        }
        reuseNaturalBaseBiome = hasFixedNaturalBiomeNoise(engine.getDimension(), generatorBiomes);
        inferredBiomeStreams = compileInferredBiomeStreams(
                preparedRegions,
                (region, inferredType) -> compileInferredBiomeStream(region, inferredType, emptyBiome)
        );
        terrainGenerators = TerrainGenerators.compile(baseBiomes(preparedRegions), this);
        regionBounds = focusedBiomes == null && !imageMapRuntime.has(IrisImageMapApplication.BIOME)
                ? RegionBounds.compile(preparedRegions, terrainGenerators.groups(), new BoundsReach(), terrainGenerators::links)
                : null;
        chunkHeightBatch = engine.getDimension().getTerrainSamplingStep() == 1 && !buffetActive;
        heightBatch = heightBatchSupported(engine.getDimension());
        KList<IrisShapedGeneratorStyle> overlayNoise = engine.getDimension().getOverlayNoise();
        overlayStream = overlayNoise.isEmpty()
                ? ProceduralStream.ofDouble((x, z) -> 0.0D)
                : ProceduralStream.ofDouble((x, z) -> {
            double value = 0D;

            for (IrisShapedGeneratorStyle style : overlayNoise) {
                value += style.get(rng, packRuntime, x, z);
            }

            return value;
        });
        bakeCache = new ChunkBakeCache(new BakeSource());
        budgeted(bakeCache.participant());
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
        contextRegionStream = fixedMaps != null ? regionStream : GenerationStreams.contextInjecting(regionStream, engine, (c, x, z) -> c.getRegion().get(x, z));
        caveSource = contextRegionStream
                .convert((r) -> createInferredBiomeStream(r, InferredType.CAVE))
                .convertAware2D((stream, x, z) -> implode(stream.get(x, z), x, z));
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
                        (x, y, z) -> implode(inferredByType.get(baseTypeStream.get(x, y, z)).get(x, z), x, z),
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
        proceduralTerrainHeight = new ProceduralTerrainHeightSampler(
                this::proceduralHeight,
                engine.getDimension().getTerrainSamplingStep());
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
                new Terrain3DRuntime.Sources(
                        (x, z) -> baseTerrainHeightStream.getDouble(x, z),
                        this::sampleTerrain3DBiome),
                new Terrain3DRuntime.Options(engine.getSeedManager().getTerrain(), engine.getHeight(),
                        fluidHeight, packRuntime, terrain3DEnabled));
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
        hydrologyRuntime.prepareAhead(chunkX, chunkZ);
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
        Arrays.fill(values, 0, size, 0D);
        scratch.columns.begin(terrainGenerators.size());
        for (int index = 0; index < size; index++) {
            columnBounds(scratch, xs[index], zs[index]);
            scratch.columns.add(index, scratch.column);
        }
        long evaluations = scratch.columns.addHeights(terrainProgram(), scratch.noise, xs, zs, values);
        for (int index = 0; index < size; index++) {
            values[index] = finishBaseHeight(xs[index], zs[index], values[index]);
        }
        return evaluations;
    }

    public void sampleHydrologyHeights(int[] xs, int[] zs, int from, int to, boolean baseOnly, double[] heights) {
        int count = to - from;
        if (count <= 0) {
            return;
        }
        if (!heightBatch) {
            ProceduralStream<Double> stream = baseOnly ? baseTerrainHeightStream : naturalHeightStream;
            for (int index = 0; index < count; index++) {
                heights[index] = stream.getDouble(xs[from + index], zs[from + index]);
            }
            return;
        }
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
        if (baseOnly || terrain3D == null && transitionDisplacement == null) {
            return;
        }
        for (int index = 0; index < count; index++) {
            heights[index] = naturalHeightStream.getDouble(xs[from + index], zs[from + index]);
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

    private double finishBaseHeight(double x, double z, double interpolated) {
        double height = Math.max(Math.min(interpolated + fluidHeight + overlayStream.get(x, z), terrainEngine.getHeight()), 0);
        return imageMapRuntime.sampleTerrainHeight(x, z, height);
    }

    private TerrainProgram terrainProgram() {
        TerrainProgram program = terrainProgram;
        if (program == null) {
            synchronized (this) {
                program = terrainProgram;
                if (program == null) {
                    program = TerrainProgram.compile(packRuntime, terrainGenerators.generators(), terrainEngine.getSeedManager().getHeight() + 239945);
                    terrainProgram = program;
                }
            }
        }
        return program;
    }

    private IrisBiome proceduralBaseBiome(double x, double z) {
        return implode(inferredByType.get(baseTypeStream.get(x, z)).get(x, z), x, z);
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

    private double sampleUnblendedNaturalTerrainHeight(double x, double z) {
        if (!memoColumn(x) || !memoColumn(z)) {
            return imageMapRuntime.sampleTerrainHeight(x, z, proceduralTerrainHeight.sample(x, z));
        }
        SharedBaseHeights memo = sharedBaseHeights();
        double known = memo.get((int) x, (int) z);
        if (!Double.isNaN(known)) {
            return known;
        }
        long start = System.nanoTime();
        double height = imageMapRuntime.sampleTerrainHeight(x, z, proceduralTerrainHeight.sample(x, z));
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

    private ProceduralStream<IrisBiome> createInferredBiomeStream(
            IrisRegion region,
            InferredType inferredType
    ) {
        return preparedInferredBiomeStream(inferredBiomeStreams, region, inferredType);
    }

    private ProceduralStream<IrisBiome> compileInferredBiomeStream(
            IrisRegion region,
            InferredType inferredType,
            IrisBiome emptyBiome
    ) {
        ProceduralStream<Double> noise = biomePickNoiseStream(region, inferredType);
        if (region.hasWeightedBiomes(inferredType)) {
            var entries = region.getWeightedBiomes(data, inferredType);
            if (inferredType == InferredType.LAND) {
                requireLandBiomes(region, entries);
            } else if (entries.isEmpty() && inferredType != InferredType.CAVE) {
                return NO_BIOMES;
            }
            ProceduralStream<IrisBiome> weighted = new WeightedStream<>(noise, entries);
            return inferredType == InferredType.CAVE ? weighted.onNull(emptyBiome) : weighted;
        }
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
    static <T> KList<T> requireLandBiomes(IrisRegion region, KList<T> landBiomes) {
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

    private static KList<String> biomeKeys(IrisRegion region, InferredType inferredType) {
        return region.getBiomeKeys(inferredType);
    }

    /**
     * The noise that picks one of the region's biomes of this type, before rarity splits it. Image maps and the
     * studio biome buffet bypass it.
     */
    public ProceduralStream<Double> biomePickNoiseStream(IrisRegion region, InferredType inferredType) {
        return biomePickFields.get(region, inferredType);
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
        for (IrisRegion region : data.getRegionLoader().loadAll(terrainEngine.getDimension().getRegionKeys())) {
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
        return new BiomePick(implode(createInferredBiomeStream(region, type).get(x, z), x, z), type);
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
        IrisBiome surface = resolveSurfaceBiome(heightStream.getDouble(x, z), base.biome(), region, x, z, fluidHeight,
                createInferredBiomeStream(region, InferredType.LAND),
                createInferredBiomeStream(region, InferredType.SEA),
                createInferredBiomeStream(region, InferredType.SHORE),
                shoreSlopeStream);
        return surface == base.biome() ? base : new BiomePick(implode(surface, x, z), surface.getInferredType());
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

    public double sampleProceduralTerrainHeight(double worldX, double worldZ) {
        return proceduralTerrainHeight.sample(worldX, worldZ);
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

    /** Every biome {@link #getTrueBiomeStream} may answer with here, whatever rivers come by; none of them are planned for it. */
    public KList<IrisBiome> possibleTrueBiomes(int x, int z) {
        IrisBiome base = baseBiomeStream.get(x, z);
        if (focusedBiomeAt(x, z) != null) {
            return new KList<>(base);
        }
        KList<IrisBiome> possible = new KList<>();
        IrisRegion region = regionStream.get(x, z);
        if (shoreBands && !wetland(base)) {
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

    private void addPossible(KList<IrisBiome> possible, IrisBiome biome, int x, int z) {
        if (biome != null) {
            possible.add(implode(biome, x, z));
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
        if (!shoreBands || wetland(baseBiomeStream.get(x, z))) {
            return null;
        }
        IrisBiome shore = shoreBiomes.select(baseBiomeLineage(blockX, blockZ), regionStream.get(x, z), blockX, blockZ, distance);
        return shore == null ? null : implode(shore, x, z);
    }

    private IrisBiome fixBiomeType(double height, IrisBiome biome, IrisRegion region, double x, double z, double fluidHeight) {
        IrisBiome resolved = resolveSurfaceBiome(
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
        return resolved == biome ? biome : implode(resolved, x, z);
    }

    /**
     * The highest column the shore band still covers. Shore height alone is a vertical window, so a steep
     * coast gets a beach only a fraction of a block wide; shoreMinimumWidth trades the local gradient back into
     * height so the beach keeps that width across the ground. Zero width never reads the slope, and neither
     * does a column that is already inside the vertical window or too high for any widening to reach.
     */
    static double shoreBandTop(
            double height,
            IrisRegion region,
            double x,
            double z,
            double fluidHeight,
            ProceduralStream<Double> shoreSlopes
    ) {
        double bandTop = fluidHeight + region.getShoreHeight(x, z);
        double shoreMinimumWidth = region.getShoreMinimumWidth();

        if (shoreMinimumWidth <= 0
                || height <= bandTop
                || height < fluidHeight - 1
                || height > bandTop + shoreMinimumWidth * MAX_SHORE_BAND_GRADIENT) {
            return bandTop;
        }

        return bandTop + shoreMinimumWidth * Math.min(shoreSlopes.getDouble(x, z) / SLOPE_RUN, MAX_SHORE_BAND_GRADIENT);
    }

    static boolean aboveShoreBand(
            double height,
            IrisRegion region,
            double x,
            double z,
            double fluidHeight,
            ProceduralStream<Double> shoreSlopes
    ) {
        if (region.getShoreMinimumWidth() <= 0) {
            double minimum = region.getShoreHeightMin();
            double maximum = region.getShoreHeightMax();
            double lowestTop = fluidHeight + shoreHeightAt(minimum, maximum, SHORE_NOISE_LOWEST);
            double highestTop = fluidHeight + shoreHeightAt(minimum, maximum, SHORE_NOISE_HIGHEST);
            if (height > Math.max(lowestTop, highestTop)) {
                return true;
            }
            if (height <= Math.min(lowestTop, highestTop)) {
                return false;
            }
        }
        return height > shoreBandTop(height, region, x, z, fluidHeight, shoreSlopes);
    }

    private static double shoreHeightAt(double minimum, double maximum, double noise) {
        return minimum == maximum ? minimum : IrisInterpolation.lerp(minimum, maximum, noise);
    }

    static IrisBiome resolveSurfaceBiome(
            double height,
            IrisBiome biome,
            IrisRegion region,
            double x,
            double z,
            double fluidHeight,
            ProceduralStream<IrisBiome> landBiomes,
            ProceduralStream<IrisBiome> seaBiomes,
            ProceduralStream<IrisBiome> shoreBiomes,
            ProceduralStream<Double> shoreSlopes
    ) {
        if (biome == null || region == null) {
            return biome;
        }

        if (wetland(biome) && !belowFloor(height, fluidHeight, biome.getSurfaceFloorOffset())) {
            return biome;
        }

        if (height >= fluidHeight - 1 && !biome.isShore()) {
            if (!aboveShoreBand(height, region, x, z, fluidHeight, shoreSlopes)) {
                return convertedOrKept(shoreBiomes.get(x, z), biome);
            }
            if (!biome.isLand()) {
                return landBiomes.get(x, z);
            }
        } else if (!biome.isLand() && aboveShoreBand(height, region, x, z, fluidHeight, shoreSlopes)) {
            return landBiomes.get(x, z);
        }

        if (height < fluidHeight && !biome.isAquatic()) {
            return convertedOrKept(seaBiomes.get(x, z), biome);
        }

        if (height == fluidHeight && !biome.isShore()) {
            return convertedOrKept(shoreBiomes.get(x, z), biome);
        }

        return biome;
    }

    /**
     * A land biome whose generators reach below fluid height, such as a swamp. Its own range is its surface: no
     * shore or sea swap above its floor. Below the floor the column is only that deep through blending.
     */
    static boolean wetland(IrisBiome biome) {
        return biome.isLand() && biome.getSurfaceFloorOffset() < 0;
    }

    // The terrain actuator tops a column at Math.round(height), so the floor compares that block, not the raw height.
    private static boolean belowFloor(double height, double fluidHeight, int floor) {
        return Math.round(height) < fluidHeight + floor;
    }

    /**
     * A wetland column below its own surface floor that still carries the wetland, because the region lists no sea
     * biome to turn it into or inland water held it. Its surface content ends there: no land objects and no land
     * surface decorators, only the sea floor and sea surface decoration a submerged land column gets.
     */
    static boolean belowSurfaceFloor(double height, IrisBiome biome, double fluidHeight) {
        return biome != null && wetland(biome) && belowFloor(height, fluidHeight, biome.getSurfaceFloorOffset());
    }

    public boolean belowSurfaceFloor(int x, int z) {
        if (focusedBiomeAt(x, z) != null) {
            return false;
        }
        return belowSurfaceFloor(heightStream.getDouble(x, z), trueBiomeStream.get(x, z),
                transitionFluidHeight(x, z, fluidHeight));
    }

    // A null conversion comes from NO_BIOMES: the region lists no biomes of that type, so the column keeps its own.
    private static IrisBiome convertedOrKept(IrisBiome converted, IrisBiome biome) {
        return converted == null ? biome : converted;
    }

    private double proceduralHeight(double x, double z) {
        HeightScratch scratch = HeightScratch.POOL.borrow();
        double height;
        try {
            columnBounds(scratch, x, z);
            height = scratch.column.height(terrainProgram(), scratch.noise, x, z);
        } finally {
            HeightScratch.POOL.release(scratch);
        }
        return Math.max(Math.min(height + fluidHeight + overlayStream.get(x, z), terrainEngine.getHeight()), 0);
    }

    private void columnBounds(HeightScratch scratch, double x, double z) {
        ColumnBounds column = scratch.column;
        if (biomeBuffet != null && !biomeBuffet.cells().isEmpty()) {
            IrisBiome biome = focusedBiomeAt(x, z);
            column.clear();
            for (int group = 0; group < terrainGenerators.groups(); group++) {
                column.append(terrainGenerators.links(group, biome));
            }
            return;
        }
        int grid = biomeBoundsSamplingStep;
        int gx = ((int) Math.floor(x)) & -grid;
        int gz = ((int) Math.floor(z)) & -grid;
        double fx = (x - gx) / grid;
        double fz = (z - gz) / grid;
        GeneratorBounds northWest = cornerBounds(scratch.blend, gx, gz);
        GeneratorBounds northEast = fx == 0D ? northWest : cornerBounds(scratch.blend, gx + grid, gz);
        GeneratorBounds southWest = fz == 0D ? northWest : cornerBounds(scratch.blend, gx, gz + grid);
        GeneratorBounds southEast = fz == 0D ? northEast : fx == 0D ? southWest : cornerBounds(scratch.blend, gx + grid, gz + grid);
        column.blend(northWest, northEast, southWest, southEast, fx, fz);
    }

    private GeneratorBounds cornerBounds(BoundsBlend blend, int gx, int gz) {
        SharedCornerBounds shared = sharedCornerBounds();
        GeneratorBounds known = shared.get(gx, gz);
        if (known != null) {
            return known;
        }
        if (GenerationCounter.ENABLED) {
            GenerationCounter.CORNER_STARCASTS.add(terrainGenerators.groups());
        }
        GeneratorBounds bounds = sampleBounds(blend, gx, gz);
        // A corner that is not finite is a passing sampling fault, so the next sample computes it again.
        if (bounds.finite()) {
            shared.put(gx, gz, bounds);
        }
        return bounds;
    }

    private GeneratorBounds sampleBounds(BoundsBlend blend, double x, double z) {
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

    /** Coarse bounds allocate their shared table on the first corner sample. */
    private SharedCornerBounds sharedCornerBounds() {
        SharedCornerBounds shared = sharedCornerBounds;
        if (shared == null) {
            synchronized (this) {
                shared = sharedCornerBounds;
                if (shared == null) {
                    shared = new SharedCornerBounds(SHARED_CORNER_BOUNDS_CAPACITY);
                    sharedCornerBounds = shared;
                }
            }
        }
        return shared;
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

    private void prepareInferredBiomes(IrisRegion region, KList<IrisRegion> preparedRegions) {
        loadInferredBiomes(region.getLandBiomeKeys(), InferredType.LAND);
        loadInferredBiomes(region.getCaveBiomeKeys(), InferredType.CAVE);
        loadInferredBiomes(region.getSeaBiomeKeys(), InferredType.SEA);
        loadInferredBiomes(region.getShoreBiomeKeys(), InferredType.SHORE);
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

    private Collection<IrisBiome> baseBiomes(KList<IrisRegion> regions) {
        if (biomeBuffet != null && !biomeBuffet.cells().isEmpty()) {
            return biomeBuffet.cells().stream().map(BiomeBuffetLayout.Cell::biome).toList();
        }
        return focusBiome == null ? baseCapableBiomes(regions) : List.of(focusBiome);
    }

    private Collection<IrisBiome> baseCapableBiomes(KList<IrisRegion> regions) {
        Set<IrisBiome> reached = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<IrisBiome> pending = new ArrayDeque<>();
        for (IrisRegion region : regions) {
            pending.addAll(loadInferredBiomes(region.getLandBiomeKeys(), InferredType.LAND));
            pending.addAll(loadInferredBiomes(region.getSeaBiomeKeys(), InferredType.SEA));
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

    private IrisBiome implode(IrisBiome b, double x, double z) {
        if (b.getChildren().isEmpty()) {
            return b;
        }

        return implode(b, x, z, IrisBiome.CHILD_HOPS - 1);
    }

    private IrisBiome implode(IrisBiome b, double x, double z, int max) {
        if (max < 0) {
            return b;
        }

        if (b.getChildren().isEmpty()) {
            return b;
        }

        IrisBiome biome = pickChild(b, x, z);
        if (biome == b && hasFixedNoise(b.getChildStyle())) {
            return biome;
        }
        return implode(biome, x, z, max - 1);
    }

    private IrisBiome pickChild(IrisBiome parent, double x, double z) {
        CNG childCell = parent.getChildrenGenerator(packRuntime, childStyleSeed, parent.getChildShrinkFactor());
        return resolveChildSelectionPlan(parent).select(childCell, x, z).withInferredType(parent.getInferredType());
    }

    private List<IrisBiome> childLineage(IrisBiome biome, int x, int z) {
        IrisBiome[] rootFirst = new IrisBiome[IrisBiome.CHILD_HOPS + 1];
        IrisBiome current = inferredByType.get(baseTypeStream.get(x, z)).get(x, z);
        rootFirst[0] = current;
        int size = 1;
        for (int hop = 0; hop < IrisBiome.CHILD_HOPS && !current.getChildren().isEmpty(); hop++) {
            IrisBiome picked = pickChild(current, x, z);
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
        if (!hasFixedNoise(dimension.getRegionStyle()) || !hasFixedNoise(dimension.getContinentalStyle())
                || !hasFixedNoise(dimension.getLandBiomeStyle()) || !hasFixedNoise(dimension.getSeaBiomeStyle())) {
            return false;
        }
        for (IrisBiome biome : biomes) {
            if (!biome.getChildren().isEmpty() && !hasFixedNoise(biome.getChildStyle())) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasFixedNoise(IrisGeneratorStyle style) {
        for (IrisGeneratorStyle current = style; current != null; current = current.getFracture()) {
            if (current.getExpression() != null) {
                return false;
            }
        }
        return true;
    }

    private ChildSelectionPlan resolveChildSelectionPlan(IrisBiome biome) {
        ChildSelectionPlan cachedPlan = childSelectionPlans.get(biome);
        if (cachedPlan != null) {
            return cachedPlan;
        }

        synchronized (childSelectionPlanLock) {
            ChildSelectionPlan synchronizedPlan = childSelectionPlans.get(biome);
            if (synchronizedPlan != null) {
                return synchronizedPlan;
            }

            ChildSelectionPlan createdPlan = ChildSelectionPlan.of(biome, this);
            IdentityHashMap<IrisBiome, ChildSelectionPlan> next = new IdentityHashMap<>(childSelectionPlans);
            next.put(biome, createdPlan);
            childSelectionPlans = next;
            return createdPlan;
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

    /**
     * Reusable per-thread source of the ranges around a place. {@link #bind} keeps the biome samples of the previous
     * pass while the biome stream stays the same.
     * <p>
     * Single threaded and non reentrant by contract, matching the thread local sample caches in
     * IrisInterpolation that this source is invoked through. If a nested pass ever does appear,
     * {@link #isInUse()} makes the caller fall back to a freshly allocated sampler.
     */
    private static final class BoundsSampler implements BoundsBlend.Links {
        private final CoordinateBiomeCache sampleCache = new CoordinateBiomeCache(4096);
        private RoundLinks roundLinks;
        private WeakReference<ProceduralStream<IrisBiome>> sampleSource = new WeakReference<>(null);
        private IrisComplex complex;
        private SharedBoundsBiomes sharedBiomes;
        private BakedStream<IrisBiome> bakedBiomes;
        private RegionBounds regional;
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
            this.bakedBiomes = complex.regionBounds != null && complex.baseBiomeStream instanceof BakedStream<IrisBiome> baked
                    ? baked : null;
            this.regional = bakedBiomes == null ? null : complex.regionBounds;
            this.inUse = true;
            if (sampleSource.get() != complex.baseBiomeStream) {
                sampleCache.clear();
                // The sampler belongs to one complex, whose generators are final, so only the stream can change.
                roundLinks = null;
                sampleSource = new WeakReference<>(complex.baseBiomeStream);
            }
        }

        private void release() {
            complex = null;
            sharedBiomes = null;
            bakedBiomes = null;
            regional = null;
            inUse = false;
        }

        @Override
        public GeneratorBounds at(int group, RoundSamples points, int index) {
            if (roundLinks == null) {
                roundLinks = new RoundLinks(complex.terrainGenerators.groups());
            }
            long cell = points.cell(index);
            GeneratorBounds known = roundLinks.get(group, cell);
            if (known != null) {
                return known;
            }
            int failuresBefore = failures;
            GeneratorBounds found = at(group, points.x(index), points.z(index));
            if (failures == failuresBefore) {
                roundLinks.put(group, cell, found);
            }
            return found;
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
                    return regional == null ? bounds(group, remember(sampleX, sampleZ, complex.baseBiomeStream.get(xx, zz)))
                            : regionalBounds(group, known, sampleX, sampleZ);
                } finally {
                    ChunkBakeCache.exitSparse();
                    if (missedShared != null) {
                        missedShared.missed(System.nanoTime() - start);
                    }
                }
            } catch (Throwable e) {
                GenerationFailures.rethrowEngineFailure(e);
                failures++;
                long now = System.currentTimeMillis();
                long last = lastBoundsFailureLog.get();
                // The five second gate keeps this off the hot path; the once key keeps it out of a log
                // scan for the rest of the generation, where the same cause repeats for every column.
                if (now - last >= 5000L && lastBoundsFailureLog.compareAndSet(last, now)
                        && IrisLogging.warnOnce("biome-bounds:" + e.getClass().getName() + ":" + e.getMessage(),
                        "Failed to sample interpolated biome bounds at " + xx + " " + zz + ", flattening height to zero: " + e.getClass().getSimpleName() + ": " + e.getMessage())) {
                    IrisLogging.reportError(e);
                }
            }

            return GeneratorBounds.NONE;
        }

        private GeneratorBounds regionalBounds(int group, Object known, double x, double z) {
            RegionBounds.Pick pick = known instanceof RegionBounds.Pick picked ? picked : null;
            IrisRegion region = pick != null ? pick.region() : known instanceof IrisRegion cached ? cached : null;
            if (region == null) {
                IrisBiome baked = bakedBiomes.baked((int) x, (int) z);
                if (baked != null) {
                    return bounds(group, remember(x, z, baked));
                }
                region = remember(x, z, complex.contextRegionStream.get(x, z));
            }
            RegionBounds.Constants constants = regional.of(region);
            GeneratorBounds constant = constants == null ? null : constants.any(group);
            if (constant != null) {
                return constant;
            }
            InferredType type = pick != null ? pick.type() : complex.baseTypeIn(region, x, z);
            constant = constants == null ? null : constants.typed(type, group);
            if (constant != null) {
                return constant;
            }
            IrisBiome picked = pick != null ? pick.biome() : complex.createInferredBiomeStream(region, type).get(x, z);
            constant = regional.pick(picked, group);
            if (constant != null) {
                if (pick == null) {
                    remember(x, z, new RegionBounds.Pick(region, type, picked));
                }
                return constant;
            }
            return bounds(group, remember(x, z, complex.implode(picked, x, z)));
        }

        private GeneratorBounds bounds(int group, IrisBiome biome) {
            return complex.terrainGenerators.links(group, biome);
        }

        private <T> T remember(double x, double z, T sample) {
            if (sharedBiomes != null) {
                sharedBiomes.put((int) x, (int) z, sample);
            }
            sampleCache.put(x, z, sample);
            return sample;
        }
    }

    /**
     * What the grid points of the round blends link, a window of 16 by 16 points per group. A blend spans 9 rows and
     * 8 columns, so the corners of a chunk rarely push each other out.
     */
    private static final class RoundLinks {
        private final long[] cells;
        private final GeneratorBounds[] links;

        private RoundLinks(int groups) {
            cells = new long[groups << 8];
            links = new GeneratorBounds[groups << 8];
        }

        private GeneratorBounds get(int group, long cell) {
            int slot = slot(group, cell);
            return cells[slot] == cell ? links[slot] : null;
        }

        private void put(int group, long cell, GeneratorBounds bounds) {
            int slot = slot(group, cell);
            cells[slot] = cell;
            links[slot] = bounds;
        }

        private static int slot(int group, long cell) {
            return group << 8 | (int) (cell >>> 28) & 0xF0 | (int) cell & 0xF;
        }
    }

    /**
     * Bounded biome memo keyed on the packed coordinate bits, replacing a linear scan that was
     * quadratic in the number of columns a wide starcast touches. Single threaded by contract.
     */
    private static final class CoordinateBiomeCache {
        private final long[] xBits;
        private final long[] zBits;
        private final Object[] values;
        private final int mask;

        private CoordinateBiomeCache(int capacity) {
            xBits = new long[capacity];
            zBits = new long[capacity];
            values = new Object[capacity];
            mask = capacity - 1;
        }

        private void clear() {
            Arrays.fill(values, null);
        }

        private Object get(double x, double z) {
            long xb = Double.doubleToLongBits(x);
            long zb = Double.doubleToLongBits(z);
            int slot = mix(xb, zb) & mask;
            return xBits[slot] == xb && zBits[slot] == zb ? values[slot] : null;
        }

        private void put(double x, double z, Object sample) {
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

    static final class ChildSelectionPlan {
        private final IrisRaritySelection<IrisBiome> selection;
        private final List<Weighted<IrisBiome>> weightedOptions;

        private ChildSelectionPlan(IrisRaritySelection<IrisBiome> selection, List<Weighted<IrisBiome>> weightedOptions) {
            this.selection = selection;
            this.weightedOptions = weightedOptions;
        }

        static ChildSelectionPlan create(KList<IrisBiome> options) {
            return new ChildSelectionPlan(IrisRaritySelection.create(options), null);
        }

        static ChildSelectionPlan createWeighted(List<Weighted<IrisBiome>> options) {
            return new ChildSelectionPlan(null, List.copyOf(options));
        }

        static ChildSelectionPlan of(IrisBiome biome, DataProvider provider) {
            if (biome.hasWeightedChildren()) {
                KList<Weighted<IrisBiome>> weightedChildren = biome.getWeightedChildren(provider);
                if (!weightedChildren.isEmpty()) {
                    return createWeighted(weightedChildren);
                }
            }

            KList<IrisBiome> options = new KList<>();
            for (IrisBiome child : biome.getRealChildren(provider)) {
                if (child != null) {
                    options.add(child);
                }
            }
            options.add(biome);
            return create(options);
        }

        IrisBiome select(CNG childCell, double x, double z) {
            if (weightedOptions != null) {
                return Weighted.pick(weightedOptions, childCell.noiseFast2D(x, z), Weighted.Edge.LATER);
            }
            long maximumIndex = selection.size() - 1L;
            if (maximumIndex <= 0L) {
                return selection.get(0L);
            }
            if (maximumIndex <= Integer.MAX_VALUE) {
                return selection.get(childCell.fit2D(0, (int) maximumIndex, x, z));
            }
            return selection.select(childCell.noiseFast2D(x, z));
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
        if (landmarkTerrain != null) {
            landmarkTerrain.close();
        }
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
        MemoryBudget budget = MemoryBudget.get();
        budget.unregister(bakeCache.participant());
        for (Object cached : new Object[]{naturalSlopeStream, waterHeadStream, heightFluidStream, sharedBaseHeights,
                sharedBoundsBiomes}) {
            if (cached instanceof MemoryBudget.Participant participant) {
                budget.unregister(participant);
            }
        }
    }
}
