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
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class StudioSchemasTest {
    @Test
    public void everyJsonResourceTypeHasItsRootSchema() {
        JsonObject schemas = StudioDataFixture.json("schemas.json").getAsJsonObject();
        assertEquals(Set.of("types", "definitions"), schemas.keySet());
        Set<String> written = new TreeSet<>();
        for (JsonElement type : StudioDataFixture.json("options.json").getAsJsonObject().getAsJsonArray("resourceTypes")) {
            if (type.getAsJsonObject().get("extension").getAsString().equals("json")) {
                written.add(type.getAsJsonObject().get("folder").getAsString());
            }
        }
        JsonObject types = schemas.getAsJsonObject("types");
        assertEquals(new ArrayList<>(written), new ArrayList<>(types.keySet()));
        for (String folder : types.keySet()) {
            JsonObject root = types.getAsJsonObject(folder);
            assertFalse(folder, root.has("definitions"));
            assertFalse(folder, root.getAsJsonObject("properties").isEmpty());
        }
    }

    @Test
    public void everyReferenceResolvesAndNoHtmlCopyIsLeft() {
        JsonObject schemas = StudioDataFixture.json("schemas.json").getAsJsonObject();
        JsonObject definitions = schemas.getAsJsonObject("definitions");
        assertEquals(new ArrayList<>(new TreeSet<>(definitions.keySet())), new ArrayList<>(definitions.keySet()));
        List<JsonElement> open = new ArrayList<>(List.of(schemas));
        int references = 0;
        while (!open.isEmpty()) {
            JsonElement element = open.removeLast();
            if (element instanceof JsonArray array) {
                open.addAll(array.asList());
            } else if (element instanceof JsonObject object) {
                assertFalse(object.has("x-intellij-html-description"));
                if (object.has("$ref")) {
                    String reference = object.get("$ref").getAsString();
                    assertTrue(reference, definitions.has(reference.substring("#/definitions/".length())));
                    references++;
                }
                open.addAll(object.asMap().values());
            }
        }
        assertTrue(references > 0);
    }

    @Test
    public void onlyListsOfSnippetsTakeASnippetThatHoldsAList() {
        JsonObject part = settings("generation-procedural-part-proceduralpart");
        assertTrue(part.getAsJsonObject("children").get("x-snippet-lists").getAsBoolean());
        assertFalse(part.getAsJsonObject("blocks").has("x-snippet-lists"));
        assertFalse(settings("generation-procedural-part-partcluster").getAsJsonObject("part").toString().contains("x-snippet-lists"));
    }

    private static JsonObject settings(String type) {
        JsonObject definition = StudioDataFixture.json("schemas.json").getAsJsonObject().getAsJsonObject("definitions").getAsJsonObject("obj-art-arcane-iris-" + type);
        return (definition.has("anyOf") ? definition.getAsJsonArray("anyOf").get(0).getAsJsonObject() : definition).getAsJsonObject("properties");
    }

    @Test
    public void twoDifferentDefinitionsWithOneNameAreRefused() {
        JsonObject shared = new JsonObject();
        StudioSchemas.merge(shared, "biomes", object("{\"range\":{\"type\":\"object\"}}"));
        StudioSchemas.merge(shared, "regions", object("{\"range\":{\"type\":\"object\"}}"));
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> StudioSchemas.merge(shared, "caves", object("{\"range\":{\"type\":\"string\"}}")));
        assertTrue(failure.getMessage(), failure.getMessage().contains("caves") && failure.getMessage().contains("range"));
    }

    @Test
    public void metadataFromTheSchemaBuilderIsKept() {
        JsonObject cleaned = StudioSchemas.withoutHtml(object("{\"a\":{\"x-doc\":\"Text\",\"default\":{\"min\":1},"
                + "\"x-options\":{\"open\":true,\"sources\":[{\"kind\":\"block\"}]},\"x-intellij-html-description\":\"<b>\"}}")).getAsJsonObject();
        assertEquals("{\"a\":{\"x-doc\":\"Text\",\"default\":{\"min\":1},\"x-options\":{\"open\":true,\"sources\":[{\"kind\":\"block\"}]}}}",
                cleaned.toString());
    }

    private static JsonObject object(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }
}
