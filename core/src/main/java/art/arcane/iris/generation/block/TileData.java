/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.generation.block;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import com.google.gson.Gson;
import art.arcane.iris.pack.loading.LenientJson;
import art.arcane.volmlib.util.collection.KMap;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Objects;

@SuppressWarnings("ALL")
@Getter
@EqualsAndHashCode
@AllArgsConstructor
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TileData implements Cloneable {
    private static final Gson gson = LenientJson.builder().disableHtmlEscaping().setObjectToNumberStrategy(com.google.gson.ToNumberPolicy.LONG_OR_DOUBLE).create();
    private static volatile TileReader PLATFORM_READER = null;
    private static volatile TileFactory PLATFORM_FACTORY = null;

    public interface TileReader {
        TileData read(DataInputStream in) throws IOException;
    }

    public interface TileFactory {
        TileData create(NativeBlockState state, KMap<String, Object> properties);
    }

    public static synchronized TileReader bindPlatformReader(TileReader reader) {
        TileReader previous = PLATFORM_READER;
        PLATFORM_READER = Objects.requireNonNull(reader, "reader");
        return previous;
    }

    public static synchronized TileFactory bindPlatformFactory(TileFactory factory) {
        TileFactory previous = PLATFORM_FACTORY;
        PLATFORM_FACTORY = Objects.requireNonNull(factory, "factory");
        return previous;
    }

    public static synchronized void restorePlatformReader(TileReader reader) {
        PLATFORM_READER = reader;
    }

    public static synchronized void restorePlatformFactory(TileFactory factory) {
        PLATFORM_FACTORY = factory;
    }

    /**
     * The block key this tile belongs to, stored as text so the field type never drags a platform
     * material type onto a Gson field walk or into generated equals/hashCode/toString.
     * <p>
     * Gson data-compat: Material serialized as its enum name, so the same JSON member name with a
     * String type parses every existing pack byte-for-byte. Persisted values are either a legacy
     * uppercase enum name ("CHEST") or a namespaced key ("minecraft:chest"); the platform resolves both.
     */
    @Getter(AccessLevel.NONE)
    @NonNull
    private String material;
    @NonNull
    private KMap<String, Object> properties;

    /**
     * The platform-neutral block key. Safe on every platform - use this instead of resolving a
     * Material anywhere outside the Bukkit adapter.
     */
    public String getMaterialKey() {
        return material;
    }

    public static TileData of(NativeBlockState state, KMap<String, Object> properties) {
        TileFactory factory = PLATFORM_FACTORY;
        return factory == null ? null : factory.create(state, properties);
    }

    public static TileData read(DataInputStream in) throws IOException {
        TileReader reader = PLATFORM_READER;
        if (reader != null) {
            return reader.read(in);
        }
        return new TileData(in.readUTF(), parseProperties(in.readUTF()));
    }

    // Gson reads the stored properties as an untyped map; the writer only ever stores string keys.
    @SuppressWarnings("unchecked")
    public static KMap<String, Object> parseProperties(String json) {
        return gson.fromJson(json, KMap.class);
    }

    public void toBinary(DataOutputStream out) throws IOException {
        // The field already holds the canonical key form that this stream has always carried.
        out.writeUTF(material == null ? "" : material);
        out.writeUTF(gson.toJson(properties));
    }

    @Override
    public TileData clone() {
        TileData clone = new TileData();
        clone.material = material;
        clone.properties = properties.copy(); //TODO make a deep copy
        return clone;
    }

    @Override
    public String toString() {
        return String.valueOf(material) + gson.toJson(properties);
    }
}
