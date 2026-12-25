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

package art.arcane.iris.probe.browser;

import art.arcane.iris.generation.cave.CaveCavern;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.mantle.CaveSample;
import art.arcane.iris.generation.terrain.IrisDimension;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.spy;

/** Studio keeps a picture while an edit touches none of these properties. */
public final class ReadPropertiesTest {
    private final JsonObject world;
    private final Set<String> cave;

    public ReadPropertiesTest() throws IOException {
        JsonObject reads = JsonParser.parseString(Files.readString(Path.of(System.getProperty("iris.browser.module"), "reads.json"))).getAsJsonObject();
        world = reads.getAsJsonObject("world");
        cave = reads.getAsJsonArray("cave").asList().stream().map(JsonElement::getAsString).collect(Collectors.toSet());
    }

    @Test
    public void everyFolderOfAWorldIsListed() {
        assertEquals(Set.of("biomes", "dimensions", "generators", "regions"), world.keySet());
        assertTrue(listed("generators", "composite") && listed("generators", "interpolator") && listed("generators", "zoom"));
        assertTrue(listed("dimensions", "hydrology") && listed("regions", "shoreHeightMin") && listed("biomes", "generators"));
        assertFalse(listed("biomes", "layers") || listed("biomes", "decorators") || listed("biomes", "name"));
    }

    /** Text where the reader expects something else is a problem, and what it does not read is none. */
    @Test
    public void theReaderReadsTheListedPropertiesAlone() {
        PreviewPack pack = new PreviewPack();
        pack.put("dimensions/world.json", "{\"regions\": [\"plain\"]}");
        pack.put("regions/plain.json", "{\"landBiomes\": [\"meadow\"]}");
        for (String property : new String[]{"rarity", "children", "childStyle", "childShrinkFactor", "generators", "terrain3D", "hydrologyPolicy",
                "layers", "decorators", "objects", "seaLayers", "effects", "caveProfile"}) {
            pack.put("biomes/meadow.json", "{\"" + property + "\": \"not one\"}");
            assertEquals(property, listed("biomes", property), PackProblem.in(() -> pack.world("world", 0L)) != null);
        }
    }

    @Test
    public void aCaveAsksItsDimensionForTheListedPropertiesAlone() {
        IrisDimension dimension = spy(new IrisDimension());
        IrisCave room = new IrisCave();
        room.setLoadKey("room");
        room.setCavern(new CaveCavern());
        IrisCave noise = new IrisCave();
        noise.setNoise(new IrisCaveProfile().setEnabled(true));
        for (IrisCave carved : List.of(room, noise)) {
            CaveSample.View view = new CaveSample(dimension, carved, 1L, 0L, 64, new PreviewRuntime(new PreviewPack(), 1L))
                    .view(new CaveSample.Box(0, 0, 0, 16, 16, 16, 1));
            view.carve(0);
            view.cells();
        }
        Set<String> asked = mockingDetails(dimension).getInvocations().stream().map(call -> propertyOf(call.getMethod().getName()))
                .filter(name -> Stream.of(IrisDimension.class.getDeclaredFields()).anyMatch(field -> field.getName().equals(name)))
                .collect(Collectors.toSet());
        assertEquals(cave, asked);
    }

    private static String propertyOf(String getter) {
        String name = getter.substring(getter.startsWith("is") ? 2 : 3);
        return Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    private boolean listed(String folder, String property) {
        JsonArray names = world.getAsJsonArray(folder);
        return names.contains(new JsonPrimitive(property));
    }
}
