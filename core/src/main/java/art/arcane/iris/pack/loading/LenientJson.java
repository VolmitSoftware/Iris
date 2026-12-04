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

package art.arcane.iris.pack.loading;

import com.google.gson.GsonBuilder;
import com.google.gson.stream.JsonReader;

import java.io.Reader;

/**
 * Lenient JSON parsing that links against every Gson a supported runtime ships.
 * <p>
 * Gson 2.11 deprecated {@code setLenient} in favour of {@code setStrictness(Strictness.LENIENT)}, but the mod loaders
 * hand Iris the Gson that Minecraft ships, and Minecraft 1.21.1 ships Gson 2.10.1, which has no {@code Strictness}
 * class. The deprecated calls are the only ones that work on every target, so they live here and nowhere else.
 */
@SuppressWarnings("deprecation")
public final class LenientJson {
    private LenientJson() {
    }

    public static GsonBuilder builder() {
        return new GsonBuilder().setLenient();
    }

    public static JsonReader reader(Reader source) {
        JsonReader reader = new JsonReader(source);
        reader.setLenient(true);
        return reader;
    }
}
