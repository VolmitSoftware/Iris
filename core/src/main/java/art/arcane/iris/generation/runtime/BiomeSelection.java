package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.bake.BakePlane;
import art.arcane.iris.generation.bake.ChunkBakeCache;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.image.IrisImageMapApplication;
import art.arcane.iris.generation.image.IrisImageMapRuntime;
import art.arcane.iris.generation.stream.BakedStream;
import art.arcane.iris.generation.stream.GenerationStreams;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.RegionSelection;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;

import java.util.EnumMap;
import java.util.Map;

/**
 * The streams that choose a spot's region and base biome: the region noise, each region's pick from its cave, land,
 * sea and shore lists, the continent that sends a spot to the land or sea list, and the base biome once child biomes
 * and image maps replace the pick. A focus pins them instead.
 */
final class BiomeSelection {
    private final InferredBiomeStreams inferred;
    private final BiomeChildSelector childSelector;
    private final BiomeFocus focus;
    private final IrisImageMapRuntime imageMaps;
    private final ProceduralStream<Double> regionStyle;
    private final ProceduralStream<Double> regionIdentity;
    private final ProceduralStream<IrisRegion> regionSource;
    private final ProceduralStream<IrisRegion> regions;
    private final ProceduralStream<IrisRegion> contextRegions;
    private final ProceduralStream<IrisBiome> caveSource;
    private final Map<InferredType, ProceduralStream<IrisBiome>> picksByType = new EnumMap<>(InferredType.class);
    private final ProceduralStream<InferredType> continents;
    private final ProceduralStream<InferredType> baseTypes;
    private final ProceduralStream<IrisBiome> baseBiomeSource;
    private final ProceduralStream<IrisBiome> baseBiomes;

    BiomeSelection(Engine engine, BiomePicking picking, InferredBiomeStreams inferred, BiomeFocus focus,
                   ChunkBakeCache bakeCache, BiomeChildSelector childSelector, IrisImageMapRuntime imageMaps) {
        this.inferred = inferred;
        this.childSelector = childSelector;
        this.focus = focus;
        this.imageMaps = imageMaps;
        regionStyle = picking.regionStyle();
        regionIdentity = regionStyle.fit(Integer.MIN_VALUE, Integer.MAX_VALUE);
        regionSource = focus.regions() != null ? focus.regions()
                : RegionSelection.select(new RegionSelection.Options(
                        picking.dimension(), picking.data(), regionStyle, imageMaps, null));
        regions = focus.regions() != null ? focus.regions() : new BakedStream<>(bakeCache, BakePlane.REGION, regionSource);
        contextRegions = GenerationStreams.contextInjecting(regions, engine, (c, x, z) -> c.getRegion().get(x, z));
        caveSource = regionPicks(InferredType.CAVE);
        picksByType.put(InferredType.CAVE, new BakedStream<>(bakeCache, BakePlane.CAVE_BIOME, caveSource));
        picksByType.put(InferredType.LAND, regionPicks(InferredType.LAND));
        picksByType.put(InferredType.SEA, regionPicks(InferredType.SEA));
        picksByType.put(InferredType.SHORE, regionPicks(InferredType.SHORE));
        continents = focus.pinsBiomes() ? focus.biomes().convert(IrisBiome::getInferredType) : picking.continents();
        baseTypes = focus.pinsBiomes() || !inferred.lacks(InferredType.SEA) ? continents : sealessBaseTypes();
        ProceduralStream<IrisBiome> proceduralBaseBiomes = focus.pinsBiomes() ? focus.biomes() : proceduralBaseBiomes();
        baseBiomeSource = focus.pinsBiomes() || !imageMaps.has(IrisImageMapApplication.BIOME)
                ? proceduralBaseBiomes : imageMapped(imageMaps, proceduralBaseBiomes);
        baseBiomes = focus.pinsBiomes() ? focus.biomes() : new BakedStream<>(bakeCache, BakePlane.BASE_BIOME, baseBiomeSource);
    }

    BiomeFocus focus() {
        return focus;
    }

    ProceduralStream<Double> regionStyle() {
        return regionStyle;
    }

    ProceduralStream<Double> regionIdentity() {
        return regionIdentity;
    }

    ProceduralStream<IrisRegion> regionSource() {
        return regionSource;
    }

