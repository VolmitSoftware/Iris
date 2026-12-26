package art.arcane.iris.generation.datapack.material;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.FixedNames;
import art.arcane.iris.generation.datapack.pack.Json;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The block states that a dimension can place, by number. A state is text such as {@code minecraft:snow[layers=3]} and
 * holds the properties that the pack wrote, sorted. Filled while a dimension is loaded.
 */
public final class BlockStates {
    public static final int AIR = 0;
    private static final String BLOCKS = "block";
    private static final int IS_AIR = 1;
    private static final int IS_WATER = 2;
    private static final int IS_LAVA = 4;
    private static final int IS_WET = 8;
    private static final int IS_DIRT = 16;
    private static final int IS_UNCARVABLE = 32;
    private static final int IS_SOLID = 64;
    private static final int IS_BEDROCK = 128;

    private final DataFiles files;
    private final Map<String, Integer> known = new HashMap<>();
    private final List<String> names = new ArrayList<>();
    private byte[] traits = new byte[64];

    public BlockStates(DataFiles files) {
        this.files = files;
        id("minecraft:air");
    }

    /** A state as a pack writes it: the id of a block, or an object with an id and properties. */
    public int id(Json json) {
        if (json.isString()) {
            return id(DataFiles.fullId(json.asString()));
        }
        String block = DataFiles.fullId(json.need("id").asString());
        Map<String, String> properties = new TreeMap<>();
        if (json.has("properties")) {
            json.get("properties").members().forEach((name, value) -> properties.put(name, value.asString()));
        }
        // The source block is the default of a fluid, however it is written.
        if ("0".equals(properties.get("level")) && (block.equals("minecraft:water") || block.equals("minecraft:lava"))) {
            properties.remove("level");
        }
        if (properties.isEmpty()) {
            return id(block);
        }
        StringBuilder state = new StringBuilder(block);
        char before = '[';
        for (Map.Entry<String, String> property : properties.entrySet()) {
            state.append(before).append(property.getKey()).append('=').append(property.getValue());
            before = ',';
        }
        return id(state.append(']').toString());
    }

    public int id(String state) {
        Integer id = known.get(state);
        if (id == null) {
            id = names.size();
            known.put(state, id);
            names.add(state);
            if (id == traits.length) {
                byte[] longer = new byte[id * 2];
                System.arraycopy(traits, 0, longer, 0, id);
                traits = longer;
            }
            traits[id] = (byte) traits(state);
        }
        return id;
    }

    private int traits(String state) {
        int end = state.indexOf('[');
        String block = end < 0 ? state : state.substring(0, end);
        int traits = switch (block) {
            case "minecraft:air", "minecraft:cave_air", "minecraft:void_air" -> IS_AIR;
            case "minecraft:water" -> IS_WATER | IS_WET;
            case "minecraft:lava" -> IS_LAVA | IS_WET;
            case "minecraft:dirt" -> IS_DIRT;
            case "minecraft:bedrock" -> IS_BEDROCK;
            default -> state.contains("waterlogged=true") ? IS_WET : 0;
        };
        return traits | (files.isTagged(BLOCKS, FixedNames.UNCARVABLE, block) ? IS_UNCARVABLE : 0)
                | (files.isTagged(BLOCKS, FixedNames.BLOCKS_MOTION, block) ? IS_SOLID : 0);
    }

    public int size() {
        return names.size();
    }

    public String name(int id) {
        return names.get(id);
    }

    public boolean isAir(int id) {
        return (traits[id] & IS_AIR) != 0;
    }

    public boolean isWater(int id) {
        return (traits[id] & IS_WATER) != 0;
    }

    public boolean isLava(int id) {
        return (traits[id] & IS_LAVA) != 0;
    }

    /** Whether the state holds a fluid. */
    public boolean isWet(int id) {
        return (traits[id] & IS_WET) != 0;
    }

    public boolean isDirt(int id) {
        return (traits[id] & IS_DIRT) != 0;
    }

    public boolean isBedrock(int id) {
        return (traits[id] & IS_BEDROCK) != 0;
    }

    public boolean isUncarvable(int id) {
        return (traits[id] & IS_UNCARVABLE) != 0;
    }

    /** Whether the state counts as ground for heightmaps. */
    public boolean blocksMotion(int id) {
        return (traits[id] & IS_SOLID) != 0;
    }
}
