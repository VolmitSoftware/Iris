package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.pack.DataFile;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.Json;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The files of a made-up dimension that the interpreter makes real chunks of: hills from about 45 to 115 with caves that
 * break through the ground, a sea up to 62, grass, dirt, gravel under water, a floor of bedrock and two biomes.
 */
public final class SampleHills implements DataFiles {
    public static final String DIMENSION = "sample:hills";
    public static final String MEADOW = "sample:meadow";
    public static final String HEATH = "sample:heath";
    public static final int MIN_Y = -64;
    public static final int HEIGHT = 384;
    /** The first height above the sea. */
    public static final int SEA_LEVEL = 63;
    /** Everything the ground is made of. */
    public static final Set<String> GROUND = Set.of("minecraft:bedrock", "minecraft:stone", "minecraft:dirt", "minecraft:grass_block",
            "minecraft:gravel");

    private final Map<String, Json> files = new HashMap<>();

    public SampleHills() {
        this(Map.of());
    }

    /** @param others more files, by registry, a slash and the id */
    public SampleHills(Map<String, String> others) {
        this(others, 20, 140);
    }

    /** The same hills 240 blocks higher, where many end at the top of the dimension. */
    public static SampleHills high() {
        return new SampleHills(Map.of(), 260, 380);
    }

    /** The ground lies between two heights, about in the middle. */
    private SampleHills(Map<String, String> others, int rock, int air) {
        add("dimension/" + DIMENSION, """
                {"type": {"min_y": %1$d, "height": %2$d}, "generator": {"type": "minecraft:noise",
                 "biome_source": {"type": "minecraft:checkerboard", "biomes": ["%3$s", "%4$s"], "scale": 2},
                 "settings": "%5$s"}}""".formatted(MIN_Y, HEIGHT, MEADOW, HEATH, DIMENSION));
        add("worldgen/noise_settings/" + DIMENSION, """
                {"noise": {"min_y": %d, "height": %d}, "sea_level": %d, "legacy_random_source": false, "default_fluid": "minecraft:water",
                 "noise_router": {"temperature": 0, "vegetation": 0, "continents": 0, "erosion": 0, "depth": 0, "ridges": 0,
                  "chunk_surface_level": 0, "final_density": {"type": "minecraft:min",
                   "left": {"type": "minecraft:add",
                    "left": {"type": "minecraft:gradient", "axis": "y", "from_coordinate": %d, "to_coordinate": %d, "from_value": 1, "to_value": -1},
                    "right": {"type": "minecraft:mul", "left": 0.6, "right": {"type": "minecraft:noise", "noise": "sample:hills", "xz_scale": 1, "y_scale": 0}}},
                   "right": {"type": "minecraft:sub", "left": {"type": "minecraft:abs",
                    "input": {"type": "minecraft:noise", "noise": "sample:caves", "xz_scale": 1, "y_scale": 2}}, "right": 0.06}}},
                 "material_rule": {"type": "minecraft:sequence", "sequence": [
                  {"type": "minecraft:condition", "if_true": {"type": "minecraft:vertical_gradient", "random_name": "sample:floor",
                    "true_at_and_below": {"above_bottom": 0}, "false_at_and_above": {"above_bottom": 5}},
                   "then_run": {"type": "minecraft:block", "result_state": "minecraft:bedrock"}},
                  {"type": "minecraft:condition", "if_true": {"type": "minecraft:stone_depth", "surface_type": "floor", "offset": 0,
                    "add_surface_depth": false, "secondary_depth_range": 0},
                   "then_run": {"type": "minecraft:sequence", "sequence": [
                    {"type": "minecraft:condition", "if_true": {"type": "minecraft:water", "offset": 0, "surface_depth_multiplier": 0, "add_stone_depth": false},
                     "then_run": {"type": "minecraft:block", "result_state": "minecraft:grass_block"}},
                    {"type": "minecraft:block", "result_state": "minecraft:gravel"}]}},
                  {"type": "minecraft:condition", "if_true": {"type": "minecraft:stone_depth", "surface_type": "floor", "offset": 3,
                    "add_surface_depth": false, "secondary_depth_range": 0},
                   "then_run": {"type": "minecraft:block", "result_state": "minecraft:dirt"}},
                  {"type": "minecraft:block", "result_state": "minecraft:stone"}]}}""".formatted(MIN_Y, HEIGHT, SEA_LEVEL, rock, air));
        add("worldgen/noise/sample:hills", "{\"base_octave\": -6, \"octave_count\": 3}");
        add("worldgen/noise/sample:caves", "{\"base_octave\": -5}");
        for (String biome : List.of(MEADOW, HEATH)) {
            add("worldgen/biome/" + biome, "{\"temperature\": 0.8, \"carvers\": []}");
        }
        others.forEach(this::add);
    }

    private void add(String path, String json) {
        files.put(path, Json.parse(json));
    }

    /** The same dimension under another id. */
    public SampleHills named(String dimension) {
        files.put("dimension/" + dimension, files.get("dimension/" + DIMENSION));
        return this;
    }

    @Override
    public DataFile find(String registry, String id) {
        Json file = files.get(registry + '/' + id);
        if (file == null && registry.equals("worldgen/noise")) {
            file = Json.parse("{\"base_octave\": -6}");
        }
        return file == null ? null : new DataFile(id, id, file);
    }

    @Override
    public Set<String> ids(String registry) {
        return Set.of();
    }

    @Override
    public Set<String> tag(String registry, String id) {
        return id.equals("minecraft:blocks_motion_in_heightmap") ? GROUND : Set.of();
    }
}
