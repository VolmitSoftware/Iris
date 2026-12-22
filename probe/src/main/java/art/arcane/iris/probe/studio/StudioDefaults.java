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
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.lang.reflect.Field;
import java.util.Map;

/**
 * The value each setting has when a pack file leaves it out, written as the pack file would. A setting without one is absent.
 */
final class StudioDefaults {
    private StudioDefaults() {
    }

    static JsonObject export(IrisData pack, StudioModel model) {
        JsonObject defaults = new JsonObject();
        for (Map.Entry<String, Class<?>> type : model.objects().entrySet()) {
            defaults.add(type.getKey(), defaults(type.getValue(), pack.getGson()));
        }
        return defaults;
    }

    private static JsonObject defaults(Class<?> type, Gson gson) {
        try {
            Object instance = type.getDeclaredConstructor().newInstance();
            JsonObject defaults = new JsonObject();
            for (Field property : StudioModel.properties(type)) {
                Object value = property.get(instance);
                if (value != null) {
                    defaults.add(property.getName(), gson.toJsonTree(value, property.getGenericType()));
                }
            }
            return defaults;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException("No defaults for " + type.getName(), failure);
        }
    }
}
