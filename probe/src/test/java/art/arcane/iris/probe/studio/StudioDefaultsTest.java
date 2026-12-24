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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class StudioDefaultsTest {
    private final JsonObject defaults = StudioDataFixture.json("defaults.json").getAsJsonObject();

    @Test
    public void everySchemaClassHasDefaults() {
        JsonObject definitions = StudioDataFixture.json("schemas.json").getAsJsonObject().getAsJsonObject("definitions");
        Set<String> described = new TreeSet<>();
        for (String name : definitions.keySet()) {
            if (name.startsWith("obj-")) {
                described.add(name.substring(name.lastIndexOf('-') + 1));
            }
        }
        for (JsonElement type : StudioDataFixture.json("options.json").getAsJsonObject().getAsJsonArray("resourceTypes")) {
            if (type.getAsJsonObject().get("extension").getAsString().equals("json")) {
                described.add(type.getAsJsonObject().get("class").getAsString().toLowerCase(Locale.ROOT));
            }
        }
        Set<String> exported = new TreeSet<>();
        for (String name : defaults.keySet()) {
            exported.add(name.toLowerCase(Locale.ROOT));
        }
        assertEquals(described, exported);
    }

    @Test
    public void scalarsNestedObjectsAndListsAreWrittenInFull() {
        JsonObject dimension = defaults.getAsJsonObject("IrisDimension");
        assertEquals("{\"min\":-64.0,\"max\":320.0}", dimension.get("dimensionHeight").toString());
        assertEquals(63, dimension.get("fluidHeight").getAsInt());
        JsonObject hydrology = defaults.getAsJsonObject("IrisHydrology");
        assertEquals(3, hydrology.getAsJsonArray("tiers").size());
        JsonObject river = hydrology.getAsJsonArray("tiers").get(1).getAsJsonObject();
        assertEquals("river", river.get("name").getAsString());
        assertEquals("[2.0,8.0]", river.get("halfWidth").toString());
        assertTrue(hydrology.getAsJsonObject("underground").getAsJsonObject("cavePools").has("maxDepth"));
        assertEquals("FLAT", defaults.getAsJsonObject("IrisGeneratorStyle").get("style").getAsString());
    }

    @Test
    public void onlySchemaPropertiesAreWritten() {
        JsonObject schemas = StudioDataFixture.json("schemas.json").getAsJsonObject();
        for (JsonElement type : StudioDataFixture.json("options.json").getAsJsonObject().getAsJsonArray("resourceTypes")) {
            JsonObject schema = schemas.getAsJsonObject("types").getAsJsonObject(type.getAsJsonObject().get("folder").getAsString());
            if (schema != null) {
                String name = type.getAsJsonObject().get("class").getAsString();
                Set<String> settings = new TreeSet<>(schema.getAsJsonObject("properties").keySet());
                assertTrue(name + " " + settings, settings.containsAll(defaults.getAsJsonObject(name).keySet()));
            }
        }
    }

    @Test
    public void aSchemaDefaultAgreesWithTheExportedOne() {
        JsonObject schemas = StudioDataFixture.json("schemas.json").getAsJsonObject();
        JsonObject definitions = schemas.getAsJsonObject("definitions");
        for (JsonElement type : StudioDataFixture.json("options.json").getAsJsonObject().getAsJsonArray("resourceTypes")) {
            JsonObject schema = schemas.getAsJsonObject("types").getAsJsonObject(type.getAsJsonObject().get("folder").getAsString());
            if (schema != null) {
                compare(type.getAsJsonObject().get("class").getAsString(), schema);
            }
        }
        for (String name : new ArrayList<>(definitions.keySet())) {
            JsonObject definition = definitions.getAsJsonObject(name);
            String simple = name.substring(name.lastIndexOf('-') + 1);
            for (String exported : defaults.keySet()) {
                if (name.startsWith("obj-") && exported.toLowerCase(Locale.ROOT).equals(simple)) {
                    compare(exported, definition.has("anyOf") ? definition.getAsJsonArray("anyOf").get(0).getAsJsonObject() : definition);
                }
            }
        }
    }

    @Test
    public void everyNumberHasADefaultOrSaysWhatStandsInForIt() {
        JsonObject definitions = StudioDataFixture.json("schemas.json").getAsJsonObject().getAsJsonObject("definitions");
        List<String> silent = new ArrayList<>();
        Map<String, String> unset = new TreeMap<>();
        for (String name : definitions.keySet()) {
            JsonObject definition = definitions.getAsJsonObject(name);
            JsonObject type = definition.has("anyOf") ? definition.getAsJsonArray("anyOf").get(0).getAsJsonObject() : definition;
            if (!name.startsWith("obj-") || !type.has("properties")) {
                continue;
            }
            for (Map.Entry<String, JsonElement> property : type.getAsJsonObject("properties").entrySet()) {
                JsonObject described = property.getValue().getAsJsonObject();
                String setting = name.substring(name.lastIndexOf('-') + 1) + "." + property.getKey();
                boolean value = described.has("$ref") && described.get("$ref").getAsString().endsWith("/procedural-value");
                if (described.has("x-unset")) {
                    unset.put(setting, described.get("x-unset").toString());
                }
                if (described.has("x-unset") ? described.has("default") : value && !described.has("default")) {
                    silent.add(setting);
                }
            }
        }
        assertEquals(List.of(), silent);
        assertEquals("2", unset.get("partcluster.radius"));
        assertEquals("1", unset.get("proceduralpart.at"));
        assertEquals("{\"setting\":\"radius\"}", unset.get("partblob.height"));
        assertEquals("\"parent\"", unset.get("partstem.pitch"));
        assertEquals("\"outward\"", unset.get("partstem.facing"));
        assertEquals("{\"setting\":\"style\"}", unset.get("irisdungeoncorridor.fluid"));
        assertEquals("\"fitted\"", unset.get("irisdungeonroom.ceiling"));
        assertEquals("\"fitted\"", unset.get("irisdungeonroom.pillars"));
    }

    private void compare(String type, JsonObject schema) {
        JsonObject exported = defaults.getAsJsonObject(type);
        for (Map.Entry<String, JsonElement> property : schema.getAsJsonObject("properties").entrySet()) {
            JsonObject described = property.getValue().getAsJsonObject();
            if (described.has("default")) {
                assertEquals(type + "." + property.getKey(), described.get("default"), exported.get(property.getKey()));
            }
        }
    }
}
