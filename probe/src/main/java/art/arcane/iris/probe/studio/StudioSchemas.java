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

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.pack.schema.SchemaBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Map;
import java.util.TreeMap;

final class StudioSchemas {
    private static final String HTML = "x-intellij-html-description";

    private StudioSchemas() {
    }

    static JsonObject export(IrisData pack) {
        JsonObject types = new JsonObject();
        JsonObject definitions = new JsonObject();
        for (ResourceLoader<?> loader : StudioModel.loaders(pack)) {
            if (loader.supportsSchemas()) {
                String folder = loader.getFolderName();
                JsonObject schema = withoutHtml(JsonParser.parseString(
                        new SchemaBuilder(loader.getObjectClass(), pack).construct().toString())).getAsJsonObject();
                merge(definitions, folder, schema.remove("definitions").getAsJsonObject());
                types.add(folder, schema);
            }
        }
        JsonObject schemas = new JsonObject();
        schemas.add("types", types);
        JsonObject sorted = new JsonObject();
        new TreeMap<>(definitions.asMap()).forEach(sorted::add);
        schemas.add("definitions", sorted);
        return schemas;
    }

    static void merge(JsonObject shared, String folder, JsonObject definitions) {
        for (Map.Entry<String, JsonElement> definition : definitions.entrySet()) {
            JsonElement known = shared.get(definition.getKey());
            if (known == null) {
                shared.add(definition.getKey(), definition.getValue());
            } else if (!known.equals(definition.getValue())) {
                throw new IllegalStateException("The " + folder + " schema describes " + definition.getKey() + " differently from another type");
            }
        }
    }

    static JsonElement withoutHtml(JsonElement element) {
        if (element instanceof JsonObject object) {
            object.remove(HTML);
            object.asMap().values().forEach(StudioSchemas::withoutHtml);
        } else if (element instanceof JsonArray array) {
            array.forEach(StudioSchemas::withoutHtml);
        }
        return element;
    }
}
