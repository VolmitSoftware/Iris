package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.image.IrisImageMapRuntime;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.iris.generation.noise.IrisShapedGeneratorStyle;
import art.arcane.iris.generation.stream.GenerationStreams;
import art.arcane.iris.generation.terrain.ContinentGenerator;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.Terrain3DRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;

import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import static art.arcane.iris.generation.runtime.DimensionTerrainContext.mappedBiome;
import static art.arcane.iris.generation.runtime.DimensionTerrainContext.mappedRegion;
import static art.arcane.iris.generation.runtime.DimensionTerrainContext.mappedTerrainHeight;
import static art.arcane.iris.generation.runtime.DimensionTerrainContext.terrainRegions;

/**
 * Builds the terrain streams of a dimension other than the engine's own, from that dimension's regions, biomes and
 * generators. The draws from the dimension's RNG happen in a fixed order, so the steps run in the order {@link #state()}
 * lists them.
 */
final class CrossReferencedTerrain {
    private static final NoiseBounds ZERO_NOISE_BOUNDS = new NoiseBounds(0D, 0D);

    private final Engine engine;
    private final IrisDimension dimension;
    private final int localHeight;
    private final String cachePrefix;
    private final boolean includeFluid;
    private final IrisData dimensionData;
    private final PackRuntime dimensionRuntime;
    private final IrisImageMapRuntime imageMapRuntime;
    private final long seedOffset;
    private final RNG rng;
    private final double fluidHeight;
    private final int cacheSize;
    private final DataProvider dataProvider;
    private final IrisBiome focusBiome;
    private final IrisRegion focusRegion;
    private final Map<IrisInterpolator, Set<IrisGenerator>> generators = new HashMap<>();
    private final Set<IrisBiome> allBiomes = Collections.newSetFromMap(new IdentityHashMap<>());
    private final BiomeChildSelector childSelector;
    private final KList<IrisRegion> preparedRegions = new KList<>();

    CrossReferencedTerrain(Engine engine, IrisDimension dimension, int localHeight, int minimumWorldHeight, String cachePrefix,
                           boolean includeFluid) {
        this.engine = engine;
        this.dimension = dimension;
        this.localHeight = localHeight;
        this.cachePrefix = cachePrefix;
        this.includeFluid = includeFluid;
        IrisData resolvedData = dimension.getLoader();
        if (resolvedData == null) {
            resolvedData = engine.getData();
        }
        IrisData dimensionData = resolvedData;
        this.dimensionData = resolvedData;
        this.dimensionRuntime = PackRuntime.of(engine, dimensionData);
        this.imageMapRuntime = IrisImageMapRuntime.compile(
                dimensionData,
                dimension,
                minimumWorldHeight
        );
        this.seedOffset = dimension.getLoadKey().hashCode();
        this.rng = new RNG(engine.getSeedManager().getComplex() ^ seedOffset);
        this.fluidHeight = dimension.getFluidHeight();
        this.cacheSize = engine.getEnvironment().currentSettings().getPerformance().getNoiseCacheSize();
        this.dataProvider = () -> dimensionData;
        IrisBiome configuredFocusBiome = loadFocusBiome(dimension, dimensionData);
        this.focusBiome = configuredFocusBiome == null
                ? null
                : configuredFocusBiome.withInferredType(InferredType.LAND);
        this.focusRegion = focusBiome == null
                ? loadFocusRegion(dimension, dimensionData)
                : dimension.resolveFocusRegion(focusBiome, dataProvider);
        this.childSelector = new BiomeChildSelector(dimensionRuntime, IrisBiome.childStyleSeed(rng, 123), dataProvider);
    }

