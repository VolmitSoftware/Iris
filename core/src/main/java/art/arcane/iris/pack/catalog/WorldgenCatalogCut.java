package art.arcane.iris.pack.catalog;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/** The catalog in the form of {@link WorldgenCatalogStore}, without what every copy of Minecraft has and without the content of Iris. */
public final class WorldgenCatalogCut {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final Set<String> IRIS = Set.of("iris", "irisworldgen");

    private WorldgenCatalogCut() {
    }

    public static JsonObject of(WorldgenCatalog catalog) {
        JsonObject cut = new JsonObject();
        cut.addProperty("format", catalog.format());
        cut.addProperty("minecraftVersion", catalog.minecraftVersion());
        cut.addProperty("platform", catalog.platform());
        cut.add("namespaces", added(catalog.namespaces(), entry -> entry.namespace() + ":"));
        JsonArray biomes = new JsonArray();
        for (CatalogBiome biome : catalog.biomes()) {
            if (isMinecraft(biome.key())) {
                biomes.add(changes(biome));
            } else if (isAdded(biome.key())) {
                biomes.add(GSON.toJsonTree(biome));
            }
        }
        cut.add("biomes", biomes);
        cut.add("placedFeatures", added(catalog.placedFeatures(), CatalogPlacedFeature::key));
        cut.add("structures", added(catalog.structures(), CatalogStructure::key));
        cut.add("dimensionTypes", added(catalog.dimensionTypes(), CatalogDimensionType::key));
        cut.add("levelStems", added(catalog.levelStems(), CatalogLevelStem::key));
        cut.add("blockTags", GSON.toJsonTree(new TreeMap<>(catalog.blockTags())));
        return cut;
    }

    /** The climate and tags of a biome of Minecraft, and what mods put into it. */
    private static JsonObject changes(CatalogBiome biome) {
        JsonObject cut = new JsonObject();
        cut.addProperty("key", biome.key());
        cut.addProperty("temperature", biome.temperature());
        cut.addProperty("downfall", biome.downfall());
        cut.addProperty("hasPrecipitation", biome.hasPrecipitation());
        cut.add("tags", GSON.toJsonTree(biome.tags()));
        cut.add("featureSteps", GSON.toJsonTree(biome.featureSteps().stream()
                .map(step -> step.stream().filter(WorldgenCatalogCut::isAdded).toList()).toList()));
        return cut;
    }

    private static <T> JsonArray added(List<T> entries, Function<T, String> key) {
        JsonArray added = new JsonArray();
        entries.stream().filter(entry -> isAdded(key.apply(entry))).forEach(entry -> added.add(GSON.toJsonTree(entry)));
        return added;
    }

    private static boolean isMinecraft(String key) {
        return WorldgenCatalog.namespaceOf(key).equals("minecraft");
    }

    private static boolean isAdded(String key) {
        return !isMinecraft(key) && !IRIS.contains(WorldgenCatalog.namespaceOf(key));
    }
}
