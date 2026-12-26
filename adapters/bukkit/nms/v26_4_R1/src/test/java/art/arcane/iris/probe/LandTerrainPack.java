package art.arcane.iris.probe;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A small datapack with the rules, conditions, biome sources and carvers that vanilla leaves out or uses in one way only. */
final class LandTerrainPack {
    private static final String ROOT = "data/land_test/";
    private static final String COLD_AND_DRY = """
            ["minecraft:badlands", "minecraft:eroded_badlands", "minecraft:frozen_ocean", "minecraft:deep_frozen_ocean", "minecraft:snowy_plains"]""";

    private LandTerrainPack() {
    }

    static Map<String, String> files() {
        Map<String, String> files = new LinkedHashMap<>();
        rules(files);
        files.put(ROOT + "worldgen/noise_settings/rules.json", settings(-32, 160, false, aquifers(), "\"land_test:all\""));
        files.put(ROOT + "worldgen/noise_settings/legacy.json", settings(-64, 256, true, "", "\"land_test:all\""));
        files.put(ROOT + "worldgen/noise_settings/high.json", settings(0, 384, false, aquifers(), "\"minecraft:overworld\""));
        files.put(ROOT + "worldgen/noise_settings/dug.json", settings(-64, 256, false, "", block("minecraft:stone")));
        files.put(ROOT + "worldgen/biome/hollow.json", """
                {"has_precipitation": true, "temperature": 0.1, "downfall": 0.5, "effects": {"water_color": "#3f76e4"},
                 "features": [], "carvers": [%s]}""".formatted(String.join(",", carvers())));
        files.put(ROOT + "dimension/checkerboard.json", dimension("minecraft:overworld", "land_test:rules", """
                {"type": "minecraft:checkerboard", "biomes": %s, "scale": 1}""".formatted(COLD_AND_DRY)));
        files.put(ROOT + "dimension/checkerboard_tag.json", dimension("minecraft:the_end", "land_test:legacy", """
                {"type": "checkerboard", "biomes": "#minecraft:is_ocean"}"""));
        files.put(ROOT + "dimension/listed.json", dimension("minecraft:overworld", "land_test:high", """
                {"type": "minecraft:multi_noise", "biomes": [%s, %s, %s, %s]}""".formatted(climate("minecraft:frozen_peaks", "[-1, 0]", "0"),
                climate("minecraft:mangrove_swamp", "[0, 1]", "0.2"), climate("minecraft:eroded_badlands", "0.4", "0"),
                climate("minecraft:ice_spikes", "0.5", "0"))));
        files.put(ROOT + "dimension/hollow.json", dimension("minecraft:overworld", "land_test:dug", """
                {"type": "minecraft:fixed", "biome": "land_test:hollow"}"""));
        files.put(ROOT + "dimension/end.json", dimension("minecraft:overworld", "land_test:legacy", """
                {"type": "minecraft:the_end"}"""));
        return files;
    }

    private static String dimension(String type, String settings, String source) {
        return """
                {"type": "%s", "generator": {"type": "minecraft:noise", "settings": "%s", "biome_source": %s}}""".formatted(type, settings, source);
    }

    private static String climate(String biome, String temperature, String offset) {
        return """
                {"biome": "%s", "parameters": {"temperature": %s, "humidity": [-1, 1], "continentalness": 0, "erosion": 0, "weirdness": 0,
                 "depth": 0, "offset": %s}}""".formatted(biome, temperature, offset);
    }

    private static String noise(String id, double scaleXz, double scaleY) {
        return """
                {"type": "minecraft:noise", "noise": "minecraft:%s", "xz_scale": %s, "y_scale": %s}""".formatted(id, scaleXz, scaleY);
    }

    private static String aquifers() {
        return """
                "aquifers": {"barrier": %s, "fluid_level_floodedness": %s, "fluid_level_spread": %s, "lava": %s,
                 "exclusion": %s, "surface_level": 70},""".formatted(noise("aquifer_barrier", 1D, 0.5D),
                noise("aquifer_fluid_level_floodedness", 2D, 0.67D), noise("aquifer_fluid_level_spread", 2D, 0.71D),
                noise("aquifer_lava", 1D, 1D), noise("ridge", 1D, 0D));
    }

