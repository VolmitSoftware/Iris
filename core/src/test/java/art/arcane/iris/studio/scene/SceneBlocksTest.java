/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.studio.scene;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class SceneBlocksTest {
    @Test
    public void marksMoveWithTheBlocksToTheLowestCorner() {
        SceneBlocks scene = new SceneBlocks();
        scene.add(-4, 10, 2, "minecraft:stone", 0);
        scene.mark(SceneMark.box(SceneMark.Tone.OUTLINE, 0, -4, 10, 2, -3, 11, 3));
        scene.describe(0, ScenePart.opening("hall", "jigsawPieces", "halls/hall"));

        JsonObject header = headerOf(scene);

        JsonObject mark = header.getAsJsonArray("marks").get(0).getAsJsonObject();
        assertEquals("box", mark.get("shape").getAsString());
        assertEquals("outline", mark.get("tone").getAsString());
        assertEquals(0, mark.getAsJsonArray("from").get(0).getAsDouble(), 0);
        assertEquals(1, mark.getAsJsonArray("to").get(1).getAsDouble(), 0);
        assertEquals("halls/hall", header.getAsJsonObject("parts").getAsJsonObject("0").get("key").getAsString());
    }

    @Test
    public void aSceneWithoutMarksSaysNothingAboutThem() {
        SceneBlocks scene = new SceneBlocks();
        scene.add(0, 0, 0, "minecraft:stone");

        JsonObject header = headerOf(scene);

        assertFalse(header.has("marks"));
        assertFalse(header.has("parts"));
    }

    private static JsonObject headerOf(SceneBlocks scene) {
        ByteBuffer encoded = ByteBuffer.wrap(scene.encode(new Gson())).order(ByteOrder.LITTLE_ENDIAN);
        int length = encoded.getInt();
        return JsonParser.parseString(new String(encoded.array(), Integer.BYTES, length, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
