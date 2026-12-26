package art.arcane.iris.generation.datapack.material;

import art.arcane.iris.generation.datapack.biome.LandBiome;
import art.arcane.iris.generation.datapack.density.DensityCompiler;
import art.arcane.iris.generation.datapack.density.DensityNode;
import art.arcane.iris.generation.datapack.height.Anchor;
import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.material.MaterialProgram.Step;
import art.arcane.iris.generation.datapack.noise.NormalNoise;
import art.arcane.iris.generation.datapack.noise.WorldNoise;
import art.arcane.iris.generation.datapack.pack.DataFile;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.random.PositionalRandom;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Turns the material rules of a dimension into a {@link MaterialProgram}. */
public final class MaterialCompiler {
    private static final String RULES = "worldgen/material_rule";
    private static final String CONDITIONS = "worldgen/material_condition";
    private static final int MULTIPLIER_LIMIT = 20;
    /** Terralith, the largest pack we know, has 1463. */
    private static final int PART_LIMIT = 1 << 18;

    private final DataFiles files;
    private final WorldNoise noise;
    private final Heights heights;
    private final DensityCompiler densities;
    private final BlockStates blocks;
    private final List<LandBiome> biomes;
    private final Map<Step, Integer> known = new HashMap<>();
    private final List<Step> steps = new ArrayList<>();
    private final List<String> noiseIds = new ArrayList<>();
    private final List<NormalNoise> noises = new ArrayList<>();
    private final List<String> randomNames = new ArrayList<>();
    private final List<PositionalRandom> randoms = new ArrayList<>();
    private final List<boolean[]> biomeSets = new ArrayList<>();
    private final List<MaterialProgram.Vein> veins = new ArrayList<>();
    private final List<MaterialProgram.Prefilled> prefilled = new ArrayList<>();
    private final Set<String> open = new LinkedHashSet<>();
    private int parts;

    /** @param biomes all biomes that the dimension can have, in the order of their numbers */
    public MaterialCompiler(DataFiles files, WorldNoise noise, Heights heights, DensityCompiler densities, BlockStates blocks,
                            List<LandBiome> biomes) {
        this.files = files;
        this.noise = noise;
        this.heights = heights;
        this.densities = densities;
        this.blocks = blocks;
        this.biomes = biomes;
    }

    public MaterialProgram compile(Json rule) {
        int start = rule(rule, add(Step.end(MaterialProgram.NOTHING, 0)));
        return new MaterialProgram(start, steps, noises, randoms, biomeSets, veins, prefilled);
    }

    private int add(Step step) {
        Integer same = known.putIfAbsent(step, steps.size());
        if (same != null) {
            return same;
        }
        steps.add(step);
        return steps.size() - 1;
    }

    private int test(int code, int first, int second, int third, int yes, int no) {
        return yes == no ? yes : add(Step.test(code, first, second, third, yes, no));
    }

    private interface Body {
        int compile(Json json);
    }

    /** Compiles what an id stands for, or an object with a type. */
    private int resolve(String registry, Json json, Body body) {
        if (!json.isString()) {
            if (++parts > PART_LIMIT) {
                throw new IllegalArgumentException("more than " + PART_LIMIT + " rules and conditions, each counted as often as it is named: "
                        + String.join(" > ", open));
            }
            String type = DataFiles.fullId(json.need("type").asString());
            try {
                return body.compile(json);
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException(type + ": " + error.getMessage(), error);
            }
        }
        String id = DataFiles.fullId(json.asString());
        String entry = registry + ' ' + id;
        if (!open.add(entry)) {
            throw new IllegalArgumentException("entries refer to each other in a circle: " + String.join(" > ", open) + " > " + entry);
        }
        DataFile file = files.get(registry, id);
        try {
            return resolve(registry, file.json(), body);
        } catch (IllegalArgumentException error) {
            throw new DatapackException(file.origin() + ": " + error.getMessage(), error);
        } finally {
            open.remove(entry);
        }
    }

    /** @param next where to go on when the rule gives no block */
    private int rule(Json rule, int next) {
        return resolve(RULES, rule, json -> {
            String type = DataFiles.fullId(json.need("type").asString());
            return switch (type) {
                case "minecraft:block" -> add(Step.end(MaterialProgram.BLOCK, blocks.id(json.need("result_state"))));
                case "minecraft:bandlands" -> add(Step.end(MaterialProgram.BANDS, 0));
                case "minecraft:sequence" -> sequence(json.need("sequence").elements(), next);
                case "minecraft:condition" -> condition(json.need("if_true"), rule(json.need("then_run"), next), next);
                case "minecraft:ore_vein" -> vein(json, next);
                default -> throw new IllegalArgumentException("unknown material rule");
            };
        });
    }

    private int sequence(List<Json> rules, int next) {
        int start = next;
        for (int i = rules.size() - 1; i >= 0; i--) {
            start = rule(rules.get(i), start);
        }
        return start;
    }

    private int vein(Json json, int next) {
        float chance = json.need("raw_ore_chance").asFloat();
        if (!(chance >= 0F && chance <= 1F)) {
            throw new IllegalArgumentException("raw_ore_chance " + chance + " is outside [0, 1]");
        }
        MaterialProgram.Vein vein = new MaterialProgram.Vein(blocks.id(json.need("ore_block")), blocks.id(json.need("raw_ore_block")),
                blocks.id(json.need("filler_block")), chance, prefilled(json.need("density")), prefilled(json.need("richness")),
                densities.compile(densities.parse(json.need("filler_gap"))));
        int index = veins.indexOf(vein);
        if (index < 0) {
            index = veins.size();
            veins.add(vein);
        }
        return add(Step.test(MaterialProgram.VEIN, index, random("minecraft:ore"), 0, next, next));
    }