    DimensionTerrainContext.ContextState state() {
        collectTerrainBiomes();
        GeneratorGroup[] generatorGroups = GeneratorGroup.freeze(generators);
        Map<IrisInterpolator, IdentityHashMap<IrisBiome, NoiseBounds>> generatorBounds = generatorBounds(generatorGroups);
        ProceduralStream<IrisRegion> regionStream = regionStream();
        InferredBiomeStreams preparedBiomeStreams =
                new InferredBiomeStreams(compileInferredBiomeStreams(dimension, dimensionRuntime, rng, preparedRegions));
        Map<InferredType, ProceduralStream<IrisBiome>> inferredStreams = inferredStreams(regionStream, preparedBiomeStreams);
        ProceduralStream<IrisBiome> baseBiomeStream = baseBiomeStream(regionStream, preparedBiomeStreams, inferredStreams);
        ProceduralStream<Double> overlayStream = overlayStream();
        ProceduralStream<Double> heightStream = heightStream(baseBiomeStream, generatorGroups, generatorBounds, overlayStream);
        ProceduralStream<IrisBiome> finalBiomeStream = finalBiomeStream(heightStream, baseBiomeStream, regionStream, inferredStreams);
        Terrain3DRuntime terrain3D = terrain3D(heightStream, finalBiomeStream);
        ProceduralStream<Double> shapedHeightStream = terrain3D == null ? heightStream
                : GenerationStreams.cache2DDouble(ProceduralStream.ofDouble((x, z) -> DimensionTerrainContext.shapedHeight(terrain3D, x, z)), cachePrefix + "Terrain3DHeightStream", engine, cacheSize);
        ProceduralStream<Double> slopeStream = GenerationStreams.cache2DDouble(shapedHeightStream.slope(3), cachePrefix + "SlopeStream", engine, cacheSize);
        ProceduralStream<NativeBlockState> rockStream = rockStream();
        DimensionTerrainContext.FluidBlockSampler fluidBlockSampler = fluidBlockSampler();
        return new DimensionTerrainContext.ContextState(
                engine,
                dimension,
                dimensionData,
                localHeight,
                shapedHeightStream,
                slopeStream,
                ProceduralStream.ofDouble((x, z) -> fluidHeight),
                finalBiomeStream,
                regionStream,
                rockStream,
                fluidBlockSampler,
                imageMapRuntime,
                false,
                null,
                terrain3D,
                false
        );
    }

    private void collectTerrainBiomes() {
        if (focusRegion != null) {
            preparedRegions.add(focusRegion);
            focusRegion.getNaturalBiomes(dataProvider).forEach(biome -> registerBiomeGenerators(
                    biome, dataProvider, allBiomes, generators));
        } else {
            for (IrisRegion region : terrainRegions(dimension.getAllRegions(dataProvider), imageMapRuntime)) {
                preparedRegions.add(region);
                region.getNaturalBiomes(dataProvider).forEach(biome -> registerBiomeGenerators(
                        biome, dataProvider, allBiomes, generators));
            }
            for (IrisBiome mappedBiome : imageMapRuntime.getMappedBiomes()) {
                if (!mappedBiome.isCompatExcluded()) {
                    registerBiomeGenerators(mappedBiome, dataProvider, allBiomes, generators);
                }
            }
        }
        if (focusBiome != null) {
            allBiomes.add(focusBiome);
        }
    }

    private Map<IrisInterpolator, IdentityHashMap<IrisBiome, NoiseBounds>> generatorBounds(GeneratorGroup[] generatorGroups) {
        Map<IrisInterpolator, IdentityHashMap<IrisBiome, NoiseBounds>> generatorBounds = new HashMap<>();
        for (GeneratorGroup group : generatorGroups) {
            IdentityHashMap<IrisBiome, NoiseBounds> interpolatorBounds =
                    new IdentityHashMap<>(Math.max(allBiomes.size(), 16));
            for (IrisBiome biome : allBiomes) {
                interpolatorBounds.put(biome, linkBounds(biome, group.generators()));
            }
            generatorBounds.put(group.interpolator(), interpolatorBounds);
        }
        return generatorBounds;
    }

    private static NoiseBounds linkBounds(IrisBiome biome, IrisGenerator[] generators) {
        double minimum = 0D;
        double maximum = 0D;
        for (IrisGenerator generator : generators) {
            String key = generator.getLoadKey();
            if (key == null || key.isBlank()) {
                continue;
            }
            maximum += biome.getGenLinkMax(key);
            minimum += biome.getGenLinkMin(key);
        }
        return new NoiseBounds(minimum, maximum);
    }

