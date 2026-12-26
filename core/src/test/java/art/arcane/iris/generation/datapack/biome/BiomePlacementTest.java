package art.arcane.iris.generation.datapack.biome;

import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.pack.FixedNames;
import art.arcane.iris.generation.datapack.pack.PackFiles;
import art.arcane.iris.generation.datapack.pack.PackFormat;
import art.arcane.iris.generation.datapack.pack.PackStack;
import art.arcane.iris.generation.datapack.terrain.LandChunk;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.datapack.terrain.LandGenerator;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Biomes that mods place in code, read from the file that the capture writes about them. */
public final class BiomePlacementTest {
    private static final String CLIMATE = """
            {"temperature": %s, "humidity": 0, "continentalness": 0, "erosion": 0, "depth": 0, "weirdness": 0, "offset": 0}""";
    private static final String LIST = "{\"type\": \"multi_noise\", \"biomes\": [" + entry("0", "t:own") + "]}";
    private static final String END = "{\"type\": \"the_end\"}";

    private double erosion;

    private static String entry(String temperature, String biome) {
        return "{\"parameters\": " + CLIMATE.formatted(temperature) + ", \"biome\": \"" + biome + "\"}";
    }

    private static void put(Map<String, byte[]> files, String path, String text) {
        files.put("data/" + path + ".json", text.getBytes(StandardCharsets.UTF_8));
    }

    private LandDimension land(String source, String placement) {
        Map<String, byte[]> files = new TreeMap<>();
        for (String biome : List.of("t/worldgen/biome/own", "t/worldgen/biome/one", "t/worldgen/biome/two", "t/worldgen/biome/three",
                "minecraft/worldgen/biome/the_end", "minecraft/worldgen/biome/end_highlands", "minecraft/worldgen/biome/end_midlands",
                "minecraft/worldgen/biome/small_end_islands", "minecraft/worldgen/biome/end_barrens")) {
            put(files, biome, "{\"has_precipitation\": false, \"temperature\": 0.8, \"downfall\": 0, \"carvers\": []}");
        }
        for (String noise : FixedNames.noises()) {
            put(files, noise.replace(":", "/worldgen/noise/"), "{\"base_octave\": -6}");
        }
        for (String tag : FixedNames.blockTags(PackFormat.CURRENT)) {
            put(files, tag.replace(":", "/tags/block/"), "{\"values\": []}");
        }
        put(files, "t/iris/biome_placement/d", placement);
        put(files, "t/dimension/d", """
                {"type": {"min_y": -16, "height": 64}, "generator": {"type": "noise", "biome_source": %s, "settings": {
                 "noise": {"min_y": 0, "height": 32}, "sea_level": 0, "legacy_random_source": false, "default_fluid": "air",
                 "material_rule": {"type": "block", "result_state": "stone"}, "noise_router": {"temperature": 0, "vegetation": 0, "continents": 0, "erosion": %s, "depth": 0,
                 "ridges": 0, "final_density": 1, "chunk_surface_level": 0}}}}""".formatted(source, erosion));
        return LandDimension.load(new PackStack(List.of(PackFiles.of("mods", PackFormat.CURRENT, files))), "t:d", LandDimension.NORMAL, 3L);
    }

    /** Which biomes lie in the cells of some chunks from a place on. */
    private static Set<String> biomes(LandDimension land, int chunkX) {
        LandGenerator generator = land.generator();
        Set<String> biomes = new TreeSet<>();
        for (int x = chunkX; x < chunkX + 40; x++) {
            LandChunk chunk = generator.chunk(x, -x);
            for (int cell = 0; cell < 16; cell++) {
                int biome = chunk.biome(cell >> 2, 3, cell & 3);
                assertEquals(biome, generator.biome((x << 4) + (cell >> 2) * 4, 13, (-x << 4) + (cell & 3) * 4));
                biomes.add(land.biomes().get(biome).id());
            }
        }
        return biomes;
    }

    private static List<String> all(LandDimension land) {
        return land.biomes().stream().map(LandBiome::id).toList();
    }

    @Test
    public void eachRegionHasBiomesOfItsOwn() {
        LandDimension land = land(LIST, """
                {"regions": {"size": 0, "list": [{"name": "t:own", "weight": 1}, {"name": "t:first", "weight": 1, "biomes": [%s, %s]},
                 {"name": "t:empty", "weight": 1, "biomes": []}, {"name": "t:second", "weight": 1, "biomes": [%s, %s]}]}}"""
                .formatted(entry("0", "t:two"), entry("1", "t:one"), entry("0.5", "t:own"), entry("0", "t:three")));
        assertEquals(List.of("t:own", "t:two", "t:one", "t:three"), all(land));
        assertEquals(Set.of("t:own", "t:two", "t:three"), biomes(land, -20));
    }

