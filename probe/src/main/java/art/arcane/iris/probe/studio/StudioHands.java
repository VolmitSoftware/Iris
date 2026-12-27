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

import art.arcane.iris.generation.procedural.part.HandPose;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The numbers of every pose, and hands without anything left to chance as Iris draws them. */
final class StudioHands {
    /** What makes each of them the same in every variant. */
    private static final String FIXED = "\"gnarl\":0,\"roughness\":0,\"arm\":{\"sway\":0}";
    private static final List<String> OTHERS = List.of(
            "\"side\":\"LEFT\",\"pose\":\"POINTING\",\"pitch\":20,\"azimuth\":200",
            "\"side\":\"RIGHT\",\"pose\":\"CLAW\",\"into\":\"FIST\",\"blend\":0.4,\"flesh\":0,\"joints\":2",
            "\"side\":\"RIGHT\",\"pose\":\"OPEN\",\"flesh\":1,\"sinews\":2,\"palm\":{\"web\":0.6,\"width\":1.3}",
            "\"side\":\"LEFT\",\"pose\":\"CUPPED\",\"poolRole\":\"pool\",\"fallRole\":\"nail\"",
            "\"side\":\"RIGHT\",\"fingers\":7,\"spread\":[[0,4],[1,14]],\"curl\":[[0,0],[1,0.7]],\"claws\":1.6",
            "\"side\":\"RIGHT\",\"fingers\":2,\"thumb\":{\"missing\":1},\"each\":[{\"finger\":2,\"length\":1.6,\"bend\":-20}]",
            "\"side\":\"LEFT\",\"buried\":0.5,\"elbow\":60,\"wrist\":-30,\"tilt\":20,\"twist\":90,\"lean\":15",
            "\"side\":\"RIGHT\",\"sinews\":0,\"joints\":0,\"claws\":0,\"cup\":1,\"thickness\":1.5,\"length\":0.7",
            "\"side\":\"RIGHT\",\"part\":{\"role\":\"tip\",\"stem\":{\"length\":3}}",
            "\"side\":\"LEFT\",\"pair\":\"EDGES\",\"pose\":\"CUPPED\",\"gap\":1",
            "\"side\":\"RIGHT\",\"pair\":\"CROSSED\"",
            "\"side\":\"RIGHT\",\"pair\":\"TIPS\",\"apart\":4,\"gap\":3",
            "\"side\":\"LEFT\",\"pose\":\"CREATING\",\"apart\":3.6");

    private StudioHands() {
    }

    static JsonArray poses(Gson gson) {
        JsonArray poses = new JsonArray();
        for (HandPose pose : HandPose.values()) {
            JsonObject described = new JsonObject();
            described.addProperty("id", pose.name());
            described.addProperty("pair", pose.pair().name());
            described.addProperty("partner", pose.partner().name());
            described.add("numbers", gson.toJsonTree(pose.numbers()));
            poses.add(described);
        }
        return poses;
    }

    static JsonArray golden(Path folder) throws IOException {
        List<JsonObject> recipes = new ArrayList<>();
        for (HandPose pose : HandPose.values()) {
            recipes.add(recipe("\"side\":\"RIGHT\",\"pose\":\"" + pose.name() + "\"", 13, FIXED));
        }
        for (String settings : OTHERS) {
            recipes.add(recipe(settings, 15, FIXED));
        }
        recipes.add(recipe("\"side\":\"RIGHT\",\"pose\":\"REACHING\"", 11, "\"gnarl\":0,\"roughness\":0,\"arm\":{\"sway\":0,\"elbows\":3,\"length\":3,\"thickness\":1.4,\"winding\":1}"));
        recipes.add(recipe("\"side\":\"LEFT\"", 5, FIXED));
        return StudioRecipes.golden(folder, recipes);
    }

    private static JsonObject recipe(String settings, int size, String fixed) {
        return JsonParser.parseString("""
                {"variants": 1,
                 "materials": [
                   {"role": "skin", "block": "minecraft:stone"}, {"role": "palm", "block": "minecraft:andesite"}, {"role": "finger", "block": "minecraft:tuff"},
                   {"role": "arm", "block": "minecraft:cobblestone"}, {"role": "joint", "block": "minecraft:blackstone"}, {"role": "sinew", "block": "minecraft:packed_mud"},
                   {"role": "nail", "block": "minecraft:glowstone"}, {"role": "tip", "block": "minecraft:stone_bricks"}, {"role": "pool", "block": "minecraft:water"}],
                 "parts": [{"role": "skin", "hand": {"size": %d, "facing": 30, "armRole": "arm", "palmRole": "palm", "fingerRole": "finger",
                   "jointRole": "joint", "sinewRole": "sinew", "nailRole": "nail", %s, %s}}]}
                """.formatted(size, settings, fixed)).getAsJsonObject();
    }
}