    private static String settings(int minY, int height, boolean legacy, String aquifers, String rule) {
        String hills = """
                {"type": "minecraft:add", "left": {"type": "minecraft:gradient", "axis": "y", "from_coordinate": 20, "to_coordinate": 110,
                 "from_value": 0.7, "to_value": -0.7}, "right": {"type": "minecraft:mul", "left": 0.6, "right": %s}}""".formatted(noise("erosion", 6D, 0D));
        String land = """
                {"type": "minecraft:upscale", "x": {"mode": "interpolate_linear", "cell_size": 4}, "y": {"mode": "interpolate_linear", "cell_size": 8},
                 "z": {"mode": "interpolate_linear", "cell_size": 4}, "input": {"type": "minecraft:add", "left": %s,
                 "right": {"type": "minecraft:mul", "left": 1.3, "right": %s}}}""".formatted(hills, noise("cave_layer", 3D, 3D));
        return """
                {"noise": {"min_y": %d, "height": %d}, "sea_level": 57, "legacy_random_source": %s, "disable_mob_generation": false,
                 "default_fluid": {"id": "minecraft:water", "properties": {"level": "0"}}, "spawn_target": [], %s "material_rule": %s,
                 "noise_router": {"temperature": %s, "vegetation": %s, "continents": 0, "erosion": %s, "depth": 0, "ridges": 0,
                 "chunk_surface_level": {"type": "minecraft:add", "left": 58, "right": {"type": "minecraft:mul", "left": 30, "right": %s}},
                 "final_density": %s}}""".formatted(minY, height, legacy, aquifers, rule, noise("temperature", 4D, 0D), noise("vegetation", 4D, 0D),
                noise("erosion", 1D, 0D), noise("erosion", 6D, 0D), land);
    }

    private static String block(String state) {
        return """
                {"type": "minecraft:block", "result_state": %s}""".formatted(state.startsWith("{") ? state : '"' + state + '"');
    }

    private static String when(String condition, String rule) {
        return """
                {"type": "minecraft:condition", "if_true": %s, "then_run": %s}""".formatted(condition, rule);
    }

    private static String depth(String surface, int offset, boolean withDepth, int secondary) {
        return """
                {"type": "minecraft:stone_depth", "surface_type": "%s", "offset": %d, "add_surface_depth": %s, "secondary_depth_range": %d}"""
                .formatted(surface, offset, withDepth, secondary);
    }

    private static void rules(Map<String, String> files) {
        files.put(ROOT + "worldgen/material_condition/dry.json", """
                {"type": "minecraft:not", "invert": {"type": "minecraft:biome", "biome_is": "#minecraft:is_ocean"}}""");
        files.put(ROOT + "worldgen/material_rule/ore.json", """
                {"type": "minecraft:ore_vein", "density": %s, "richness": 0.4, "filler_gap": %s, "ore_block": "minecraft:gold_ore",
                 "raw_ore_block": "minecraft:raw_gold_block", "filler_block": "minecraft:andesite", "raw_ore_chance": 0.2}""".formatted(
                """
                {"type": "minecraft:add", "left": -0.3, "right": {"type": "minecraft:abs", "input": %s}}""".formatted(noise("ore_veininess", 3D, 3D)),
                noise("ore_gap", 2D, 2D)));
        List<String> rules = new ArrayList<>();
        rules.add(when("""
                {"type": "minecraft:vertical_gradient", "random_name": "land_test:floor", "true_at_and_below": {"above_bottom": 1},
                 "false_at_and_above": {"above_bottom": 6}}""", block("minecraft:bedrock")));
        rules.add(when("""
                {"type": "minecraft:y_above", "anchor": {"below_top": 40}, "surface_depth_multiplier": 3, "add_stone_depth": true}""",
                block("minecraft:packed_ice")));
        rules.add(when("{\"type\": \"minecraft:steep\"}", when(depth("floor", 1, false, 0), block("minecraft:tuff"))));
        rules.add(when("{\"type\": \"minecraft:hole\"}", when(depth("floor", 0, true, 0), block("minecraft:moss_block"))));
        rules.add(when("{\"type\": \"minecraft:temperature\"}", when(depth("floor", 0, false, 0), when("""
                {"type": "minecraft:noise_threshold", "noise": "minecraft:surface", "min_threshold": -0.2, "max_threshold": 0.3}""",
                block("minecraft:snow_block")))));
        rules.add(when("\"land_test:dry\"", when(depth("floor", 2, true, 6), when("{\"type\": \"minecraft:above_preliminary_surface\"}",
                "{\"type\": \"minecraft:bandlands\"}"))));
        rules.add(when("""
                {"type": "minecraft:water", "offset": -3, "surface_depth_multiplier": -2, "add_stone_depth": true}""",
                when(depth("floor", 0, true, 0), block("minecraft:dirt"))));
        rules.add(when("""
                {"type": "minecraft:not", "invert": {"type": "minecraft:water", "offset": -1, "surface_depth_multiplier": 0, "add_stone_depth": false}}""",
                when(depth("floor", 3, false, 0), block("minecraft:gravel"))));
        rules.add(when(depth("ceiling", 0, true, 4), block("{\"id\": \"minecraft:deepslate\", \"properties\": {\"axis\": \"x\"}}")));
        rules.add(when("""
                {"type": "minecraft:noise_threshold", "noise": "minecraft:surface", "is_3d": true, "min_threshold": 0.1, "max_threshold": 0.4}""",
                block("minecraft:granite")));
        rules.add("\"land_test:ore\"");
        rules.add(when("""
                {"type": "minecraft:y_above", "anchor": {"relative_to_sea_level": -50}, "surface_depth_multiplier": -4, "add_stone_depth": false}""",
                block("minecraft:stone")));
        files.put(ROOT + "worldgen/material_rule/all.json", """
                {"type": "minecraft:sequence", "sequence": [%s]}""".formatted(String.join(",\n", rules)));
    }