    @Test
    public void aRegionCanLeaveAPlaceToTheDimension() {
        LandDimension land = land(LIST, """
                {"regions": {"size": 0, "list": [{"name": "t:own", "weight": 0}, {"name": "t:first", "weight": 1, "biomes": [%s]}]}}"""
                .formatted(entry("0", "terrablender:deferred_placeholder")));
        assertEquals(List.of("t:own"), all(land));
        assertEquals(Set.of("t:own"), biomes(land, -20));
    }

    @Test
    public void theFirstRegionNamesTheBiomesOfTheGameToo() {
        LandDimension land = land("{\"type\": \"multi_noise\", \"biomes\": [" + entry("0", "t:own") + "]}", """
                {"regions": {"size": 0, "list": [{"name": "minecraft:nether", "weight": 1}, {"name": "t:first", "weight": 1, "biomes": [%s]}]}}"""
                .formatted(entry("0", "t:one")));
        // This pack has none of the five biomes of the Nether.
        assertEquals(List.of("t:own", "t:one"), all(land));
    }

    @Test
    public void areasOfTheEndTakeTheirBiomesFromAList() {
        String placement = """
                {"end": [{"area": "highlands", "size": 0, "biomes": [{"biome": "t:one", "weight": 1.0}]},
                 {"area": "midlands", "size": 0, "biomes": [{"biome": "minecraft:end_midlands", "weight": 10.0}, {"biome": "t:two", "weight": 10.0}]},
                 {"area": "edge", "size": 0, "biomes": [{"biome": "minecraft:end_barrens", "weight": 10.0}]},
                 {"area": "island", "size": 0, "biomes": [{"biome": "t:three", "weight": 10.0}]},
                 {"area": "midlands", "of": "minecraft:end_highlands", "biomes": [{"biome": "minecraft:end_midlands", "weight": 1.0}]}]}""";
        LandDimension land = land(END, placement);
        assertEquals(List.of("minecraft:the_end", "minecraft:end_highlands", "minecraft:end_midlands", "minecraft:small_end_islands",
                "minecraft:end_barrens", "t:one", "t:two", "t:three"), all(land));
        assertEquals(Set.of("minecraft:the_end"), biomes(land, -20));
        assertEquals(Set.of("minecraft:end_midlands", "t:two"), biomes(land, 100));
        erosion = 0.5D;
        assertEquals(Set.of("t:one"), biomes(land(END, placement), 100));
        erosion = -0.1D;
        assertEquals(Set.of("minecraft:end_barrens"), biomes(land(END, placement), 100));
        erosion = -0.5D;
        assertEquals(Set.of("t:three"), biomes(land(END, placement), 100));
    }

    @Test
    public void biomesOfTheEndCanStandForOthers() {
        String placement = """
                {"end": [{"area": "biomes", "of": "minecraft:end_highlands", "biomes": [{"biome": "minecraft:end_highlands", "weight": 1.0},
                  {"biome": "t:one", "weight": 9.0}]},
                 {"area": "biomes", "of": "minecraft:the_end", "biomes": [{"biome": "minecraft:the_end", "weight": 1.0}]},
                 {"area": "midlands", "of": "minecraft:end_highlands", "biomes": [{"biome": "minecraft:end_midlands", "weight": 1.0}]},
                 {"area": "midlands", "of": "t:one", "biomes": [{"biome": "t:two", "weight": 0.5}]}]}""";
        assertEquals(Set.of("minecraft:the_end"), biomes(land(END, placement), -20));
        assertEquals(Set.of("minecraft:end_midlands", "t:two"), biomes(land(END, placement), 100));
        erosion = 0.5D;
        assertEquals(Set.of("minecraft:end_highlands", "t:one"), biomes(land(END, placement), 100));
        // No biome has barrens of its own.
        erosion = -0.1D;
        assertEquals(Set.of("minecraft:end_barrens"), biomes(land(END, placement), 100));
    }

    @Test
    public void aPlacementThatDoesNotFitIsRefused() {
        String regions = """
                {"regions": {"size": 0, "list": [{"name": "t:own", "weight": 1}]}}""";
        String message = assertThrows(DatapackException.class, () -> land(END, regions)).getMessage();
        assertTrue(message, message.contains("biome_placement/d.json") && message.contains("the_end"));
        String unknown = assertThrows(DatapackException.class, () -> land(END, "{\"end\": [{\"area\": \"moon\", \"size\": 1, \"biomes\": []}]}")).getMessage();
        assertTrue(unknown, unknown.contains("moon"));
    }

    @Test
    public void aDimensionCanBeTallerThanItsGround() {
        LandDimension land = land(LIST, "{\"regions\": {\"size\": 0, \"list\": [{\"name\": \"t:own\", \"weight\": 1}]}}");
        assertEquals(List.of(-16, 64, 0, 32), List.of(land.minY(), land.height(), land.groundMinY(), land.groundHeight()));
    }
}