    private int prefilled(Json function) {
        DensityNode node = densities.parse(function);
        MaterialProgram.Prefilled entry = new MaterialProgram.Prefilled(densities.compile(node), DensityCompiler.hasHeight(node));
        int index = prefilled.indexOf(entry);
        if (index < 0) {
            index = prefilled.size();
            prefilled.add(entry);
        }
        return index;
    }

    private int random(String name) {
        int index = randomNames.indexOf(name);
        if (index < 0) {
            index = randomNames.size();
            randomNames.add(name);
            randoms.add(noise.random(name));
        }
        return index;
    }

    private int noise(String id) {
        int index = noiseIds.indexOf(id);
        if (index < 0) {
            index = noiseIds.size();
            noiseIds.add(id);
            noises.add(noise.noise(id));
        }
        return index;
    }

    private int condition(Json condition, int yes, int no) {
        return resolve(CONDITIONS, condition, json -> {
            String type = DataFiles.fullId(json.need("type").asString());
            return switch (type) {
                case "minecraft:not" -> condition(json.need("invert"), no, yes);
                case "minecraft:biome" -> biome(json.need("biome_is"), yes, no);
                case "minecraft:noise_threshold" -> threshold(json, yes, no);
                // Paper replaces the gradient of bedrock in the files of the game by its own, for a setting of the server.
                case "minecraft:vertical_gradient", "paper:optionally_flat_bedrock_material_condition" -> test(MaterialProgram.GRADIENT, height(json, "true_at_and_below"),
                        height(json, "false_at_and_above"), random(DataFiles.fullId(json.need("random_name").asString())), yes, no);
                case "minecraft:y_above" -> test(MaterialProgram.ABOVE_HEIGHT, height(json, "anchor"), multiplier(json),
                        flag(json, "add_stone_depth"), yes, no);
                case "minecraft:water" -> test(MaterialProgram.ABOVE_WATER, json.need("offset").asInt(), multiplier(json),
                        flag(json, "add_stone_depth"), yes, no);
                case "minecraft:temperature" -> test(MaterialProgram.SNOWY, 0, 0, 0, yes, no);
                case "minecraft:steep" -> test(MaterialProgram.STEEP, 0, 0, 0, yes, no);
                case "minecraft:hole" -> test(MaterialProgram.HOLE, 0, 0, 0, yes, no);
                case "minecraft:above_preliminary_surface" -> test(MaterialProgram.ABOVE_SURFACE_LEVEL, 0, 0, 0, yes, no);
                case "minecraft:stone_depth" -> test(isCeiling(json.need("surface_type").asString()) ? MaterialProgram.NEAR_CEILING
                                : MaterialProgram.NEAR_FLOOR, json.need("offset").asInt(), flag(json, "add_surface_depth"),
                        json.need("secondary_depth_range").asInt(), yes, no);
                default -> throw new IllegalArgumentException("unknown material condition");
            };
        });
    }

    private int height(Json json, String name) {
        return Anchor.read(json.need(name)).resolve(heights);
    }

    private static int flag(Json json, String name) {
        return json.need(name).asBoolean() ? 1 : 0;
    }

    private static int multiplier(Json json) {
        int multiplier = json.need("surface_depth_multiplier").asInt();
        if (Math.abs(multiplier) > MULTIPLIER_LIMIT) {
            throw new IllegalArgumentException("surface_depth_multiplier " + multiplier + " is outside [-20, 20]");
        }
        return multiplier;
    }

    private static boolean isCeiling(String surface) {
        return switch (surface) {
            case "ceiling" -> true;
            case "floor" -> false;
            default -> throw new IllegalArgumentException("unknown surface_type " + surface);
        };
    }

    private int threshold(Json json, int yes, int no) {
        int index = noise(DataFiles.fullId(json.need("noise").asString()));
        boolean inSpace = json.has("is_3d") && json.get("is_3d").asBoolean();
        return yes == no ? yes : add(new Step(inSpace ? MaterialProgram.NOISE_IN_SPACE : MaterialProgram.NOISE, index, 0, 0,
                json.need("min_threshold").asDouble(), json.need("max_threshold").asDouble(), yes, no));
    }

    private int biome(Json listed, int yes, int no) {
        // A tag can name biomes that are not there.
        boolean isTag = listed.isString() && listed.asString().startsWith("#");
        boolean[] matches = new boolean[biomes.size()];
        int count = 0;
        for (Json entry : files.list(LandBiome.REGISTRY, listed)) {
            String id = DataFiles.fullId(entry.asString());
            if (!isTag) {
                files.get(LandBiome.REGISTRY, id);
            }
            for (int i = 0; i < matches.length; i++) {
                if (!matches[i] && biomes.get(i).id().equals(id)) {
                    matches[i] = true;
                    count++;
                }
            }
        }
        if (count == 0) {
            return no;
        }
        if (count == matches.length) {
            return yes;
        }
        int index = 0;
        while (index < biomeSets.size() && !Arrays.equals(biomeSets.get(index), matches)) {
            index++;
        }
        if (index == biomeSets.size()) {
            biomeSets.add(matches);
        }
        return test(MaterialProgram.BIOME, index, 0, 0, yes, no);
    }
}
