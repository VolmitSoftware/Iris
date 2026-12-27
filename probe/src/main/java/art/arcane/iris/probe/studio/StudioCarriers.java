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

package art.arcane.iris.probe.studio;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.iris.generation.procedural.part.Fastening;
import art.arcane.iris.probe.BlockTable;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.stream.Collectors;

/** Which blocks carry others on which sides, which ones need it, which ones stand or lie, and which ones fences and walls join. */
final class StudioCarriers {
    private StudioCarriers() {
    }

    static void describe(JsonObject options, BlockTable blocks, JsonObject joins) {
        NativeBlockState nothingWhole = state("minecraft:campfire", Map.of());
        NativeBlockState leaves = state("minecraft:oak_leaves", Map.of());
        NativeBlockState post = state("minecraft:oak_fence", Map.of());
        NativeBlockState torch = state("minecraft:torch", Map.of());
        JsonArray whole = new JsonArray();
        Map<JsonObject, JsonArray> partly = new LinkedHashMap<>();
        JsonArray fastened = new JsonArray();
        JsonArray clinging = new JsonArray();
        JsonArray standing = new JsonArray();
        JsonArray posts = new JsonArray();
        JsonArray along = new JsonArray();
        for (String name : blocks.names()) {
            JsonObject sides = sides(name, blocks);
            Set<Integer> counts = sides.getAsJsonObject("sides").asMap().values().stream().map(some -> some.getAsJsonArray().size()).collect(Collectors.toSet());
            if (counts.equals(Set.of(BlockFace.values().length))) {
                whole.add(name);
            } else if (!counts.equals(Set.of(0))) {
                partly.computeIfAbsent(sides, key -> new JsonArray()).add(name);
            }
            NativeBlockState state = state(name, blocks.defaults(name));
            if (!Fastening.holds(state, nothingWhole, BlockFace.UP)) {
                fastened.add(name);
                if (Fastening.holds(state, leaves, BlockFace.UP)) {
                    clinging.add(name);
                }
                if (Fastening.holds(state, post, BlockFace.UP)) {
                    standing.add(name);
                }
            }
            if (Fastening.holds(torch, state, BlockFace.UP) && !BlockForms.isWholeToward(state, BlockFace.UP)) {
                posts.add(name);
            }
            if (blocks.properties(name).getOrDefault("axis", List.of()).contains("y")) {
                along.add(name);
            }
        }
        JsonArray groups = new JsonArray();
        partly.forEach((sides, names) -> {
            JsonObject group = sides.deepCopy();
            group.add("blocks", names);
            groups.add(group);
        });
        options.add("wholeBlocks", whole);
        joins.asMap().forEach(options::add);
        options.add("partlyWhole", groups);
        options.add("fastenedBlocks", fastened);
        options.add("clingingBlocks", clinging);
        options.add("standingBlocks", standing);
        options.add("postBlocks", posts);
        options.add("axisBlocks", along);
    }

    /** The whole sides of a block by the values of the properties that decide them, and what those are when none is given. */
    private static JsonObject sides(String name, BlockTable blocks) {
        Map<String, String> usual = blocks.defaults(name);
        JsonArray whole = wholeSides(name, usual);
        List<String> deciding = usual.keySet().stream().filter(property -> blocks.properties(name).get(property).stream()
                .anyMatch(value -> !wholeSides(name, with(usual, property, value)).equals(whole))).toList();
        List<Map<String, String>> states = new ArrayList<>(List.of(usual));
        for (String property : deciding) {
            states = states.stream().flatMap(state -> blocks.properties(name).get(property).stream().map(value -> with(state, property, value))).toList();
        }
        JsonObject usualValues = new JsonObject();
        deciding.forEach(property -> usualValues.addProperty(property, usual.get(property)));
        JsonObject sides = new JsonObject();
        for (Map<String, String> state : states) {
            sides.add(String.join(" ", deciding.stream().map(state::get).toList()), wholeSides(name, state));
        }
        JsonObject found = new JsonObject();
        found.add("usual", usualValues);
        found.add("sides", sides);
        return found;
    }

    private static Map<String, String> with(Map<String, String> state, String property, String value) {
        Map<String, String> changed = new LinkedHashMap<>(state);
        changed.put(property, value);
        return changed;
    }

    private static JsonArray wholeSides(String name, Map<String, String> values) {
        NativeBlockState state = state(name, values);
        JsonArray whole = new JsonArray();
        for (BlockFace side : BlockFace.values()) {
            if (BlockForms.isWholeToward(state, side)) {
                whole.add(side.key());
            }
        }
        return whole;
    }

    private static NativeBlockState state(String name, Map<String, String> values) {
        StringJoiner states = new StringJoiner(",", "[", "]");
        values.forEach((property, value) -> states.add(property + "=" + value));
        return IrisPlatforms.get().registries().block(values.isEmpty() ? name : name + states);
    }
}
