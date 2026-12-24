package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.bake.TerrainProgram;
import art.arcane.iris.generation.stream.GenerationStreams;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.image.IrisImageMapRuntime;
import art.arcane.iris.generation.terrain.ContinentGenerator;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.PackTerrainFiles;
import art.arcane.iris.generation.terrain.RegionSelection;
import art.arcane.iris.generation.terrain.TerrainFiles;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.generation.terrain.Terrain3DRuntime;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class DimensionTerrainContext implements DataProvider {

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
        TerrainFiles files = new PackTerrainFiles(dataProvider);
        IrisBiome configuredFocusBiome = loadFocusBiome(dimension, dimensionData);
        IrisBiome focusBiome = configuredFocusBiome == null
                ? null
                : configuredFocusBiome.withInferredType(InferredType.LAND);
        IrisRegion focusRegion = focusBiome == null
                ? loadFocusRegion(dimension, dimensionData)
                : dimension.resolveFocusRegion(focusBiome, dataProvider);

        Set<IrisBiome> allBiomes = Collections.newSetFromMap(new IdentityHashMap<>());
        KList<IrisRegion> preparedRegions = new KList<>();
        if (focusRegion != null) {
            preparedRegions.add(focusRegion);
            allBiomes.addAll(focusRegion.getNaturalBiomes(dataProvider));
        } else {
            for (IrisRegion region : terrainRegions(dimension.getAllRegions(dataProvider), imageMapRuntime)) {
                preparedRegions.add(region);
                allBiomes.addAll(region.getNaturalBiomes(dataProvider));
            }
            for (IrisBiome mappedBiome : imageMapRuntime.getMappedBiomes()) {
                if (!mappedBiome.isCompatExcluded()) {
                    allBiomes.add(mappedBiome);
                }
            }
        }
        if (focusBiome != null) {
            allBiomes.add(focusBiome);
        }

        TerrainGenerators terrainGenerators = TerrainGenerators.compile(
                focusBiome == null ? allBiomes : List.of(focusBiome), files::generator);

        ProceduralStream<IrisRegion> proceduralRegionStream = focusRegion == null
                ? RegionSelection.listed(dimension, RegionSelection.noise(dimension, rng, dimensionRuntime), files)
                : ProceduralStream.of(
                        (x, z) -> focusRegion,
                        Interpolated.of(value -> 0D, value -> focusRegion)
                );
        ProceduralStream<IrisRegion> regionStream = focusRegion == null
                ? GenerationStreams.cache2D(proceduralRegionStream
                        .convertAware2D((region, x, z) -> mappedRegion(imageMapRuntime, region, x, z)), cachePrefix + "ImageMappedRegionStream", engine)
                : proceduralRegionStream;
        BiomeLayout layout = new BiomeLayout(new BiomeLayout.Source(files, dimensionRuntime, rng,
                new BiomePickFields(dimension, dimensionRuntime, rng)), preparedRegions,
                List.of(InferredType.LAND, InferredType.SEA, InferredType.SHORE));

        ProceduralStream<IrisBiome> landBiomeStream = regionStream
                .convert(region -> layout.regions().stream(region, InferredType.LAND))
                .convertAware2D(ProceduralStream::get);
        ProceduralStream<IrisBiome> seaBiomeStream = regionStream
                .convert(region -> layout.regions().stream(region, InferredType.SEA))
                .convertAware2D(ProceduralStream::get);
        ProceduralStream<IrisBiome> shoreBiomeStream = regionStream
                .convert(region -> layout.regions().stream(region, InferredType.SHORE))
                .convertAware2D(ProceduralStream::get);

        Map<InferredType, ProceduralStream<IrisBiome>> inferredStreams = new HashMap<>();
        inferredStreams.put(InferredType.LAND, landBiomeStream);
        inferredStreams.put(InferredType.SEA, seaBiomeStream);
        inferredStreams.put(InferredType.SHORE, shoreBiomeStream);

        ProceduralStream<InferredType> bridgeStream = focusBiome == null
                ? ContinentGenerator.types(dimension, rng, dimensionRuntime)
                : ProceduralStream.of(
                        (x, z) -> focusBiome.getInferredType(),
                        Interpolated.of(value -> 0D, value -> focusBiome.getInferredType())
                );

        ProceduralStream<IrisBiome> proceduralBaseBiomeStream = focusBiome == null
                ? bridgeStream
                        .convertAware2D((continent, x, z) -> {
                            InferredType type = layout.regions().sealess()
                                    ? layout.regions().baseType(regionStream.get(x, z), continent)
                                    : continent;
                            ProceduralStream<IrisBiome> stream = inferredStreams.get(type);
                            return stream != null
                                    ? stream.get(x, z)
                                    : inferredStreams.get(InferredType.LAND).get(x, z);
                        })
                        .convertAware2D(layout::implode)
                : ProceduralStream.of(
                        (x, z) -> focusBiome,
                        Interpolated.of(value -> 0D, value -> focusBiome)
                );
        ProceduralStream<IrisBiome> baseBiomeStream = focusBiome == null
                ? GenerationStreams.cache2D(proceduralBaseBiomeStream
                        .convertAware2D((biome, x, z) -> mappedBiome(imageMapRuntime, biome, x, z)), cachePrefix + "ImageMappedBaseBiomeStream", engine)
                : proceduralBaseBiomeStream;

        ProceduralStream<Double> overlayStream = BaseHeights.overlay(dimension, rng, dimensionRuntime);

        long heightSeed = engine.getSeedManager().getHeight() ^ seedOffset;
        TerrainProgram terrainProgram = TerrainProgram.compile(
                generator -> dimensionRuntime, terrainGenerators.generators(), heightSeed + 239945);
        BoundsBlend.Links links = (group, x, z) -> {
            try {
                IrisBiome biome = baseBiomeStream.get(x, z);
                return biome == null ? GeneratorBounds.NONE : terrainGenerators.links(group, biome);
            } catch (Throwable e) {
                GenerationFailures.rethrowEngineFailure(e);
                IrisLogging.reportError(e);
                return GeneratorBounds.NONE;
            }
        };
        ProceduralStream<Double> heightStream = GenerationStreams.cache2DDouble(ProceduralStream.of((x, z) -> {
            IrisBiome biome = baseBiomeStream.get(x, z);
            if (biome == null) {
                return mappedTerrainHeight(imageMapRuntime, fluidHeight, x, z);
            }
            double interpolatedHeight;
            HeightScratch scratch = HeightScratch.POOL.borrow();
            try {
                scratch.blend.begin();
                for (int group = 0; group < terrainGenerators.groups(); group++) {
                    scratch.blend.add(terrainGenerators, group, x, z, links);
                }
                scratch.column.clear();
                scratch.column.append(scratch.blend.result());
                interpolatedHeight = scratch.column.height(terrainProgram, scratch.noise, x, z);
            } finally {
                HeightScratch.POOL.release(scratch);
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
                    IrisBiome resolvedBiome = SurfaceBiomes.resolve(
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
                            : layout.implode(resolvedBiome, x, z);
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