    private ProceduralStream<IrisRegion> regionStream() {
        ProceduralStream<Double> regionStyleStream = dimension.getRegionStyle()
                .create(rng.nextParallelRNG(883), dimensionRuntime).stream()
                .zoom(dimension.getRegionZoom());
        KList<IrisRegion> regionPool = new KList<>();
        for (IrisRegion region : dimensionData.getRegionLoader().loadAll(dimension.getRegions())) {
            if (!region.isCompatExcluded()) {
                regionPool.add(region);
            }
        }
        ProceduralStream<IrisRegion> proceduralRegionStream = focusRegion == null
                ? regionStyleStream.selectRarity(regionPool)
                : ProceduralStream.of(
                        (x, z) -> focusRegion,
                        Interpolated.of(value -> 0D, value -> focusRegion)
                );
        ProceduralStream<IrisRegion> regionStream = focusRegion == null
                ? GenerationStreams.cache2D(proceduralRegionStream
                        .convertAware2D((region, x, z) -> mappedRegion(imageMapRuntime, region, x, z)), cachePrefix + "ImageMappedRegionStream", engine, cacheSize)
                : proceduralRegionStream;
        return regionStream;
    }

    private static Map<InferredType, ProceduralStream<IrisBiome>> inferredStreams(ProceduralStream<IrisRegion> regionStream,
                                                                                InferredBiomeStreams preparedBiomeStreams) {
        ProceduralStream<IrisBiome> landBiomeStream = regionStream
                .convert(region -> preparedBiomeStreams.stream(region, InferredType.LAND))
                .convertAware2D(ProceduralStream::get);
        ProceduralStream<IrisBiome> seaBiomeStream = regionStream
                .convert(region -> preparedBiomeStreams.stream(region, InferredType.SEA))
                .convertAware2D(ProceduralStream::get);
        ProceduralStream<IrisBiome> shoreBiomeStream = regionStream
                .convert(region -> preparedBiomeStreams.stream(region, InferredType.SHORE))
                .convertAware2D(ProceduralStream::get);

        Map<InferredType, ProceduralStream<IrisBiome>> inferredStreams = new HashMap<>();
        inferredStreams.put(InferredType.LAND, landBiomeStream);
        inferredStreams.put(InferredType.SEA, seaBiomeStream);
        inferredStreams.put(InferredType.SHORE, shoreBiomeStream);
        return inferredStreams;
    }

    private ProceduralStream<IrisBiome> baseBiomeStream(ProceduralStream<IrisRegion> regionStream, InferredBiomeStreams preparedBiomeStreams,
                                                        Map<InferredType, ProceduralStream<IrisBiome>> inferredStreams) {
        ProceduralStream<InferredType> bridgeStream = focusBiome == null
                ? ContinentGenerator.create(dimension, rng, dimensionRuntime).stream()
                        .convert(value -> value >= dimension.getLandChance()
                                ? InferredType.SEA
                                : InferredType.LAND)
                : ProceduralStream.of(
                        (x, z) -> focusBiome.getInferredType(),
                        Interpolated.of(value -> 0D, value -> focusBiome.getInferredType())
                );

        boolean sealessRegions = preparedBiomeStreams.lacks(InferredType.SEA);
        ProceduralStream<IrisBiome> proceduralBaseBiomeStream = focusBiome == null
                ? bridgeStream
                        .convertAware2D((continent, x, z) -> {
                            InferredType type = sealessRegions
                                    ? preparedBiomeStreams.baseType(regionStream.get(x, z), continent)
                                    : continent;
                            ProceduralStream<IrisBiome> stream = inferredStreams.get(type);
                            return stream != null
                                    ? stream.get(x, z)
                                    : inferredStreams.get(InferredType.LAND).get(x, z);
                        })
                        .convertAware2D((biome, x, z) -> implode(childSelector, biome, x, z))
                : ProceduralStream.of(
                        (x, z) -> focusBiome,
                        Interpolated.of(value -> 0D, value -> focusBiome)
                );
        ProceduralStream<IrisBiome> baseBiomeStream = focusBiome == null
                ? GenerationStreams.cache2D(proceduralBaseBiomeStream
                        .convertAware2D((biome, x, z) -> mappedBiome(imageMapRuntime, biome, x, z)), cachePrefix + "ImageMappedBaseBiomeStream", engine, cacheSize)
                : proceduralBaseBiomeStream;
        return baseBiomeStream;
    }

