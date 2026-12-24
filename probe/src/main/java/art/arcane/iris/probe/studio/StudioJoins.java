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

import art.arcane.iris.generation.procedural.part.LooseBlocks;
import art.arcane.iris.probe.BlockTable;
import art.arcane.iris.spi.IrisPlatforms;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The blocks that are never joined, and what Iris adds between single blocks and plates that meet at edges and corners. */
final class StudioJoins {
    private static final List<String> ROLES = List.of("rock", "rock", "lamp", "leaf", "chain", "gap");
    private static final List<String> MODES = List.of("ADD", "ADD", "ADD", "FILL", "CARVE");
    private static final List<String> SETTINGS = List.of(",\"joined\":true", ",\"joined\":false", "", "");

    private StudioJoins() {
    }

    static JsonArray looseBlocks(BlockTable blocks) {
        JsonArray loose = new JsonArray();
        for (String name : blocks.names()) {
            if (!LooseBlocks.isFirm(IrisPlatforms.get().registries().block(name))) {
                loose.add(name);
            }
        }
        return loose;
    }

    static JsonArray golden(Path folder) throws IOException {
        List<JsonObject> recipes = new ArrayList<>();
        Random random = new Random(26);
        for (int count = 0; count < 12; count++) {
            recipes.add(recipe(line("rock", 14, random), true));
            recipes.add(recipe(line("rock", 9, random) + "," + line("lamp", 9, random), true));
        }
        for (int count = 0; count < 8; count++) {
            recipes.add(recipe("{\"role\":\"lamp\",\"box\":{\"width\":5,\"depth\":5,\"height\":1}}," + scattered(9, 5, 3, random), true));
            recipes.add(recipe("{\"role\":\"lamp\",\"box\":{\"width\":7,\"depth\":7,\"height\":5,\"walls\":1}}," + scattered(12, 5, 5, random), true));
            recipes.add(recipe(plates(random), true));
            recipes.add(recipe(chain(8, random), count % 2 == 0));
        }
        for (int count = 0; count < 24; count++) {
            recipes.add(recipe(scattered(20, 5, 5, random), count % 2 == 0));
        }
        for (int count = 0; count < 4; count++) {
            recipes.add(recipe("{\"role\":\"leaf\",\"box\":{\"width\":5,\"depth\":5,\"height\":3}}," + scattered(9, 5, 5, random), true));
        }
        for (String settings : List.of(
                "\"decorations\":[{\"block\":\"minecraft:vine\",\"at\":\"SIDE\",\"chance\":1,\"length\":1}]",
                "\"decorations\":[{\"block\":\"minecraft:glow_lichen\",\"at\":\"BELOW\",\"on\":[\"rock\"],\"chance\":1,\"length\":1}]")) {
            JsonObject decorated = recipe(line("rock", 9, random), true);
            JsonParser.parseString("{" + settings + "}").getAsJsonObject().entrySet().forEach(entry -> decorated.add(entry.getKey(), entry.getValue()));
            recipes.add(decorated);
        }
        return StudioRecipes.golden(folder, recipes);
    }

    private static JsonObject recipe(String parts, boolean joined) {
        return JsonParser.parseString("""
                {"variants": 1, "joined": %s,
                 "materials": [
                   {"role": "rock", "block": "minecraft:stone", "rules": [{"face": "UP", "block": "minecraft:moss_block"}]},
                   {"role": "lamp", "block": "minecraft:glowstone"}, {"role": "leaf", "block": "minecraft:oak_leaves"},
                   {"role": "chain", "block": "minecraft:iron_chain"}, {"role": "gap", "block": "minecraft:air"}],
                 "parts": [%s]}
                """.formatted(joined, parts)).getAsJsonObject();
    }

    /** Single blocks along a straight line that starts near the middle, close enough to touch. */
    private static String line(String role, int blocks, Random random) {
        double azimuth = random.nextDouble(Math.TAU);
        double pitch = random.nextDouble(-0.3, 1.3);
        double[] step = {Math.cos(azimuth) * Math.cos(pitch), Math.sin(pitch), Math.sin(azimuth) * Math.cos(pitch)};
        double[] at = {random.nextDouble(-1, 1), random.nextDouble(-1, 1), random.nextDouble(-1, 1)};
        List<String> parts = new ArrayList<>();
        for (int block = 0; block < blocks; block++) {
            parts.add("{\"role\":\"%s\",%s}".formatted(role, block(at)));
            double length = random.nextDouble(0.7, 1.4);
            for (int axis = 0; axis < at.length; axis++) {
                at[axis] += step[axis] * length;
            }
        }
        return String.join(",", parts);
    }

    /** Single blocks of any role in a small space, some of them carved out again and some with a setting of their own. */
    private static String scattered(int blocks, int width, int height, Random random) {
        List<String> parts = new ArrayList<>();
        for (int block = 0; block < blocks; block++) {
            double[] at = {random.nextDouble(-0.5, 0.5) * width, random.nextDouble(height), random.nextDouble(-0.5, 0.5) * width};
            parts.add("{\"role\":\"%s\",\"mode\":\"%s\"%s,%s}".formatted(any(ROLES, random), any(MODES, random), any(SETTINGS, random), block(at)));
        }
        return String.join(",", parts);
    }

    /** Plates of nine blocks above each other, each moved so far that it meets the last at an edge or a corner. */
    private static String plates(Random random) {
        int x = 0;
        int z = 0;
        List<String> parts = new ArrayList<>();
        for (int y = 0; y < 6; y++) {
            parts.add("{\"role\":\"%s\",\"offset\":{\"x\":%d,\"y\":%d,\"z\":%d},\"blob\":{\"radius\":1,\"height\":0,\"section\":\"SQUARE\"}}"
                    .formatted(y < 3 ? "rock" : "lamp", x, y, z));
            x += random.nextBoolean() ? 3 : 1;
            z += random.nextBoolean() ? 3 : 0;
        }
        return String.join(",", parts);
    }

    /** Each block a child of the one before, so that it takes over what that one is set to. */
    private static String chain(int blocks, Random random) {
        String chain = "";
        for (int block = 0; block < blocks; block++) {
            String role = random.nextInt(3) == 0 ? ",\"role\":\"" + any(List.of("rock", "lamp"), random) + "\"" : "";
            double[] step = {random.nextInt(2), 1, random.nextInt(3) - 1};
            chain = "{" + block(step) + any(SETTINGS, random) + role + (chain.isEmpty() ? "" : ",\"children\":[" + chain + "]") + "}";
        }
        return chain;
    }

    /** One block, drawn from the point {@code at} beside its middle. */
    private static String block(double[] at) {
        return "\"offset\":{\"x\":%s,\"y\":%s,\"z\":%s},\"blob\":{\"radius\":0.49,\"height\":0,\"section\":\"SQUARE\",\"profile\":1}"
                .formatted(offset(at[0]), offset(at[1]), offset(at[2]));
    }

    /** Keeps off the border between two blocks, where a rounded number could fall to either. */
    private static double offset(double value) {
        double block = Math.rint(value);
        return block + Math.round(Math.max(-0.48, Math.min(0.48, value - block)) * 100) / 100.0;
    }

    private static String any(List<String> choices, Random random) {
        return choices.get(random.nextInt(choices.size()));
    }
}
