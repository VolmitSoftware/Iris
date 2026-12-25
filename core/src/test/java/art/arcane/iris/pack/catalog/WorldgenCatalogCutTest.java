package art.arcane.iris.pack.catalog;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class WorldgenCatalogCutTest {
    private final JsonObject cut = WorldgenCatalogCut.of(new WorldgenCatalog(WorldgenCatalog.FORMAT, "26.4.1", "fabric", 1234L, "abc",
            List.of(new CatalogNamespace("craft", "Craft", "1.0"), new CatalogNamespace("irisworldgen", "Iris", "5.0"), new CatalogNamespace("minecraft", "Minecraft", "26.4.1")),
            List.of(biome("craft:marsh"), biome("iris:biomes/a"), biome("minecraft:plains")),
            List.of(feature("craft:ore"), feature("minecraft:ore_iron")),
            List.of(structure("craft:hut"), structure("minecraft:village_plains")),
            List.of(new CatalogDimensionType("craft:sky", 0, 256, 256, new JsonObject()), new CatalogDimensionType("irisworldgen:a", 0, 256, 256, new JsonObject()),
                    new CatalogDimensionType("minecraft:overworld", -64, 384, 384, new JsonObject())),
            List.of(new CatalogLevelStem("craft:sky", "craft:sky", "minecraft:noise", "minecraft:fixed", null),
                    new CatalogLevelStem("minecraft:overworld", "minecraft:overworld", "minecraft:noise", "minecraft:multi_noise", null)),
            Map.of("minecraft:logs", List.of("minecraft:oak_log"), "craft:hosts", List.of("minecraft:stone"))));

    @Test public void onlyTheContentOfModsIsKept() {
        for (String part : List.of("placedFeatures", "structures", "dimensionTypes", "levelStems")) {
            assertEquals(part, 1, cut.getAsJsonArray(part).size());
        }
        assertEquals("[{\"namespace\":\"craft\",\"displayName\":\"Craft\",\"version\":\"1.0\"}]", cut.get("namespaces").toString());
        assertEquals(List.of("craft:marsh", "minecraft:plains"), keys(cut.getAsJsonArray("biomes")));
        assertEquals("{\"craft:hosts\":[\"minecraft:stone\"],\"minecraft:logs\":[\"minecraft:oak_log\"]}", cut.get("blockTags").toString());
        assertFalse(cut.has("capturedAtEpochMillis"));
    }

    @Test public void aBiomeOfMinecraftKeepsItsClimateAndWhatModsAdd() {
        assertEquals("{\"key\":\"minecraft:plains\",\"temperature\":0.5,\"downfall\":0.25,\"hasPrecipitation\":true,"
                + "\"tags\":[\"minecraft:is_overworld\"],\"featureSteps\":[[],[\"craft:ore\"]]}", cut.getAsJsonArray("biomes").get(1).toString());
        JsonObject marsh = cut.getAsJsonArray("biomes").get(0).getAsJsonObject();
        assertEquals("[[\"minecraft:lake\"],[\"craft:ore\",\"minecraft:ore_iron\"]]", marsh.get("featureSteps").toString());
        assertEquals("{\"a\":1}", marsh.get("definition").toString());
    }

    private static CatalogBiome biome(String key) {
        JsonObject definition = new JsonObject();
        definition.addProperty("a", 1);
        return new CatalogBiome(key, 0.5F, 0.25F, true, List.of("minecraft:is_overworld"),
                List.of(List.of("minecraft:lake"), List.of("craft:ore", "minecraft:ore_iron")), List.of(), definition);
    }

    private static CatalogPlacedFeature feature(String key) {
        return new CatalogPlacedFeature(key, key, "minecraft:ore", new JsonObject(), null);
    }

    private static CatalogStructure structure(String key) {
        return new CatalogStructure(key, "minecraft:jigsaw", "surface_structures", "none", "minecraft:has_structure/a", List.of(), List.of());
    }

    private static List<String> keys(JsonArray entries) {
        List<String> keys = new ArrayList<>();
        for (JsonElement entry : entries) {
            keys.add(entry.getAsJsonObject().get("key").getAsString());
        }
        return keys;
    }
}