    private ProceduralStream<Double> overlayStream() {
        KList<IrisShapedGeneratorStyle> overlayNoise = dimension.getOverlayNoise();
        return overlayNoise.isEmpty()
                ? ProceduralStream.ofDouble((x, z) -> 0D)
                : ProceduralStream.ofDouble((x, z) -> {
            double value = 0D;
            for (IrisShapedGeneratorStyle style : overlayNoise) {
                value += style.get(rng, dimensionRuntime, x, z);
            }
            return value;
        });
    }

    private ProceduralStream<Double> heightStream(ProceduralStream<IrisBiome> baseBiomeStream, GeneratorGroup[] generatorGroups,
                                                  Map<IrisInterpolator, IdentityHashMap<IrisBiome, NoiseBounds>> generatorBounds,
                                                  ProceduralStream<Double> overlayStream) {
        long heightSeed = engine.getSeedManager().getHeight() ^ seedOffset;
        return GenerationStreams.cache2DDouble(ProceduralStream.of((x, z) -> {
            IrisBiome biome = baseBiomeStream.get(x, z);
            if (biome == null) {
                return mappedTerrainHeight(imageMapRuntime, fluidHeight, x, z);
            }
            double interpolatedHeight = 0D;
            for (GeneratorGroup group : generatorGroups) {
                IrisInterpolator interpolator = group.interpolator();
                IrisGenerator[] groupGenerators = group.generators();
                if (groupGenerators.length == 0) {
                    continue;
                }
                IdentityHashMap<IrisBiome, NoiseBounds> cachedBounds = generatorBounds.get(interpolator);
                NoiseBounds sampledBounds = interpolator.interpolateBounds(x, z,
                        (sampleX, sampleZ) -> sampledBounds(baseBiomeStream, cachedBounds, groupGenerators, sampleX, sampleZ));
                interpolatedHeight += TerrainGenerators.averageHeight(
                        dimensionRuntime,
                        groupGenerators,
                        sampledBounds.min(),
                        sampledBounds.max(),
                        x,
                        z,
                        heightSeed + 239945
                );
            }
            double proceduralHeight = Math.max(
                    Math.min(interpolatedHeight + fluidHeight + overlayStream.get(x, z), localHeight),
                    0D
            );
            return mappedTerrainHeight(imageMapRuntime, proceduralHeight, x, z);
        }, Interpolated.DOUBLE), cachePrefix + "ImageMappedHeightStream", engine, cacheSize);
    }

    private static NoiseBounds sampledBounds(ProceduralStream<IrisBiome> baseBiomeStream, IdentityHashMap<IrisBiome, NoiseBounds> cachedBounds,
                                             IrisGenerator[] groupGenerators, double sampleX, double sampleZ) {
        try {
            IrisBiome sampledBiome = baseBiomeStream.get(sampleX, sampleZ);
            if (sampledBiome == null) {
                return ZERO_NOISE_BOUNDS;
            }
            NoiseBounds bounds = cachedBounds == null ? null : cachedBounds.get(sampledBiome);
            if (bounds != null) {
                return bounds;
            }
            return linkBounds(sampledBiome, groupGenerators);
        } catch (Exception e) {
            GenerationFailures.rethrowEngineFailure(e);
            IrisLogging.reportError(e);
            return ZERO_NOISE_BOUNDS;
        }
    }

