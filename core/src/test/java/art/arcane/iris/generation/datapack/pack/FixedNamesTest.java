package art.arcane.iris.generation.datapack.pack;

import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;

/** The files of the game that are read although no file of the pack names them. */
public final class FixedNamesTest {
    private static final String GAME = "data/minecraft/";

    /** Files that write down which of the game's were asked for. */
    private static final class Asked extends TreeMap<String, byte[]> {
        private static final long serialVersionUID = 1L;
        private final TreeSet<String> game = new TreeSet<>();

        @Override
        public byte[] get(Object path) {
            if (path.toString().startsWith(GAME)) {
                game.add(path.toString());
            }
            return super.get(path);
        }

        private void put(String path, String text) {
            put(path, text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static Set<String> paths(String folder, List<String> ids) {
        Set<String> paths = new TreeSet<>();
        ids.forEach(id -> paths.add(GAME + folder + '/' + id.substring("minecraft:".length()) + ".json"));
        return paths;
    }

    @Test
    public void aDimensionAsksForThemAndForNothingElse() {
        Set<String> expected = paths("worldgen/noise", FixedNames.noises());
        expected.addAll(paths("worldgen/biome", FixedNames.endBiomes()));
        expected.addAll(paths("tags/block", FixedNames.blockTags(PackFormat.CURRENT)));
        Asked files = new Asked();
        paths("worldgen/noise", FixedNames.noises()).forEach(path -> files.put(path, "{\"base_octave\": -4}"));
        paths("worldgen/biome", FixedNames.endBiomes()).forEach(path ->
                files.put(path, "{\"has_precipitation\": false, \"temperature\": 0.8, \"downfall\": 0, \"carvers\": []}"));
        paths("tags/block", FixedNames.blockTags(PackFormat.CURRENT)).forEach(path -> files.put(path, "{\"values\": []}"));
        files.put("data/t/dimension/d.json", """
                {"type": {"min_y": 0, "height": 32}, "generator": {"type": "noise", "biome_source": {"type": "the_end"}, "settings": {
                 "noise": {"min_y": 0, "height": 32}, "sea_level": 8, "legacy_random_source": false, "default_fluid": "water",
                 "material_rule": {"type": "sequence", "sequence": [{"type": "bandlands"}, {"type": "block", "result_state": "stone"}]},
                 "aquifers": {"barrier": 0, "fluid_level_floodedness": 0, "fluid_level_spread": 0, "lava": 0, "exclusion": 0, "surface_level": 16},
                 "noise_router": {"temperature": 0, "vegetation": 0, "continents": 0, "erosion": 0, "depth": 0, "ridges": 0, "chunk_surface_level": 16,
                  "final_density": 1}}}}""");
        LandDimension.load(new PackStack(List.of(PackFiles.of("game", PackFormat.CURRENT, files))), "t:d", LandDimension.NORMAL, 1L)
                .generator().chunk(0, 0);
        assertEquals(expected, files.game);
    }

    @Test
    public void olderGamesHaveOtherTags() {
        for (int format : List.of(48, 101, 107, 121, 129)) {
            Asked files = new Asked();
            Set<String> tags = paths("tags/block", FixedNames.blockTags(PackFormat.of(format)));
            tags.forEach(path -> files.put(path, "{\"values\": []}"));
            new BlockStates(new PackStack(List.of(PackFiles.of("game", PackFormat.of(format), files)))).id("minecraft:stone");
            assertEquals("format " + format, tags, files.game);
        }
    }
}
