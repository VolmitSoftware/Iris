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

import art.arcane.iris.pack.datapack.export.TileEntityNbt;
import art.arcane.volmlib.util.nbt.io.NBTUtil;
import art.arcane.volmlib.util.nbt.tag.CompoundTag;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.StreamSupport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class StudioTilesTest {
    private final JsonObject tiles = StudioDataFixture.json("tiles.json").getAsJsonObject();

    @Test
    public void everyBlockWithTileDataNamesItsBlockEntity() {
        JsonObject entities = tiles.getAsJsonObject("blockEntities");
        assertTrue(blocks(entities, "minecraft:beehive").containsAll(List.of("minecraft:bee_nest", "minecraft:beehive")));
        assertEquals(List.of("minecraft:spawner"), blocks(entities, "minecraft:mob_spawner"));
        assertTrue(blocks(entities, "minecraft:sign").contains("minecraft:oak_wall_sign"));
        JsonObject registered = StudioDataFixture.json("registries.json").getAsJsonObject().getAsJsonObject("block");
        int listed = 0;
        for (Map.Entry<String, JsonElement> entry : entities.entrySet()) {
            for (String block : blocks(entities, entry.getKey())) {
                assertTrue(block, registered.has(block));
                assertEquals(Optional.of(entry.getKey()), TileEntityNbt.blockEntityId(block));
                listed++;
            }
        }
        assertEquals(registered.keySet().stream().filter(block -> TileEntityNbt.blockEntityId(block).isPresent()).count(), listed);
    }

    @Test
    public void theNumberTypesAndColoursAreExported() {
        JsonObject numbers = tiles.getAsJsonObject("numbers");
        assertEquals("byte", numbers.get("Slot").getAsString());
        assertEquals("short", numbers.get("Delay").getAsString());
        assertEquals("long", numbers.get("LootTableSeed").getAsString());
        assertEquals("float", numbers.get("Health").getAsString());
        JsonArray colours = tiles.getAsJsonArray("dyeColors");
        assertEquals(16, colours.size());
        assertEquals("white", colours.get(0).getAsString());
        assertEquals("light_blue", colours.get(3).getAsString());
        assertEquals("black", colours.get(15).getAsString());
    }

    @Test
    public void theSamplesHoldWhatIrisWrites() throws IOException {
        JsonArray samples = StudioDataFixture.json("golden/tiles.json").getAsJsonArray();
        assertTrue(samples.size() >= 5);
        for (JsonElement element : samples) {
            JsonObject sample = element.getAsJsonObject();
            if (sample.get("nbt").isJsonNull()) {
                continue;
            }
            byte[] bytes = Base64.getDecoder().decode(sample.get("nbt").getAsString());
            CompoundTag read = (CompoundTag) NBTUtil.read(new ByteArrayInputStream(bytes), false).getTag();
            assertEquals(TileEntityNbt.blockEntityId(sample.get("block").getAsString()).orElseThrow(), read.getString("id"));
        }
    }

    private static List<String> blocks(JsonObject entities, String id) {
        return StreamSupport.stream(entities.getAsJsonArray(id).spliterator(), false).map(JsonElement::getAsString).toList();
    }
}