    ProceduralStream<IrisRegion> regions() {
        return regions;
    }

    /** The region at the spot, read from the generating chunk's context when one is open. */
    IrisRegion contextRegionAt(double x, double z) {
        return contextRegions.get(x, z);
    }

    ProceduralStream<IrisBiome> caveSource() {
        return caveSource;
    }

    /** The biome each spot's region picks from its list of this type. */
    ProceduralStream<IrisBiome> picks(InferredType inferredType) {
        return picksByType.get(inferredType);
    }

    /** The biome the given region picks from its list of this type, wherever the spot lies. */
    ProceduralStream<IrisBiome> picksIn(IrisRegion region, InferredType inferredType) {
        return inferred.stream(region, inferredType);
    }

    ProceduralStream<InferredType> continents() {
        return continents;
    }

    ProceduralStream<IrisBiome> baseBiomeSource() {
        return baseBiomeSource;
    }

    ProceduralStream<IrisBiome> baseBiomes() {
        return baseBiomes;
    }

    /** The biome list the given region picks this spot's base biome from. */
    InferredType baseTypeIn(IrisRegion region, double x, double z) {
        return baseTypes == continents ? continents.get(x, z) : inferred.baseType(region, continents.get(x, z));
    }

    /**
     * The base biome a spot gets in the given region, before the terrain height can move it to another biome list,
     * and the list it was picked from.
     */
    IrisComplex.BiomePick basePickIn(IrisRegion region, double x, double z) {
        if (focus.biome() != null) {
            return new IrisComplex.BiomePick(focus.biome(), focus.biome().getInferredType());
        }
        InferredType type = baseTypeIn(region, x, z);
        return new IrisComplex.BiomePick(childSelector.implode(picksIn(region, type).get(x, z), x, z), type);
    }

    /** Whether image maps paint biomes over the noise anywhere. */
    boolean mapsBiomes() {
        return imageMaps.has(IrisImageMapApplication.BIOME);
    }

    /** The biome an image map paints at the spot, or null where none does. */
    IrisBiome mappedBiomeAt(double x, double z) {
        return imageMaps.sampleBiome(x, z);
    }

    /** The child biome the spot settles on after every child hop. */
    IrisBiome implode(IrisBiome biome, double x, double z) {
        return childSelector.implode(biome, x, z);
    }

    /** The child the spot takes one hop down from the parent, or the parent itself. */
    IrisBiome pickChild(IrisBiome parent, double x, double z) {
        return childSelector.pickChild(parent, x, z);
    }

    /** The biome the noise picks for the spot's base, before child biomes replace it. */
    IrisBiome pickedBaseBiome(double x, double z) {
        return picksByType.get(baseTypes.get(x, z)).get(x, z);
    }

    private ProceduralStream<IrisBiome> regionPicks(InferredType inferredType) {
        return contextRegions
                .convert(region -> picksIn(region, inferredType))
                .convertAware2D(ProceduralStream::get);
    }

    /** A region without sea biomes picks its continental sea from its land biomes. */
    private ProceduralStream<InferredType> sealessBaseTypes() {
        return ProceduralStream.of(
                (x, z) -> inferred.baseType(contextRegions.get(x, z), continents.get(x, z)),
                (x, y, z) -> inferred.baseType(contextRegions.get(x, z), continents.get(x, y, z)),
                Interpolated.of(value -> 0D, value -> null));
    }

    private ProceduralStream<IrisBiome> proceduralBaseBiomes() {
        return ProceduralStream.of(
                (x, z) -> childSelector.implode(pickedBaseBiome(x, z), x, z),
                (x, y, z) -> childSelector.implode(picksByType.get(baseTypes.get(x, y, z)).get(x, z), x, z),
                Interpolated.of(value -> 0D, value -> null));
    }

    private static ProceduralStream<IrisBiome> imageMapped(IrisImageMapRuntime imageMaps, ProceduralStream<IrisBiome> procedural) {
        return ProceduralStream.of((x, z) -> {
            IrisBiome mapped = imageMaps.sampleBiome(x, z);
            return mapped == null ? procedural.get(x, z) : mapped;
        }, (x, y, z) -> {
            IrisBiome mapped = imageMaps.sampleBiome(x, z);
            return mapped == null ? procedural.get(x, y, z) : mapped;
        }, procedural);
    }
}
