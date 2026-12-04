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

package art.arcane.iris.pack.loading;

import art.arcane.iris.generation.runtime.IrisEngineStreamType;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.spi.IrisLogging;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonParser;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;

/**
 * Reads "snippet/..." references in pack JSON: a value of a snippet type may name a snippet file instead, and a
 * list of a snippet type may name snippet files holding several entries. A value that cannot be read falls back
 * to the type's defaults.
 */
final class SnippetTypeAdapters {
    private final Supplier<File> packFolder;

    SnippetTypeAdapters(Supplier<File> packFolder) {
        this.packFolder = packFolder;
    }

    /**
     * The adapter for snippet types and lists of them, or null for other types.
     *
     * @param registeredFactory the factory Gson knows this behaviour by, which delegate lookups skip past
     */
    <T> TypeAdapter<T> create(Gson gson, TypeToken<T> typeToken, TypeAdapterFactory registeredFactory) {
        String listedSnippetType = snippetTypeListedBy(typeToken);
        if (listedSnippetType != null) {
            return snippetListAdapter(gson, typeToken, listedSnippetType, registeredFactory);
        }

        String snippetType = snippetTypeOf(typeToken.getRawType());
        if (snippetType == null) {
            return null;
        }

        return new TypeAdapter<>() {
            @Override
            public void write(JsonWriter jsonWriter, T t) throws IOException {
                gson.getDelegateAdapter(registeredFactory, typeToken).write(jsonWriter, t);
            }

            @Override
            public T read(JsonReader reader) throws IOException {
                TypeAdapter<T> adapter = gson.getDelegateAdapter(registeredFactory, typeToken);
                String path = reader.getPath();

                if (reader.peek() == JsonToken.STRING) {
                    return readSnippetReference(adapter, snippetType, reader.nextString(), path);
                }

                JsonElement value = gson.getAdapter(JsonElement.class).read(reader);
                try {
                    return adapter.fromJsonTree(value);
                } catch (IrisEngineStreamType.UnknownStreamException unknownStream) {
                    throw unknownStream;
                } catch (Exception e) {
                    IrisLogging.error("Failed to read " + typeToken.getRawType().getCanonicalName() + " at " + path
                            + " (" + e.getMessage() + "), using defaults");
                    IrisLogging.reportError(e);
                    return defaultInstance(typeToken);
                }
            }
        };
    }

    private <T> @Nullable T readSnippetReference(TypeAdapter<T> adapter, String snippetType, String reference, String path) {
        JsonElement snippet = readSnippetFile(snippetType, reference, path);
        if (snippet == null) {
            return null;
        }

        if (snippet.isJsonArray()) {
            IrisLogging.error("Snippet " + reference + " in " + path + " holds several entries, which only a list can take");
            return null;
        }

        try {
            return adapter.fromJsonTree(snippet);
        } catch (IrisEngineStreamType.UnknownStreamException unknownStream) {
            throw unknownStream;
        } catch (Exception e) {
            IrisLogging.error("Couldn't read snippet " + reference + " in " + path + " (" + e.getMessage() + ")");
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> @Nullable T defaultInstance(TypeToken<T> typeToken) {
        try {
            return (T) typeToken.getRawType().getConstructor().newInstance();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static @Nullable String snippetTypeOf(Class<?> type) {
        Snippet snippet = type.getDeclaredAnnotation(Snippet.class);
        return snippet == null ? null : snippet.value();
    }

    private static @Nullable String snippetTypeListedBy(TypeToken<?> typeToken) {
        if (!Collection.class.isAssignableFrom(typeToken.getRawType())
                || !(typeToken.getType() instanceof ParameterizedType listType)) {
            return null;
        }

        Type[] elementTypes = listType.getActualTypeArguments();
        if (elementTypes.length != 1 || !(elementTypes[0] instanceof Class<?> elementType)) {
            return null;
        }

        return snippetTypeOf(elementType);
    }

    /** A snippet file holding a JSON array stands for all of its entries, so inside a list it becomes that many items. */
    private <T> TypeAdapter<T> snippetListAdapter(Gson gson, TypeToken<T> listType, String snippetType,
                                                  TypeAdapterFactory registeredFactory) {
        TypeAdapter<T> listAdapter = gson.getDelegateAdapter(registeredFactory, listType);

        return new TypeAdapter<>() {
            @Override
            public void write(JsonWriter writer, T list) throws IOException {
                listAdapter.write(writer, list);
            }

            @Override
            public T read(JsonReader reader) throws IOException {
                if (reader.peek() != JsonToken.BEGIN_ARRAY) {
                    return listAdapter.read(reader);
                }

                String path = reader.getPath();
                JsonArray entries = gson.getAdapter(JsonArray.class).read(reader);
                return listAdapter.fromJsonTree(withSnippetsInlined(entries, snippetType, path));
            }
        };
    }

    /** A snippet that can't be read keeps its slot as null, the way a single snippet reference loads. */
    private JsonArray withSnippetsInlined(JsonArray entries, String snippetType, String path) {
        JsonArray inlined = new JsonArray();
        for (int index = 0; index < entries.size(); index++) {
            JsonElement entry = entries.get(index);
            if (!isSnippetReference(entry)) {
                inlined.add(entry);
                continue;
            }

            JsonElement snippet = readSnippetFile(snippetType, entry.getAsString(), path + "[" + index + "]");
            if (snippet == null) {
                inlined.add(JsonNull.INSTANCE);
            } else if (snippet.isJsonArray()) {
                entriesOfSnippet(snippet.getAsJsonArray()).forEach(inlined::add);
            } else {
                inlined.add(snippet);
            }
        }

        return inlined;
    }

    /** The entries a snippet file holding a list stands for. Lenient parsing reads a trailing comma as a null entry. */
    static List<JsonElement> entriesOfSnippet(JsonArray snippet) {
        return snippet.asList().stream().filter(entry -> !entry.isJsonNull()).toList();
    }

    private static boolean isSnippetReference(JsonElement entry) {
        return entry.isJsonPrimitive()
                && entry.getAsJsonPrimitive().isString()
                && entry.getAsString().startsWith(SnippetFolder.PREFIX);
    }

    /** The parsed snippet file, or null when the reference isn't a snippet or the file can't be read. */
    private @Nullable JsonElement readSnippetFile(String snippetType, String reference, String path) {
        if (!reference.startsWith(SnippetFolder.PREFIX)) {
            return null;
        }

        SnippetFolder.Lookup lookup = new SnippetFolder(snippetType).find(packFolder.get(), reference);
        if (!lookup.found()) {
            IrisLogging.error("Couldn't find snippet " + lookup.key() + " in " + path);
            return null;
        }

        try (JsonReader snippetReader = LenientJson.reader(new FileReader(lookup.file()))) {
            return JsonParser.parseReader(snippetReader);
        } catch (Exception e) {
            IrisLogging.error("Couldn't read snippet " + lookup.key() + " in " + path + " (" + e.getMessage() + ")");
            return null;
        }
    }
}