    private ProceduralStream<IrisBiome> finalBiomeStream(ProceduralStream<Double> heightStream, ProceduralStream<IrisBiome> baseBiomeStream,
                                                         ProceduralStream<IrisRegion> regionStream,
                                                         Map<InferredType, ProceduralStream<IrisBiome>> inferredStreams) {
        // heightStream is cached and never resolves the surface biome, so the shore band can read its slope.
        SurfaceBiomeResolver surfaceBiomes = new SurfaceBiomeResolver(inferredStreams.get(InferredType.LAND),
                inferredStreams.get(InferredType.SEA), inferredStreams.get(InferredType.SHORE), heightStream.slope(3));
        return focusBiome == null
                ? GenerationStreams.cache2D(heightStream.convertAware2D((height, x, z) -> {
                    IrisBiome mappedBiome = imageMapRuntime.sampleBiome(x, z);
                    if (mappedBiome != null) {
                        return mappedBiome;
                    }
                    IrisBiome baseBiome = baseBiomeStream.get(x, z);
                    IrisBiome resolvedBiome = surfaceBiomes.resolve(height, baseBiome, regionStream.get(x, z), x, z, fluidHeight);
                    return resolvedBiome == baseBiome
                            ? baseBiome
                            : implode(childSelector, resolvedBiome, x, z);
                }), cachePrefix + "ImageMappedFinalBiomeStream", engine, cacheSize)
                : GenerationStreams.cache2D(ProceduralStream.of(
                        (x, z) -> focusBiome,
                        Interpolated.of(value -> 0D, value -> focusBiome)
                ), cachePrefix + "FinalBiomeStreamFocus", engine, cacheSize);
    }

    private Terrain3DRuntime terrain3D(ProceduralStream<Double> heightStream, ProceduralStream<IrisBiome> finalBiomeStream) {
        boolean terrain3DEnabled = false;
        for (IrisBiome biome : allBiomes) {
            if (biome.getTerrain3D() != null) {
                biome.getTerrain3D().validate();
                terrain3DEnabled |= biome.getTerrain3D().isEnabled();
            }
        }
        return !terrain3DEnabled ? null : new Terrain3DRuntime(
                new Terrain3DRuntime.Sources(heightStream::getDouble, finalBiomeStream::get),
                new Terrain3DRuntime.Options(engine.getSeedManager().getTerrain() ^ seedOffset,
                        localHeight, fluidHeight, dimensionRuntime, true, Math.max(4096, cacheSize))
        );
    }

    private ProceduralStream<NativeBlockState> rockStream() {
        return dimension.getRockPalette()
                .getLayerGenerator(rng.nextParallelRNG(45), dimensionRuntime).stream()
                .select(dimension.getRockPalette().getBlockData(dimensionData));
    }

    private DimensionTerrainContext.FluidBlockSampler fluidBlockSampler() {
        if (!includeFluid) {
            return (x, z) -> null;
        }
        ProceduralStream<NativeBlockState> fluidStream = dimension.getFluidPalette()
                .getLayerGenerator(rng.nextParallelRNG(78), dimensionRuntime).stream()
                .select(dimension.getFluidPalette().getBlockData(dimensionData));
        return fluidStream::get;
    }

    private static void registerBiomeGenerators(
            IrisBiome biome,
            DataProvider dataProvider,
            Set<IrisBiome> allBiomes,
            Map<IrisInterpolator, Set<IrisGenerator>> generators
    ) {
        allBiomes.add(biome);
        biome.getGenerators().forEach(link -> {
            IrisGenerator generator = link.getCachedGenerator(dataProvider);
            if (generator != null) {
                generators.computeIfAbsent(generator.getInterpolator(), key -> new HashSet<>()).add(generator);
            }
        });
    }

