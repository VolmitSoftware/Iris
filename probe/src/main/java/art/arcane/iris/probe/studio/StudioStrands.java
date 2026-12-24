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

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** What Iris hangs on a small object for every kind of strand and of block that carries it. */
final class StudioStrands {
    private static final List<String> HANGING = List.of("vine", "glow_lichen", "ladder", "weeping_vines", "cave_vines[berries=true]",
            "pale_hanging_moss", "lantern", "iron_chain");
    private static final List<String> CLIMBING = List.of("vine", "glow_lichen", "ladder");
    private static final List<String> CAPS = List.of("oak_leaves", "oak_slab", "glass");
    private static final List<String> FASTENED = List.of("vine", "ladder", "torch", "lantern", "candle", "sea_lantern", "stone_button");
    private static final List<String> CARRIERS = List.of("glowstone", "stone_brick_stairs", "stone_brick_stairs[half=top,facing=east]",
            "oak_slab[type=top]", "oak_slab[type=double]", "iron_chain", "iron_chain[axis=x]", "lightning_rod[facing=up]", "campfire", "oak_leaves");
    private static final int[] LENGTHS = {1, 4};

    private StudioStrands() {
    }

    static JsonArray golden(Path folder) throws IOException {
        List<JsonObject> recipes = new ArrayList<>();
        for (String block : HANGING) {
            for (int length : LENGTHS) {
                recipes.add(recipe("stone", block, "SIDE", "cap", length));
                recipes.add(recipe("stone", block, "SIDE", "post", length));
                recipes.add(recipe("stone", block, "BELOW", "cap", length));
                recipes.add(recipe("stone", block, "BOTTOM", "cap", length));
            }
            recipes.add(recipe("stone", block, "ABOVE", "cap", 1));
            recipes.add(recipe("stone", block, "TOP", "cap", 1));
            recipes.add(recipe("stone", block, "GROUND", "post", 1));
        }
        for (String block : CLIMBING) {
            for (String cap : CAPS) {
                recipes.add(recipe(cap, block, "SIDE", "cap", 4));
                recipes.add(recipe(cap, block, "BELOW", "cap", 4));
            }
        }
        for (String block : FASTENED) {
            for (String carrier : CARRIERS) {
                for (String at : List.of("ABOVE", "BELOW", "SIDE")) {
                    recipes.add(recipe(carrier, block, at, "cap", 1));
                }
            }
        }
        return StudioRecipes.golden(folder, recipes);
    }

    /** A post of six blocks under a cap of nine, and one block hanging wherever it can. */
    private static JsonObject recipe(String cap, String block, String at, String on, int length) {
        return JsonParser.parseString("""
                {"variants": 1,
                 "materials": [{"role": "post", "block": "minecraft:stone"}, {"role": "cap", "block": "minecraft:%s"}],
                 "parts": [
                   {"role": "post", "box": {"width": 1, "depth": 1, "height": 6}},
                   {"role": "cap", "offset": {"y": 5}, "box": {"width": 3, "depth": 3, "height": 1}}],
                 "decorations": [{"block": "minecraft:%s", "at": "%s", "on": ["%s"], "chance": 1, "length": %d}]}
                """.formatted(cap, block, at, on, length)).getAsJsonObject();
    }
}
