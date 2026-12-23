package art.arcane.iris.probe.cave;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Ids for block states with what the census and the viewer need to know about each. Id 0 is air. */
public final class CaveBlocks {
    public enum Kind {
        AIR,
        /** Plants, vines, crystals, lanterns and other small things a person sees past. */
        DECOR,
        FLUID,
        SOLID;

        public boolean open() {
            return this == AIR || this == DECOR;
        }
    }

    public record Block(int id, String state, String name, Map<String, String> properties, Kind kind, int light) {
        public String property(String property, String missing) {
            return properties.getOrDefault(property, missing);
        }
    }

    private static final Set<String> DECOR = Set.of("glow_lichen", "sculk_vein", "resin_clump", "vine", "ladder", "cobweb", "pointed_dripstone",
            "sulfur_spike", "icicle", "ice_crystal", "big_dripleaf", "big_dripleaf_stem", "small_dripleaf", "azalea", "flowering_azalea",
            "short_grass", "tall_grass", "short_dry_grass", "tall_dry_grass", "fern", "large_fern", "dead_bush", "bush", "firefly_bush", "red_shrub",
            "sweet_berry_bush", "dandelion", "golden_dandelion", "poppy", "blue_orchid", "allium", "azure_bluet", "oxeye_daisy", "cornflower",
            "lily_of_the_valley", "wither_rose", "torchflower", "sunflower", "lilac", "rose_bush", "peony", "pitcher_plant", "wildflowers",
            "leaf_litter", "pink_petals", "cactus", "cactus_flower", "open_eyeblossom", "closed_eyeblossom", "nether_sprouts", "spore_blossom",
            "pale_hanging_moss", "bamboo", "sugar_cane", "lily_pad", "frogspawn", "sea_pickle", "turtle_egg", "sniffer_egg", "fire", "soul_fire",
            "chain", "end_rod", "lightning_rod", "sculk_sensor", "sculk_shrieker", "calibrated_sculk_sensor", "candle", "torch", "lantern",
            "rail", "powered_rail", "detector_rail", "activator_rail", "tripwire", "tripwire_hook", "lever", "flower_pot", "decorated_pot",
            "redstone_wire", "light", "mangrove_propagule", "chorus_plant", "chorus_flower", "cocoa", "nether_wart", "shelf_mushroom",
            "skeleton_skull", "wither_skeleton_skull", "wall_torch", "soul_torch", "soul_wall_torch", "redstone_torch");
    private static final List<String> DECOR_SUFFIXES = List.of("_sapling", "_tulip", "_carpet", "_mushroom", "_fungus", "_button",
            "_pressure_plate", "_bud", "_cluster", "_coral", "_coral_fan", "_coral_wall_fan", "_torch", "_wall_torch", "_lantern", "_candle",
            "_chain", "_vines", "_vines_plant", "_sign", "_banner");
    private static final Set<String> SOLID = Set.of("sea_lantern", "jack_o_lantern");
    private static final Set<String> UNDERWATER = Set.of("kelp", "kelp_plant", "seagrass", "tall_seagrass", "bubble_column");
    private static final Map<String, Integer> LIGHT = Map.ofEntries(Map.entry("lava", 15), Map.entry("fire", 15), Map.entry("soul_fire", 10),
            Map.entry("torch", 14), Map.entry("wall_torch", 14), Map.entry("soul_torch", 10), Map.entry("soul_wall_torch", 10),
            Map.entry("copper_torch", 14), Map.entry("copper_wall_torch", 14), Map.entry("glowstone", 15), Map.entry("nether_portal", 11),
            Map.entry("jack_o_lantern", 15), Map.entry("glow_lichen", 7), Map.entry("enchanting_table", 7), Map.entry("lava_cauldron", 15),
            Map.entry("end_portal", 15), Map.entry("ender_chest", 7), Map.entry("beacon", 15), Map.entry("sea_lantern", 15),
            Map.entry("end_rod", 14), Map.entry("end_gateway", 15), Map.entry("magma_block", 3), Map.entry("conduit", 15),
            Map.entry("lantern", 15), Map.entry("soul_lantern", 10), Map.entry("shroomlight", 15), Map.entry("crying_obsidian", 10),
            Map.entry("ice_crystal", 4), Map.entry("amethyst_cluster", 5), Map.entry("large_amethyst_bud", 4), Map.entry("medium_amethyst_bud", 2),
            Map.entry("small_amethyst_bud", 1), Map.entry("sculk_sensor", 1), Map.entry("sculk_catalyst", 6), Map.entry("ochre_froglight", 15),
            Map.entry("verdant_froglight", 15), Map.entry("pearlescent_froglight", 15), Map.entry("firefly_bush", 2),
            Map.entry("brown_mushroom", 1), Map.entry("campfire", 15), Map.entry("soul_campfire", 10), Map.entry("redstone_torch", 7));

