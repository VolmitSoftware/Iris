package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.stream.RarityStream;
import art.arcane.iris.generation.terrain.ContinentGenerator;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.function.Supplier;

/**
 * The noise and the biome lists that pick a spot's region, continent and biome. Registrants the version-content gate
 * excluded cannot generate on this Minecraft version, so they leave every list.
 */
final class BiomePicking {
    private static final int REGION_STYLE_SEED = 883;
    private static final InferredType[] PRELOAD_ORDER = {
            InferredType.LAND,
            InferredType.CAVE,
            InferredType.SEA,
            InferredType.SHORE
    };

    private final Supplier<IrisDimension> dimension;
    private final IrisData data;
    private final RNG rng;
    private final PackRuntime packRuntime;
    private final IrisBiome emptyCaveBiome = new IrisBiome().setInferredType(InferredType.CAVE);

    BiomePicking(Supplier<IrisDimension> dimension, IrisData data, RNG rng, PackRuntime packRuntime) {
        this.dimension = dimension;
        this.data = data;
        this.rng = rng;
        this.packRuntime = packRuntime;
    }

    IrisDimension dimension() {
        return dimension.get();
    }

    IrisData data() {
        return data;
    }

    /** Loads every biome list of the region before any stream reads it. */
    void preload(IrisRegion region) {
        for (InferredType inferredType : PRELOAD_ORDER) {
            load(region, inferredType);
        }
    }

    /** The region's biomes of this type in the order their rarities split the picking noise. */
    KList<IrisBiome> load(IrisRegion region, InferredType inferredType) {
        KList<IrisBiome> inferred = new KList<>();
        for (IrisBiome biome : data.getBiomeLoader().loadAll(biomeKeys(region, inferredType))) {
            if (biome.isCompatExcluded()) {
                continue;
            }
            inferred.add(biome.withInferredType(inferredType));
        }
        return inferred;
    }

    InferredBiomeStreams compileAll(Iterable<IrisRegion> regions) {
        return InferredBiomeStreams.compile(regions, this::compile);
    }

    private ProceduralStream<IrisBiome> compile(IrisRegion region, InferredType inferredType) {
        ProceduralStream<Double> noise = pickNoise(region, inferredType);
        KList<IrisBiome> biomes = load(region, inferredType);
        return switch (inferredType) {
            case CAVE -> new RarityStream<>(noise, biomes).onNull(emptyCaveBiome);
            case LAND -> new RarityStream<>(noise, requireLandBiomes(region, biomes));
            case SEA, SHORE -> biomes.isEmpty() ? InferredBiomeStreams.NO_BIOMES : new RarityStream<>(noise, biomes);
        };
    }

    /**
     * The noise that picks one of the region's biomes of this type, before rarity splits it. Image maps and the
     * studio biome buffet bypass it.
     */
    ProceduralStream<Double> pickNoise(IrisRegion region, InferredType inferredType) {
        IrisDimension pickingDimension = dimension.get();
        return switch (inferredType) {
            case CAVE -> pickingDimension.getCaveBiomeStyle()
                    .create(rng.nextParallelRNG(InferredType.CAVE.ordinal()), packRuntime).stream()
                    .zoom(pickingDimension.getBiomeZoom())
                    .zoom(region.getCaveBiomeZoom());
            case LAND -> pickingDimension.getLandBiomeStyle()
                    .create(rng.nextParallelRNG(InferredType.LAND.ordinal()), packRuntime).stream()
                    .zoom(pickingDimension.getBiomeZoom())
                    .zoom(pickingDimension.getLandZoom())
                    .zoom(region.getLandBiomeZoom());
            case SEA -> pickingDimension.getSeaBiomeStyle()
                    .create(rng.nextParallelRNG(InferredType.SEA.ordinal()), packRuntime).stream()
                    .zoom(pickingDimension.getBiomeZoom())
                    .zoom(pickingDimension.getSeaZoom())
                    .zoom(region.getSeaBiomeZoom());
            case SHORE -> pickingDimension.getShoreBiomeStyle()
                    .create(rng.nextParallelRNG(InferredType.SHORE.ordinal()), packRuntime).stream()
                    .zoom(pickingDimension.getBiomeZoom())
                    .zoom(region.getShoreBiomeZoom());
        };
    }

    /** The noise whose rarity split picks the region. */
    ProceduralStream<Double> regionStyle() {
        return dimension.get().getRegionStyle().create(rng.nextParallelRNG(REGION_STYLE_SEED), packRuntime).stream()
                .zoom(dimension.get().getRegionZoom());
    }

    /** Whether the continent puts a spot in its region's land or sea list. */
    ProceduralStream<InferredType> continents() {
        return ContinentGenerator.create(dimension.get(), rng, packRuntime).stream()
                .convert(value -> value >= dimension.get().getLandChance() ? InferredType.SEA : InferredType.LAND);
    }

    /** The dimension's regions in the order their rarities split the region noise. */
    KList<IrisRegion> regions() {
        KList<IrisRegion> regions = new KList<>();
        for (IrisRegion region : data.getRegionLoader().loadAll(dimension.get().getRegions())) {
            if (!region.isCompatExcluded()) {
                regions.add(region);
            }
        }
        return regions;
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

    private static KList<String> biomeKeys(IrisRegion region, InferredType inferredType) {
        return switch (inferredType) {
            case CAVE -> region.getCaveBiomes();
            case LAND -> region.getLandBiomes();
            case SEA -> region.getSeaBiomes();
            case SHORE -> region.getShoreBiomes();
        };
    }
}
