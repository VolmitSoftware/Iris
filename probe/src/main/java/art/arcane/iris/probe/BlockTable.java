/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.probe;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The game's blocks with every property and its values, read from the registries the studioRegistries task writes. The
 * default of a property is not in there, so it follows the game's habits: false, north, bottom, y and the first number,
 * except where a block is known to be drawn differently.
 */
public final class BlockTable {
    private static final Set<String> DEFAULT_VALUES = Set.of("false", "north", "bottom", "lower", "y", "foot", "straight", "single",
            "left", "floor", "none", "normal");

    private final Map<String, Map<String, List<String>>> blocks;
    private final Set<String> occluding;

    private BlockTable(Map<String, Map<String, List<String>>> blocks, Set<String> occluding) {
        this.blocks = blocks;
        this.occluding = occluding;
    }

    public static BlockTable read(Path registries) throws IOException {
        JsonObject root = JsonParser.parseString(Files.readString(registries)).getAsJsonObject();
        Map<String, Map<String, List<String>>> blocks = new HashMap<>();
        for (Map.Entry<String, JsonElement> block : root.getAsJsonObject("block").entrySet()) {
            Map<String, List<String>> properties = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> property : block.getValue().getAsJsonObject().entrySet()) {
                properties.put(property.getKey(), strings(property.getValue().getAsJsonArray()));
            }
            blocks.put(block.getKey(), properties);
        }
        return new BlockTable(blocks, new HashSet<>(strings(root.getAsJsonArray("occluding_block"))));
    }

    /** These blocks and the ones named, which are whole blocks without properties unless they are known already. */
    public BlockTable with(Set<String> names) {
        Map<String, Map<String, List<String>>> all = new HashMap<>(blocks);
        Set<String> whole = new HashSet<>(occluding);
        for (String name : names) {
            if (all.putIfAbsent(name, Map.of()) == null) {
                whole.add(name);
            }
        }
        return new BlockTable(all, whole);
    }

    public Set<String> names() {
        return new TreeSet<>(blocks.keySet());
    }

    public boolean has(String block) {
        return blocks.containsKey(block);
    }

    /** Whether the game says the block fills its space and is not see-through. */
    public boolean isOccluding(String block) {
        return occluding.contains(block);
    }

    public boolean accepts(String block, String property, String value) {
        return blocks.getOrDefault(block, Map.of()).getOrDefault(property, List.of()).contains(value);
    }

    /** Every property of the block with its values. */
    public Map<String, List<String>> properties(String block) {
        return blocks.getOrDefault(block, Map.of());
    }

    public Map<String, String> defaults(String block) {
        Map<String, String> defaults = new LinkedHashMap<>();
        blocks.getOrDefault(block, Map.of()).forEach((property, values) -> {
            String own = ownDefault(block, property);
            defaults.put(property, values.contains(own) ? own
                    : values.stream().filter(DEFAULT_VALUES::contains).findFirst().orElse(values.getFirst()));
        });
        return defaults;
    }

    /** What the game gives a block that does not follow the habits, or an empty string. */
    private static String ownDefault(String block, String property) {
        return switch (property) {
            case "up" -> block.endsWith("_wall") || isMushroom(block) ? "true" : "";
            case "down", "north", "south", "west", "east" -> isMushroom(block) ? "true" : "";
            case "facing" -> block.endsWith("_cluster") || block.endsWith("_bud") || block.endsWith("_rod") || block.endsWith(":ice_crystal")
                    || block.endsWith("shulker_box") ? "up"
                    : block.endsWith(":hopper") ? "down"
                    : block.endsWith(":observer") ? "south" : "";
            case "lit" -> block.endsWith("campfire") || block.endsWith(":redstone_torch") || block.endsWith(":redstone_wall_torch") ? "true" : "";
            case "bottom" -> block.endsWith("_moss_carpet") ? "true" : "";
            case "tip" -> "true";
            case "rotation" -> block.endsWith("_sign") || block.endsWith("_banner") ? "8" : "";
            case "face" -> "wall";
            case "thickness" -> "tip";
            case "orientation" -> "north_up";
            case "side_chain" -> "unconnected";
            default -> "";
        };
    }

    private static boolean isMushroom(String block) {
        return block.endsWith("_mushroom_block") || block.endsWith(":mushroom_stem");
    }

    private static List<String> strings(JsonArray array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.getAsString()));
        return values;
    }
}
