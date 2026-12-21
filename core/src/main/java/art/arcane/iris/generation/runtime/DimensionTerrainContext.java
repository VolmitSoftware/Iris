package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.stream.GenerationStreams;
import art.arcane.iris.generation.stream.WeightedStream;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.image.IrisImageMapRuntime;
import art.arcane.iris.generation.terrain.ContinentGenerator;
import art.arcane.iris.generation.terrain.BiomeSelection;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.noise.IrisShapedGeneratorStyle;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.generation.terrain.Terrain3DRuntime;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;

import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

public final class DimensionTerrainContext implements DataProvider {
    private static final NoiseBounds ZERO_NOISE_BOUNDS = new NoiseBounds(0D, 0D);

    private final Engine engine;
    private final IrisDimension dimension;
    private final IrisData data;
    private final int localHeight;
    private final ProceduralStream<Double> heightStream;
    private final ProceduralStream<Double> slopeStream;
    private final ProceduralStream<Double> fluidHeightStream;
    private final ProceduralStream<IrisBiome> biomeStream;
    private final ProceduralStream<IrisRegion> regionStream;
    private final ProceduralStream<NativeBlockState> rockStream;
    private final FluidBlockSampler fluidBlockSampler;
    private final IrisImageMapRuntime imageMapRuntime;
    private final boolean selfReferencing;
    private final SelfFallback selfFallback;
    private final Terrain3DRuntime terrain3D;
    private final boolean naturalSelf;

    private DimensionTerrainContext(ContextState state) {
        engine = state.engine();
        dimension = state.dimension();
        data = state.data();
        localHeight = state.localHeight();
        heightStream = state.heightStream();
        slopeStream = state.slopeStream();
        fluidHeightStream = state.fluidHeightStream();
        biomeStream = state.biomeStream();
        regionStream = state.regionStream();
        rockStream = state.rockStream();
        fluidBlockSampler = state.fluidBlockSampler();
        imageMapRuntime = state.imageMapRuntime();
        selfReferencing = state.selfReferencing();
        selfFallback = state.selfFallback();
        terrain3D = state.terrain3D();
        naturalSelf = state.naturalSelf();
    }

    public static DimensionTerrainContext forStack(Engine engine, IrisDimension dimension) {
        boolean selfReferencing = dimension.getLoadKey().equals(engine.getDimension().getLoadKey());
        if (selfReferencing) {
            return createSelfReferencing(engine, false);
        }

        int localHeight = dimension.getMaxHeight() - dimension.getMinHeight();
        return createCrossReferencing(
                engine,
                dimension,
                localHeight,
                dimension.getMinHeight(),
                "stack-" + dimension.getLoadKey(),
                true
        );
    }

    static DimensionTerrainContext forUpper(Engine engine, IrisDimension dimension) {
        boolean selfReferencing = dimension.getLoadKey().equals(engine.getDimension().getLoadKey());
        if (selfReferencing) {
            return createSelfReferencing(engine, true);
        }

        return createCrossReferencing(
                engine,
                dimension,
                engine.getHeight(),
                engine.getMinHeight(),
                "upper",
                false
        );
    }

    private static DimensionTerrainContext createSelfReferencing(Engine engine, boolean natural) {
        IrisComplex complex = engine.getComplex();
        double fluidHeight = engine.getDimension().getFluidHeight();
        ProceduralStream<Double> fluidHeightStream = natural
                ? ProceduralStream.ofDouble((x, z) -> fluidHeight)
                : complex.getWaterHeadStream();
        FluidBlockSampler fluidBlockSampler = natural
                ? (x, z) -> complex.getFluidStream().get(x, z)
                : complex::resolveSeaFluid;
        SelfFallback selfFallback = natural
                ? null
                : new SelfFallback(
                        complex.getNaturalHeightStream(),
                        complex.getNaturalTrueBiomeStream(),
                        fluidHeight,
                        (x, z) -> complex.getFluidStream().get(x, z)
                );
        return new DimensionTerrainContext(new ContextState(
                engine,
                engine.getDimension(),
                engine.getData(),
                engine.getHeight(),
                natural ? complex.getNaturalHeightStream() : complex.getRawHeightStream(),
                natural ? complex.getNaturalSlopeStream() : complex.getRawSlopeStream(),
                fluidHeightStream,
                natural ? complex.getNaturalTrueBiomeStream() : complex.getTrueBiomeStream(),
                complex.getRegionStream(),
                complex.getRockStream(),
                fluidBlockSampler,
                complex.getImageMapRuntime(),
                true,
                selfFallback,
                null,
                natural
        ));
    }

