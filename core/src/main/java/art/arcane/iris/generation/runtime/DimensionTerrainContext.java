package art.arcane.iris.generation.runtime;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.image.IrisImageMapRuntime;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.generation.terrain.Terrain3DRuntime;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.collection.KList;

import java.util.Collections;
import java.util.IdentityHashMap;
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
        return new DimensionTerrainContext(new CrossReferencedTerrain(engine, dimension, localHeight, minimumWorldHeight, cachePrefix,
                includeFluid).state());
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

    static double shapedHeight(Terrain3DRuntime runtime, double x, double z) {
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
        return TerrainSlopes.threeBlockSlope(sourceY,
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

    interface FluidBlockSampler {
        NativeBlockState sample(double x, double z);
    }

    record ContextState(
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