    private final ConcurrentHashMap<String, Block> byState = new ConcurrentHashMap<>();
    private final List<Block> blocks = new CopyOnWriteArrayList<>();

    public CaveBlocks() {
        of("minecraft:air");
    }

    public Block of(NativeBlockState state) {
        return state == null ? blocks.getFirst() : of(state.key());
    }

    public Block of(String state) {
        Block known = byState.get(state);
        if (known != null) {
            return known;
        }
        synchronized (blocks) {
            return byState.computeIfAbsent(state, (String added) -> {
                Block block = parse(added);
                if (block.kind() == Kind.AIR && !blocks.isEmpty()) {
                    return blocks.getFirst();
                }
                blocks.add(block);
                return block;
            });
        }
    }

    public Block block(int id) {
        return blocks.get(id);
    }

    public int size() {
        return blocks.size();
    }

    private Block parse(String state) {
        int open = state.indexOf('[');
        String name = open < 0 ? state : state.substring(0, open);
        Map<String, String> properties = new HashMap<>();
        if (open >= 0) {
            for (String property : state.substring(open + 1, state.lastIndexOf(']')).split(",")) {
                int equals = property.indexOf('=');
                if (equals > 0) {
                    properties.put(property.substring(0, equals), property.substring(equals + 1));
                }
            }
        }
        String path = name.substring(name.indexOf(':') + 1);
        return new Block(blocks.size(), state, path, Map.copyOf(properties), kind(path, properties), light(path, properties));
    }

    static Kind kind(String path, Map<String, String> properties) {
        if (path.endsWith("air") || path.equals("structure_void")) {
            return Kind.AIR;
        }
        if (path.equals("water") || path.equals("lava") || UNDERWATER.contains(path)) {
            return Kind.FLUID;
        }
        if (path.equals("snow")) {
            return "8".equals(properties.get("layers")) ? Kind.SOLID : Kind.DECOR;
        }
        if (SOLID.contains(path)) {
            return Kind.SOLID;
        }
        if (DECOR.contains(path) || path.endsWith("_roots") && !path.contains("mangrove")) {
            return Kind.DECOR;
        }
        for (String suffix : DECOR_SUFFIXES) {
            if (path.endsWith(suffix)) {
                return Kind.DECOR;
            }
        }
        return Kind.SOLID;
    }

    static int light(String path, Map<String, String> properties) {
        if ("false".equals(properties.get("lit"))) {
            return 0;
        }
        if (path.startsWith("cave_vines")) {
            return "true".equals(properties.get("berries")) ? 14 : 0;
        }
        if (path.endsWith("candle") && "true".equals(properties.get("lit"))) {
            return 3 * Integer.parseInt(properties.getOrDefault("candles", "1"));
        }
        if (path.equals("light")) {
            return Integer.parseInt(properties.getOrDefault("level", "15"));
        }
        if (path.equals("sea_pickle")) {
            return "false".equals(properties.get("waterlogged")) ? 0 : 3 + 3 * Integer.parseInt(properties.getOrDefault("pickles", "1"));
        }
        if (path.endsWith("copper_lantern")) {
            return 15;
        }
        if ("true".equals(properties.get("lit"))) {
            return switch (path) {
                case "redstone_lamp" -> 15;
                case "furnace", "blast_furnace", "smoker" -> 13;
                case "redstone_ore", "deepslate_redstone_ore" -> 9;
                case "copper_bulb", "waxed_copper_bulb" -> 15;
                case "exposed_copper_bulb", "waxed_exposed_copper_bulb" -> 12;
                case "weathered_copper_bulb", "waxed_weathered_copper_bulb" -> 8;
                case "oxidized_copper_bulb", "waxed_oxidized_copper_bulb" -> 4;
                default -> LIGHT.getOrDefault(path, 0);
            };
        }
        return LIGHT.getOrDefault(path, 0);
    }
}
