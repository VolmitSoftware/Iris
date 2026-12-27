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

package art.arcane.iris.pack.datapack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Map;

/** Loot tables with the names Minecraft had for their parts before 26.3. */
public final class OlderLootTables {
    private OlderLootTables() {
    }

    public static JsonObject renamed(JsonObject table) {
        return object(table, "type");
    }

    /** Minecraft 1.21.1 knows one number for a custom model. */
    public static JsonObject withModelNumbers(JsonObject table) {
        for (Map.Entry<String, JsonElement> member : table.entrySet()) {
            if (member.getKey().equals("minecraft:custom_model_data")) {
                member.setValue(member.getValue().getAsJsonObject().getAsJsonArray("floats").get(0));
            } else if (member.getValue().isJsonObject()) {
                withModelNumbers(member.getValue().getAsJsonObject());
            } else if (member.getValue().isJsonArray()) {
                for (JsonElement value : member.getValue().getAsJsonArray()) {
                    if (value.isJsonObject()) {
                        withModelNumbers(value.getAsJsonObject());
                    }
                }
            }
        }
        return table;
    }

    private static JsonObject object(JsonObject source, String typeName) {
        JsonObject renamed = new JsonObject();
        for (Map.Entry<String, JsonElement> member : source.entrySet()) {
            JsonElement value = member.getValue();
            switch (member.getKey()) {
                case "type" -> renamed.add(typeName, value);
                case "modifier" -> renamed.add("functions", array(value.getAsJsonArray(), "function"));
                case "condition" -> {
                    JsonArray conditions = new JsonArray(1);
                    conditions.add(object(value.getAsJsonObject(), "condition"));
                    renamed.add("conditions", conditions);
                }
                default -> renamed.add(member.getKey(), value.isJsonObject() ? object(value.getAsJsonObject(), "type")
                        : value.isJsonArray() ? array(value.getAsJsonArray(), "type") : value);
            }
        }
        return renamed;
    }

    private static JsonArray array(JsonArray source, String typeName) {
        JsonArray renamed = new JsonArray(source.size());
        for (JsonElement value : source) {
            renamed.add(value.isJsonObject() ? object(value.getAsJsonObject(), typeName) : value);
        }
        return renamed;
    }
}