    private static DimensionTerrainContext createCrossReferencing(
            Engine engine,
            IrisDimension dimension,
            int localHeight,
            int minimumWorldHeight,
            String cachePrefix,
            boolean includeFluid
    ) {
        IrisData resolvedData = dimension.getLoader();
        if (resolvedData == null) {
            resolvedData = engine.getData();
        }
        IrisData dimensionData = resolvedData;
        PackRuntime dimensionRuntime = PackRuntime.of(engine, dimensionData);
        IrisImageMapRuntime imageMapRuntime = IrisImageMapRuntime.compile(
                dimensionData,
                dimension,
                minimumWorldHeight
        );
        long seedOffset = dimension.getLoadKey().hashCode();
        RNG rng = new RNG(engine.getSeedManager().getComplex() ^ seedOffset);
        double fluidHeight = dimension.getFluidHeight();
        DataProvider dataProvider = () -> dimensionData;
        IrisBiome configuredFocusBiome = loadFocusBiome(dimension, dimensionData);
        IrisBiome focusBiome = configuredFocusBiome == null
                ? null
                : configuredFocusBiome.withInferredType(InferredType.LAND);
        IrisRegion focusRegion = focusBiome == null
                ? loadFocusRegion(dimension, dimensionData)
                : dimension.resolveFocusRegion(focusBiome, dataProvider);

        Map<IrisInterpolator, Set<IrisGenerator>> generators = new HashMap<>();
        Set<IrisBiome> allBiomes = Collections.newSetFromMap(new IdentityHashMap<>());
        Map<IrisBiome, IrisComplex.ChildSelectionPlan> childSelectionPlans =
                Collections.synchronizedMap(new IdentityHashMap<>());
        KList<IrisRegion> preparedRegions = new KList<>();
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

        IrisComplex.GeneratorGroup[] generatorGroups = IrisComplex.freezeGeneratorGroups(generators);
        Map<IrisInterpolator, IdentityHashMap<IrisBiome, NoiseBounds>> generatorBounds = new HashMap<>();
        for (IrisComplex.GeneratorGroup group : generatorGroups) {
            IdentityHashMap<IrisBiome, NoiseBounds> interpolatorBounds =
                    new IdentityHashMap<>(Math.max(allBiomes.size(), 16));
            for (IrisBiome biome : allBiomes) {
                double minimum = 0D;
                double maximum = 0D;
                for (IrisGenerator generator : group.generators()) {
                    String key = generator.getLoadKey();
                    if (key == null || key.isBlank()) {
                        continue;
                    }
                    maximum += biome.getGenLinkMax(key);
                    minimum += biome.getGenLinkMin(key);
                }
                interpolatorBounds.put(biome, new NoiseBounds(minimum, maximum));
            }
            generatorBounds.put(group.interpolator(), interpolatorBounds);
        }

        ProceduralStream<Double> regionStyleStream = dimension.getRegionStyle()
                .create(rng.nextParallelRNG(883), dimensionRuntime).stream()
                .zoom(dimension.getRegionZoom());
        ProceduralStream<IrisRegion> proceduralRegionStream = focusRegion == null
                ? selectRegions(dimension, dimensionData, regionStyleStream)
                : ProceduralStream.of(
                        (x, z) -> focusRegion,
                        Interpolated.of(value -> 0D, value -> focusRegion)
                );
        ProceduralStream<IrisRegion> regionStream = focusRegion == null
                ? GenerationStreams.cache2D(proceduralRegionStream
                        .convertAware2D((region, x, z) -> mappedRegion(imageMapRuntime, region, x, z)), cachePrefix + "ImageMappedRegionStream", engine)
                : proceduralRegionStream;
        Map<IrisRegion, Map<InferredType, ProceduralStream<IrisBiome>>> preparedBiomeStreams =
                compileInferredBiomeStreams(dimension, dimensionRuntime, rng, preparedRegions);

        ProceduralStream<IrisBiome> landBiomeStream = regionStream
                .convert(region -> IrisComplex.preparedInferredBiomeStream(
                        preparedBiomeStreams, region, InferredType.LAND))
                .convertAware2D(ProceduralStream::get);
        ProceduralStream<IrisBiome> seaBiomeStream = regionStream
                .convert(region -> IrisComplex.preparedInferredBiomeStream(
                        preparedBiomeStreams, region, InferredType.SEA))
                .convertAware2D(ProceduralStream::get);
        ProceduralStream<IrisBiome> shoreBiomeStream = regionStream
                .convert(region -> IrisComplex.preparedInferredBiomeStream(
                        preparedBiomeStreams, region, InferredType.SHORE))
                .convertAware2D(ProceduralStream::get);

        Map<InferredType, ProceduralStream<IrisBiome>> inferredStreams = new HashMap<>();
        inferredStreams.put(InferredType.LAND, landBiomeStream);
        inferredStreams.put(InferredType.SEA, seaBiomeStream);
        inferredStreams.put(InferredType.SHORE, shoreBiomeStream);

        ProceduralStream<InferredType> bridgeStream = focusBiome == null
                ? ContinentGenerator.create(dimension, rng, dimensionRuntime).stream()
                        .convert(value -> value >= dimension.getLandChance()
                                ? InferredType.SEA
                                : InferredType.LAND)
                : ProceduralStream.of(
                        (x, z) -> focusBiome.getInferredType(),
                        Interpolated.of(value -> 0D, value -> focusBiome.getInferredType())
                );

        boolean sealessRegions = IrisComplex.lacks(preparedBiomeStreams, InferredType.SEA);
        ProceduralStream<IrisBiome> proceduralBaseBiomeStream = focusBiome == null
                ? bridgeStream
                        .convertAware2D((continent, x, z) -> {
                            InferredType type = sealessRegions
                                    ? IrisComplex.baseType(preparedBiomeStreams, regionStream.get(x, z), continent)
                                    : continent;
                            ProceduralStream<IrisBiome> stream = inferredStreams.get(type);
                            return stream != null
                                    ? stream.get(x, z)
                                    : inferredStreams.get(InferredType.LAND).get(x, z);
                        })
                        .convertAware2D((biome, x, z) -> implode(
                                biome, x, z, rng, dimensionRuntime, dataProvider, childSelectionPlans, 3))
                : ProceduralStream.of(
                        (x, z) -> focusBiome,
                        Interpolated.of(value -> 0D, value -> focusBiome)
                );
        ProceduralStream<IrisBiome> baseBiomeStream = focusBiome == null
                ? GenerationStreams.cache2D(proceduralBaseBiomeStream
                        .convertAware2D((biome, x, z) -> mappedBiome(imageMapRuntime, biome, x, z)), cachePrefix + "ImageMappedBaseBiomeStream", engine)
                : proceduralBaseBiomeStream;

        KList<IrisShapedGeneratorStyle> overlayNoise = dimension.getOverlayNoise();
        ProceduralStream<Double> overlayStream = overlayNoise.isEmpty()
                ? ProceduralStream.ofDouble((x, z) -> 0D)
                : ProceduralStream.ofDouble((x, z) -> {
            double value = 0D;
            for (IrisShapedGeneratorStyle style : overlayNoise) {
                value += style.get(rng, dimensionRuntime, x, z);
            }
            return value;
        });

        long heightSeed = engine.getSeedManager().getHeight() ^ seedOffset;
        ProceduralStream<Double> heightStream = GenerationStreams.cache2DDouble(ProceduralStream.of((x, z) -> {
            IrisBiome biome = baseBiomeStream.get(x, z);
            if (biome == null) {
                return mappedTerrainHeight(imageMapRuntime, fluidHeight, x, z);
            }
            double interpolatedHeight = 0D;
            for (IrisComplex.GeneratorGroup group : generatorGroups) {
                IrisInterpolator interpolator = group.interpolator();
                IrisGenerator[] groupGenerators = group.generators();
                if (groupGenerators.length == 0) {
                    continue;
                }
                IdentityHashMap<IrisBiome, NoiseBounds> cachedBounds = generatorBounds.get(interpolator);
                NoiseBounds sampledBounds = interpolator.interpolateBounds(x, z, (sampleX, sampleZ) -> {
                    try {
                        IrisBiome sampledBiome = baseBiomeStream.get(sampleX, sampleZ);
                        if (sampledBiome == null) {
                            return ZERO_NOISE_BOUNDS;
                        }
                        NoiseBounds bounds = cachedBounds == null ? null : cachedBounds.get(sampledBiome);
                        if (bounds != null) {
                            return bounds;
                        }
                        double minimum = 0D;
                        double maximum = 0D;
                        for (IrisGenerator generator : groupGenerators) {
                            String key = generator.getLoadKey();
                            if (key == null || key.isBlank()) {
                                continue;
                            }
                            maximum += sampledBiome.getGenLinkMax(key);
                            minimum += sampledBiome.getGenLinkMin(key);
                        }
                        return new NoiseBounds(minimum, maximum);
                    } catch (Throwable e) {
                        GenerationFailures.rethrowEngineFailure(e);
                        IrisLogging.reportError(e);
                        return ZERO_NOISE_BOUNDS;
                    }
                });
                interpolatedHeight += IrisComplex.averageGeneratorHeights(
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
        }, Interpolated.DOUBLE), cachePrefix + "ImageMappedHeightStream", engine);
        // heightStream is cached and never resolves the surface biome, so the shore band can read its slope.
        ProceduralStream<Double> shoreSlopeStream = heightStream.slope(3);
        ProceduralStream<IrisBiome> finalBiomeStream = focusBiome == null
                ? GenerationStreams.cache2D(heightStream.convertAware2D((height, x, z) -> {
                    IrisBiome mappedBiome = imageMapRuntime.sampleBiome(x, z);
                    if (mappedBiome != null) {
                        return mappedBiome;
                    }
                    IrisBiome baseBiome = baseBiomeStream.get(x, z);
                    IrisBiome resolvedBiome = IrisComplex.resolveSurfaceBiome(
                            height,
                            baseBiome,
                            regionStream.get(x, z),
                            x,
                            z,
                            fluidHeight,
                            landBiomeStream,
                            seaBiomeStream,
                            shoreBiomeStream,
                            shoreSlopeStream
                    );
                    return resolvedBiome == baseBiome
                            ? baseBiome
                            : implode(resolvedBiome, x, z, rng, dimensionRuntime, dataProvider, childSelectionPlans, 3);
                }), cachePrefix + "ImageMappedFinalBiomeStream", engine)
                : GenerationStreams.cache2D(ProceduralStream.of(
                        (x, z) -> focusBiome,
                        Interpolated.of(value -> 0D, value -> focusBiome)
                ), cachePrefix + "FinalBiomeStreamFocus", engine);

        boolean terrain3DEnabled = false;
        for (IrisBiome biome : allBiomes) {
            if (biome.getTerrain3D() != null) {
                biome.getTerrain3D().validate();
                terrain3DEnabled |= biome.getTerrain3D().isEnabled();
            }
        }
        Terrain3DRuntime terrain3D = !terrain3DEnabled ? null : new Terrain3DRuntime(
                new Terrain3DRuntime.Sources(heightStream::getDouble, finalBiomeStream::get),
                new Terrain3DRuntime.Options(engine.getSeedManager().getTerrain() ^ seedOffset,
                        localHeight, fluidHeight, dimensionRuntime, true)
        );
        ProceduralStream<Double> shapedHeightStream = terrain3D == null ? heightStream
                : GenerationStreams.cache2DDouble(ProceduralStream.ofDouble((x, z) -> shapedHeight(terrain3D, x, z)), cachePrefix + "Terrain3DHeightStream", engine);
        ProceduralStream<Double> slopeStream = GenerationStreams.cache2DDouble(shapedHeightStream.slope(3), cachePrefix + "SlopeStream", engine);

        ProceduralStream<NativeBlockState> rockStream = dimension.getRockPalette()
                .getLayerGenerator(rng.nextParallelRNG(45), dimensionRuntime).stream()
                .select(dimension.getRockPalette().getBlockData(dimensionData));
        FluidBlockSampler fluidBlockSampler;
        if (includeFluid) {
            ProceduralStream<NativeBlockState> fluidStream = dimension.getFluidPalette()
                    .getLayerGenerator(rng.nextParallelRNG(78), dimensionRuntime).stream()
                    .select(dimension.getFluidPalette().getBlockData(dimensionData));
            fluidBlockSampler = fluidStream::get;
        } else {
            fluidBlockSampler = (x, z) -> null;
        }

        return new DimensionTerrainContext(new ContextState(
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
        ));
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

    static KList<IrisRegion> terrainRegions(Iterable<IrisRegion> declared, IrisImageMapRuntime imageMaps) {
        KList<IrisRegion> regions = new KList<>();
        Set<IrisRegion> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (IrisRegion region : declared) {
            if (!region.isCompatExcluded() && seen.add(region)) {
                regions.add(region);
            }
        }
        for (IrisRegion region : imageMaps.getMappedRegions()) {
            if (!region.isCompatExcluded() && seen.add(region)) {
                regions.add(region);
            }
        }
        return regions;
    }

    static IrisRegion mappedRegion(
            IrisImageMapRuntime imageMapRuntime,
            IrisRegion proceduralRegion,
            double worldX,
            double worldZ
    ) {
        IrisRegion mappedRegion = imageMapRuntime.sampleRegion(worldX, worldZ);
        return mappedRegion == null ? proceduralRegion : mappedRegion;
    }

    static double mappedTerrainHeight(
            IrisImageMapRuntime imageMapRuntime,
            double proceduralHeight,
            double worldX,
            double worldZ
    ) {
        return imageMapRuntime.sampleTerrainHeight(worldX, worldZ, proceduralHeight);
    }

    static IrisBiome mappedBiome(
            IrisImageMapRuntime imageMapRuntime,
            IrisBiome proceduralBiome,
            double worldX,
            double worldZ
    ) {
        IrisBiome mappedBiome = imageMapRuntime.sampleBiome(worldX, worldZ);
        return mappedBiome == null ? proceduralBiome : mappedBiome;
    }

    static NativeBlockState mappedSurfaceBlock(
            IrisImageMapRuntime imageMapRuntime,
            NativeBlockState proceduralBlock,
            double worldX,
            double worldZ
    ) {
        NativeBlockState mappedBlock = imageMapRuntime.sampleSurfaceBlock(worldX, worldZ);
        return mappedBlock == null ? proceduralBlock : mappedBlock;
    }

    static ProceduralStream<IrisRegion> selectRegions(
            IrisDimension dimension,
            IrisData data,
            ProceduralStream<Double> regionStyleStream
    ) {
        if (dimension.hasWeightedRegions()) {
            return new WeightedStream<>(regionStyleStream, dimension.getWeightedRegions(data));
        }
        KList<IrisRegion> regionPool = new KList<>();
        for (IrisRegion region : data.getRegionLoader().loadAll(dimension.getRegionKeys())) {
            if (!region.isCompatExcluded()) {
                regionPool.add(region);
            }
        }
        return regionStyleStream.selectRarity(regionPool);
    }

    static ProceduralStream<IrisBiome> selectBiomes(
            ProceduralStream<Double> pickNoise,
            IrisData data,
            IrisRegion region,
            InferredType type
    ) {
        pickNoise = BiomeSelection.prepare(region, type, pickNoise);
        if (region.hasWeightedBiomes(type)) {
            var entries = region.getWeightedBiomes(data, type);
            return new WeightedStream<>(pickNoise, type == InferredType.LAND ? IrisComplex.requireLandBiomes(region, entries) : entries);
        }
        KList<IrisBiome> biomes = loadInferredBiomes(data, region.getBiomeKeys(type), type);
        return pickNoise.selectRarity(type == InferredType.LAND ? IrisComplex.requireLandBiomes(region, biomes) : biomes);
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
            return IrisComplex.NO_BIOMES;
        }
        return switch (type) {
            case LAND -> selectBiomes(dimension.getLandBiomeStyle()
                    .create(rng.nextParallelRNG(InferredType.LAND.ordinal()), runtime).stream()
                    .zoom(dimension.getBiomeZoom())
                    .zoom(dimension.getLandZoom())
                    .zoom(region.getLandBiomeZoom()), runtime.data(), region, InferredType.LAND);
            case SEA -> selectBiomes(dimension.getSeaBiomeStyle()
                    .create(rng.nextParallelRNG(InferredType.SEA.ordinal()), runtime).stream()
                    .zoom(dimension.getBiomeZoom())
                    .zoom(dimension.getSeaZoom())
                    .zoom(region.getSeaBiomeZoom()), runtime.data(), region, InferredType.SEA);
            case SHORE -> selectBiomes(dimension.getShoreBiomeStyle()
                    .create(rng.nextParallelRNG(InferredType.SHORE.ordinal()), runtime).stream()
                    .zoom(dimension.getBiomeZoom())
                    .zoom(region.getShoreBiomeZoom()), runtime.data(), region, InferredType.SHORE);
            default -> throw new IllegalArgumentException("Unsupported stacked terrain biome type: " + type);
        };
    }

    private static KList<String> biomeKeys(IrisRegion region, InferredType type) {
        return region.getBiomeKeys(type);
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

    private static IrisBiome implode(
            IrisBiome biome,
            double x,
            double z,
            RNG rng,
            PackRuntime runtime,
            DataProvider dataProvider,
            Map<IrisBiome, IrisComplex.ChildSelectionPlan> childSelectionPlans,
            int remainingDepth
    ) {
        if (biome == null || remainingDepth < 0 || biome.getChildren().isEmpty()) {
            return biome;
        }

        IrisComplex.ChildSelectionPlan selectionPlan = childSelectionPlans.get(biome);
        if (selectionPlan == null) {
            synchronized (childSelectionPlans) {
                selectionPlan = childSelectionPlans.get(biome);
                if (selectionPlan == null) {
                    selectionPlan = IrisComplex.ChildSelectionPlan.of(biome, dataProvider);
                    childSelectionPlans.put(biome, selectionPlan);
                }
            }
        }

        IrisBiome selected = selectionPlan.select(
                biome.getChildrenGenerator(runtime, rng, 123, biome.getChildShrinkFactor()), x, z);
        if (selected == null) {
            return biome;
        }
        return implode(
                selected.withInferredType(biome.getInferredType()),
                x,
                z,
                rng,
                runtime,
                dataProvider,
                childSelectionPlans,
                remainingDepth - 1
        );
    }

    public double getNormalTerrainHeight(double x, double z) {
        return getNormalTerrainHeight(x, z, usesNaturalFallback(x, z));
    }

    public boolean hasTerrain3D() {
        return selfReferencing ? engine.getComplex().hasTerrain3D() : terrain3D != null;
    }

    public Terrain3DColumn terrainColumn(int x, int z) {
        return terrainColumn(x, z, usesNaturalFallback(x, z));
    }

    Terrain3DColumn terrainColumn(int x, int z, boolean naturalFallback) {
        if (selfReferencing) {
            return naturalSelf || naturalFallback
                    ? engine.getComplex().naturalTerrainColumn(x, z)
                    : engine.getComplex().originalTerrainColumn(x, z);
        }
        if (terrain3D == null) {
            return null;
        }
        Terrain3DColumn column = terrain3D.column(x, z);
        return column.shaped() ? column : null;
    }

    private static double shapedHeight(Terrain3DRuntime runtime, double x, double z) {
        Terrain3DColumn column = runtime.column((int) Math.floor(x), (int) Math.floor(z));
        return column.shaped() ? column.topY() : column.baseHeight();
    }

    double getNormalTerrainHeight(double x, double z, boolean naturalFallback) {
        if (naturalFallback && selfFallback != null) {
            return selfFallback.heightStream().getDouble(x, z);
        }
        return heightStream.getDouble(x, z);
    }

    public double getFluidHeight(double x, double z) {
        return getFluidHeight(x, z, usesNaturalFallback(x, z));
    }

    double getFluidHeight(double x, double z, boolean naturalFallback) {
        if (naturalFallback && selfFallback != null) {
            return selfFallback.fluidHeight();
        }
        return fluidHeightStream.getDouble(x, z);
    }

    public ProceduralStream<Double> getSlopeStream() {
        return slopeStream;
    }

    public ProceduralStream<Double> getSurfaceSlopeStream(int sourceY) {
        return !hasTerrain3D() ? slopeStream : ProceduralStream.ofDouble((x, z) ->
                surfaceSlope((int) Math.floor(x), sourceY, (int) Math.floor(z)));
    }

    double surfaceSlope(int x, int sourceY, int z) {
        Terrain3DColumn column = terrainColumn(x, z);
        if (column == null || sourceY >= column.topY() || column.surfaceY(sourceY) != sourceY) {
            return slopeStream.getDouble(x, z);
        }
        return IrisComplex.calculateNaturalSlope(sourceY,
                nearbySurfaceHeight(x + 3, sourceY, z), nearbySurfaceHeight(x, sourceY, z + 3));
    }

    private double nearbySurfaceHeight(int x, int sourceY, int z) {
        Terrain3DColumn column = terrainColumn(x, z);
        return column == null ? getNormalTerrainHeight(x, z) : column.nearestSurfaceY(sourceY);
    }

    public IrisBiome getBiome(double x, double z) {
        return getBiome(x, z, usesNaturalFallback(x, z));
    }

    private IrisBiome getBiome(double x, double z, boolean naturalFallback) {
        if (naturalFallback && selfFallback != null) {
            return selfFallback.biomeStream().get(x, z);
        }
        return biomeStream.get(x, z);
    }

    public IrisRegion getRegion(double x, double z) {
        return regionStream == null ? null : regionStream.get(x, z);
    }

    public NativeBlockState getRockBlock(double x, double z) {
        return rockStream.get(x, z);
    }

    public NativeBlockState getFluidBlock(double x, double z) {
        return getFluidBlock(x, z, usesNaturalFallback(x, z));
    }

    private NativeBlockState getFluidBlock(double x, double z, boolean naturalFallback) {
        if (naturalFallback && selfFallback != null) {
            return selfFallback.fluidBlockSampler().sample(x, z);
        }
        return fluidBlockSampler.sample(x, z);
    }

    public NativeBlockState getSurfaceBlock(double x, double z) {
        return imageMapRuntime.sampleSurfaceBlock(x, z);
    }

    public IrisDimension getDimension() {
        return dimension;
    }

    @Override
    public IrisData getData() {
        return data;
    }

    public int getLocalHeight() {
        return localHeight;
    }

    public boolean isSelfReferencing() {
        return selfReferencing;
    }

    ColumnSample sampleColumn(double x, double z, boolean naturalFallback) {
        return new ColumnSample(
                getNormalTerrainHeight(x, z, naturalFallback),
                getFluidHeight(x, z, naturalFallback),
                getBiome(x, z, naturalFallback),
                getRegion(x, z),
                getRockBlock(x, z),
                getFluidBlock(x, z, naturalFallback),
                getSurfaceBlock(x, z),
                terrainColumn((int) Math.floor(x), (int) Math.floor(z), naturalFallback)
        );
    }

    private boolean usesNaturalFallback(double x, double z) {
        return selfFallback != null && engine.answersFromNaturalTerrain(
                (int) Math.floor(x),
                (int) Math.floor(z)
        );
    }

    private interface FluidBlockSampler {
        NativeBlockState sample(double x, double z);
    }

    private record ContextState(
            Engine engine,
            IrisDimension dimension,
            IrisData data,
            int localHeight,
            ProceduralStream<Double> heightStream,
            ProceduralStream<Double> slopeStream,
            ProceduralStream<Double> fluidHeightStream,
            ProceduralStream<IrisBiome> biomeStream,
            ProceduralStream<IrisRegion> regionStream,
            ProceduralStream<NativeBlockState> rockStream,
            FluidBlockSampler fluidBlockSampler,
            IrisImageMapRuntime imageMapRuntime,
            boolean selfReferencing,
            SelfFallback selfFallback,
            Terrain3DRuntime terrain3D,
            boolean naturalSelf
    ) {
    }

    private record SelfFallback(
            ProceduralStream<Double> heightStream,
            ProceduralStream<IrisBiome> biomeStream,
            double fluidHeight,
            FluidBlockSampler fluidBlockSampler
    ) {
    }

    record ColumnSample(
            double terrainHeight,
            double fluidHeight,
            IrisBiome biome,
            IrisRegion region,
            NativeBlockState rockBlock,
            NativeBlockState fluidBlock,
            NativeBlockState surfaceBlock,
            Terrain3DColumn terrainColumn
    ) {
    }
}
