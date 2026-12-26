package art.arcane.iris.generation.land;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisVanillaBiomeTags;
import art.arcane.iris.generation.datapack.biome.LandBiome;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.FixedNames;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.data.VanillaBiomeColors;
import art.arcane.volmlib.util.inventorygui.RandomColor;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/** One IrisBiome without content for each biome of the lands, so that everything that asks for a biome gets one. */
public final class LandBiomes {
    private static final String BIOMES = "worldgen/biome";
    private static final List<String> SEAS = List.of(FixedNames.IS_OCEAN, FixedNames.IS_DEEP_OCEAN, FixedNames.IS_RIVER);
    private static final List<String> SHORES = List.of(FixedNames.IS_BEACH);
    private static final Map<String, IrisBiome> NAMED = new ConcurrentHashMap<>();

    private final IrisBiome[][] lands;

    /** @param lands what {@link #of(LandDimension, DataFiles)} gives for each land, in the order of their ids */
    LandBiomes(List<IrisBiome[]> lands) {
        this.lands = lands.toArray(IrisBiome[][]::new);
    }

    public static IrisBiome[] of(LandDimension source, DataFiles files) {
        return source.biomes().stream().map(LandBiome::id)
                .map(key -> empty(key, tag -> files.isTagged(BIOMES, tag, key))).toArray(IrisBiome[]::new);
    }

    /** @param biome a number of the land's {@code biomes()} */
    public IrisBiome of(Land land, int biome) {
        return lands[land.id()][biome];
    }

    /** The same for a biome of which only the key is known. Seas and shores are told apart for Minecraft's own biomes alone. */
    public static IrisBiome named(String key) {
        return NAMED.computeIfAbsent(key, name -> empty(name, IrisVanillaBiomeTags.tagsFor(name)::contains));
    }

    /** The color of a biome on maps, as 0xRRGGBB. */
    public static int color(String key) {
        Integer color = VanillaBiomeColors.getColor(key);
        return (color == null ? new RandomColor(key.hashCode()).randomColor() : color) & 0xFFFFFF;
    }

    /** Whether a biome stands for one of a land. Pack keys never hold a colon. */
    public static boolean isLand(IrisBiome biome) {
        String key = biome.getLoadKey();
        return key != null && key.indexOf(':') >= 0;
    }

    private static IrisBiome empty(String key, Predicate<String> tagged) {
        IrisBiome biome = new IrisBiome();
        biome.setLoadKey(key);
        biome.setName(key);
        biome.setDerivative(key);
        biome.setLayers(new KList<>());
        biome.setGenerators(new KList<>());
        biome.setColor("#%06x".formatted(color(key)));
        return biome.setInferredType(SEAS.stream().anyMatch(tagged) ? InferredType.SEA
                : SHORES.stream().anyMatch(tagged) ? InferredType.SHORE : InferredType.LAND);
    }
}