    private static Map<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> compileInferredBiomeStreams(
            IrisDimension dimension,
            PackRuntime runtime,
            RNG rng,
            Iterable<IrisRegion> regions
    ) {
        IdentityHashMap<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> compiled =
                new IdentityHashMap<>();
        for (IrisRegion region : regions) {
            if (compiled.containsKey(region)) {
                continue;
            }
            EnumMap<InferredType, ProceduralStream<IrisBiome>> streams = new EnumMap<>(InferredType.class);
            streams.put(InferredType.LAND, createInferredBiomeStream(
                    dimension, runtime, rng, region, InferredType.LAND));
            streams.put(InferredType.SEA, createInferredBiomeStream(
                    dimension, runtime, rng, region, InferredType.SEA));
            streams.put(InferredType.SHORE, createInferredBiomeStream(
                    dimension, runtime, rng, region, InferredType.SHORE));
            compiled.put(region, Collections.unmodifiableMap(streams));
        }
        return Collections.unmodifiableMap(compiled);
    }

    private static ProceduralStream<IrisBiome> createInferredBiomeStream(
            IrisDimension dimension,
            PackRuntime runtime,
            RNG rng,
            IrisRegion region,
            InferredType type
    ) {
        if ((type == InferredType.SEA || type == InferredType.SHORE) && loadInferredBiomes(runtime.data(), biomeKeys(region, type), type).isEmpty()) {
            return InferredBiomeStreams.NO_BIOMES;
        }
        return switch (type) {
            case LAND -> dimension.getLandBiomeStyle()
                    .create(rng.nextParallelRNG(InferredType.LAND.ordinal()), runtime).stream()
                    .zoom(dimension.getBiomeZoom())
                    .zoom(dimension.getLandZoom())
                    .zoom(region.getLandBiomeZoom())
                    .selectRarity(BiomePicking.requireLandBiomes(region,
                            loadInferredBiomes(runtime.data(), region.getLandBiomes(), InferredType.LAND)));
            case SEA -> dimension.getSeaBiomeStyle()
                    .create(rng.nextParallelRNG(InferredType.SEA.ordinal()), runtime).stream()
                    .zoom(dimension.getBiomeZoom())
                    .zoom(dimension.getSeaZoom())
                    .zoom(region.getSeaBiomeZoom())
                    .selectRarity(loadInferredBiomes(runtime.data(), region.getSeaBiomes(), InferredType.SEA));
            case SHORE -> dimension.getShoreBiomeStyle()
                    .create(rng.nextParallelRNG(InferredType.SHORE.ordinal()), runtime).stream()
                    .zoom(dimension.getBiomeZoom())
                    .zoom(region.getShoreBiomeZoom())
                    .selectRarity(loadInferredBiomes(runtime.data(), region.getShoreBiomes(), InferredType.SHORE));
            default -> throw new IllegalArgumentException("Unsupported stacked terrain biome type: " + type);
        };
    }

    private static KList<String> biomeKeys(IrisRegion region, InferredType type) {
        return type == InferredType.SEA ? region.getSeaBiomes() : region.getShoreBiomes();
    }

    private static KList<IrisBiome> loadInferredBiomes(
            IrisData data,
            KList<String> keys,
            InferredType type
    ) {
        KList<IrisBiome> inferredBiomes = new KList<>();
        for (IrisBiome biome : data.getBiomeLoader().loadAll(keys)) {
            if (biome.isCompatExcluded()) {
                continue;
            }
            inferredBiomes.add(biome.withInferredType(type));
        }
        return inferredBiomes;
    }

    private static IrisBiome loadFocusBiome(IrisDimension dimension, IrisData data) {
        String key = dimension.getFocus();
        if (key == null || key.isBlank()) {
            return null;
        }
        IrisBiome biome = data.getBiomeLoader().load(key);
        return biome == null || biome.isCompatExcluded() ? null : biome;
    }

    private static IrisRegion loadFocusRegion(IrisDimension dimension, IrisData data) {
        String key = dimension.getFocusRegion();
        if (key == null || key.isBlank()) {
            return null;
        }
        IrisRegion region = data.getRegionLoader().load(key);
        return region == null || region.isCompatExcluded() ? null : region;
    }

    private static IrisBiome implode(BiomeChildSelector childSelector, IrisBiome biome, double x, double z) {
        return biome == null ? null : childSelector.implode(biome, x, z);
    }
}
