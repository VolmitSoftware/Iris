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

package art.arcane.iris.pack.schema;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.platform.reflect.KeyedType;
import art.arcane.volmlib.util.json.JSONTokener;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.flag.MantleFlagAdapter;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/** Writes a setting's default the way a pack file would. */
final class SchemaDefaults {
    private static final Gson GSON = gson();

    private SchemaDefaults() {
    }

    static Object json(Object value) {
        return new JSONTokener(GSON.toJson(value)).nextValue();
    }

    private static Gson gson() {
        GsonBuilder builder = new GsonBuilder().disableHtmlEscaping()
                .registerTypeAdapter(MantleFlag.class, new MantleFlagAdapter())
                .registerTypeAdapterFactory(KeyedType::createTypeAdapter);
        new IrisCave().registerTypeAdapters(builder);
        return builder.create();
    }
}
