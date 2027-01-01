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

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

public final class StudioLandsTest {
    private static final String NOISE = "worldgen/noise";
    private static final String META = "{\"pack\": {\"description\": \"\", \"pack_format\": 129}}";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void aLaterPackLiesOnTopOfAnEarlierOne() throws IOException {
        write("land/minecraft/overworld.land", pack("Minecraft", META, Map.of("data/minecraft/worldgen/noise/a.json", "{\"firstOctave\": -1}",
                "data/minecraft/worldgen/noise/b.json", "{\"firstOctave\": -2, \"name\": \"Höhe ⛰\"}")),
                pack("Hills", META, Map.of("data/minecraft/worldgen/noise/a.json", "{\"firstOctave\": -3}")));
        DataFiles files = new StudioLands(folder.getRoot().toPath()).files("minecraft:overworld");
        assertEquals(-3, files.get(NOISE, "minecraft:a").json().need("firstOctave").asInt());
        assertEquals("Hills/data/minecraft/worldgen/noise/a.json", files.get(NOISE, "minecraft:a").origin());
        assertEquals("Höhe ⛰", files.get(NOISE, "minecraft:b").json().need("name").asString());
        assertEquals(Set.of("minecraft:a", "minecraft:b"), files.ids(NOISE));
    }

    @Test
    public void aPackHidesWhatItsMetaBlocks() throws IOException {
        write("land/one/deep/world.land", pack("Minecraft", META, Map.of("data/minecraft/worldgen/noise/a.json", "{}")),
                pack("Hides", "{\"pack\": {\"pack_format\": 129}, \"filter\": {\"block\": [{\"path\": \"worldgen/noise/a.*\"}]}}", Map.of()));
        assertNull(new StudioLands(folder.getRoot().toPath()).files("one:deep/world").find(NOISE, "minecraft:a"));
    }

    @Test
    public void minecraft1201ReadsBlockTagsFromThePluralDirectory() throws IOException {
        JsonObject mod = pack("Hills", null, Map.of("data/hills/tags/blocks/rock.json",
                "{\"values\":[\"minecraft:stone\"]}"));
        mod.addProperty("game", "1.20.1");
        write("land/minecraft/overworld.land", pack("Minecraft", META, Map.of()), mod);
        DataFiles files = new StudioLands(folder.getRoot().toPath()).files("minecraft:overworld");
        assertEquals(Set.of("minecraft:stone"), files.tag("block", "hills:rock"));
    }

    @Test
    public void aModIsReadAsItsVersionOfTheGameWritesIt() throws IOException {
        JsonObject mod = pack("Hills", null, Map.of("data/hills/worldgen/configured_carver/a.json", "{\"type\": \"minecraft:cave\", \"config\": {}}"));
        mod.addProperty("game", "1.21.1");
        write("land/minecraft/overworld.land", pack("Minecraft", META, Map.of()), mod);
        assertEquals(Set.of("hills:a"), new StudioLands(folder.getRoot().toPath()).files("minecraft:overworld").ids("worldgen/carver"));
    }

    @Test
    public void aDimensionWithoutAFileIsMissing() {
        StudioLands lands = new StudioLands(folder.getRoot().toPath());
        DatapackException missing = assertThrows(DatapackException.class, () -> lands.files("twilightforest:twilight_forest"));
        assertEquals("There is no land of twilightforest:twilight_forest", missing.getMessage());
    }

    @Test
    public void aBrokenFileSaysWhichDimensionItIsOf() throws IOException {
        Path file = folder.getRoot().toPath().resolve("land/minecraft/overworld.land");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"packs\": [{\"name\": \"Hills\", \"files\"");
        DatapackException broken = assertThrows(DatapackException.class,
                () -> new StudioLands(folder.getRoot().toPath()).files("minecraft:overworld"));
        assertEquals("The land of minecraft:overworld cannot be read", broken.getMessage().split(":(?= )")[0]);
    }

    private void write(String path, JsonObject... packs) throws IOException {
        JsonArray list = new JsonArray();
        for (JsonObject pack : packs) {
            list.add(pack);
        }
        JsonObject land = new JsonObject();
        land.add("packs", list);
        Path file = folder.getRoot().toPath().resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, land.toString());
    }

    private static JsonObject pack(String name, String meta, Map<String, String> files) {
        JsonObject texts = new JsonObject();
        files.forEach(texts::addProperty);
        JsonObject pack = new JsonObject();
        pack.addProperty("name", name);
        if (meta != null) {
            pack.addProperty("meta", meta);
        }
        pack.add("files", texts);
        return pack;
    }
}