    private static List<String> carvers() {
        String listedCount = """
                {"type": "minecraft:weighted_list", "distribution": [{"data": 2, "weight": 3}, {"data": {"type": "minecraft:uniform",
                 "min_inclusive": 1, "max_inclusive": 5}, "weight": 2}, {"data": {"type": "minecraft:biased_to_bottom", "min_inclusive": 0,
                 "max_inclusive": 9}, "weight": 1}]}""";
        String listedHeight = """
                {"type": "minecraft:weighted_list", "distribution": [{"data": {"absolute": 30}, "weight": 1}, {"data": {"type": "minecraft:trapezoid",
                 "min_inclusive": {"above_bottom": 5}, "max_inclusive": {"absolute": 90}, "plateau": 20}, "weight": 4}]}""";
        String normal = """
                {"type": "minecraft:clamped_normal", "mean": 1, "deviation": 0.4, "min": 0.5, "max": 1.9}""";
        List<String> carvers = new ArrayList<>();
        carvers.add(cave(listedCount, listedHeight, normal, false));
        carvers.add(cave("""
                {"type": "minecraft:clamped", "min_inclusive": 1, "max_inclusive": 4, "source": {"type": "minecraft:clamped_normal", "mean": 2,
                 "deviation": 3, "min_inclusive": 0, "max_inclusive": 9}}""", """
                {"type": "minecraft:very_biased_to_bottom", "min_inclusive": {"above_bottom": 2}, "max_inclusive": {"below_top": 100}, "inner": 3}""",
                "1.25", true));
        carvers.add(cave("""
                {"type": "minecraft:trapezoid", "min": 0, "max": 6, "plateau": 2}""", """
                {"type": "minecraft:biased_to_bottom", "min_inclusive": {"absolute": -40}, "max_inclusive": {"relative_to_sea_level": 9}, "inner": 8}""",
                "{\"type\": \"minecraft:trapezoid\", \"min\": 0.6, \"max\": 1.8, \"plateau\": 0.3}", false));
        carvers.add("""
                {"type": "minecraft:canyon", "probability": 0.08, "y": {"type": "minecraft:uniform", "min_inclusive": {"absolute": 90},
                 "max_inclusive": {"absolute": 20}}, "vertical_rotation": %s, "shape": {"distance_factor": 0.9, "thickness": %s,
                 "width_smoothness": 1, "horizontal_radius_factor": %s, "vertical_radius_default_factor": 0.6, "vertical_radius_center_factor": 1.1,
                 "y_scale": %s}}""".formatted("{\"type\": \"minecraft:clamped_normal\", \"mean\": 0, \"deviation\": 0.2, \"min\": -0.3, \"max\": 0.3}",
                normal, normal, "{\"type\": \"minecraft:uniform\", \"min_inclusive\": 0.5, \"max_exclusive\": 3}"));
        return carvers;
    }

    private static String cave(String count, String height, String radius, boolean wide) {
        return """
                {"type": "minecraft:cave", "probability": 0.2, "count": %s, "y": %s, "thickness": %s, "weird_thickness_bias": %s,
                 "room_vertical_radius_multiplier": 0.5, "horizontal_radius_multiplier": %s, "vertical_radius_multiplier": %s,
                 "start_vertical_radius_multiplier": %s, "floor_level": -0.7}""".formatted(count, height, radius, wide, radius, radius,
                wide ? radius : "1");
    }
}
