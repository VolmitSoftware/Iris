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

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Studio keeps a picture while an edit touches none of these properties. */
public final class ReadPropertiesTest {
    private final JsonObject reads;

    public ReadPropertiesTest() throws IOException {
        reads = JsonParser.parseString(Files.readString(Path.of(System.getProperty("iris.browser.module"), "reads.json"))).getAsJsonObject();
    }

    @Test
    public void everyFolderOfAWorldIsListed() {
        assertEquals(Set.of("biomes", "dimensions", "generators", "regions"), reads.keySet());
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

    private boolean listed(String folder, String property) {
        JsonArray names = reads.getAsJsonArray(folder);
        return names.contains(new JsonPrimitive(property));
    }
}
