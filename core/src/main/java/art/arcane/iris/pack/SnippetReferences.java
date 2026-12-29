package art.arcane.iris.pack;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.SnippetFolder;
import art.arcane.iris.pack.schema.annotation.Snippet;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Reads settings written as a snippet reference from the pack's snippet files, without loading the pack. */
final class SnippetReferences implements TypeAdapterFactory {
    private final File pack;
    // The validator builds one Gson per run. Share only the input trees, never the mutable recipes.
    private final ConcurrentMap<String, JsonElement> snippets = new ConcurrentHashMap<>();

    SnippetReferences(File pack) {
        this.pack = pack;
    }

    @Override
    public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
        String listed = IrisData.snippetTypeListedBy(type);
        if (listed != null) {
            return listOf(gson, type, new SnippetFolder(listed));
        }
        Snippet snippet = type.getRawType().getAnnotation(Snippet.class);
        if (snippet == null) {
            return null;
        }
        SnippetFolder folder = new SnippetFolder(snippet.value());
        TypeAdapter<T> settings = gson.getDelegateAdapter(this, type);
        return new TypeAdapter<>() {
            @Override
            public T read(JsonReader in) throws IOException {
                if (in.peek() != JsonToken.STRING) {
                    return settings.read(in);
                }
                String reference = in.nextString();
                if (!reference.startsWith(SnippetFolder.PREFIX)) {
                    throw new JsonParseException("Invalid " + snippet.value() + " reference " + reference);
                }
                JsonElement held = held(folder, reference);
                if (held.isJsonArray()) {
                    throw new JsonParseException(folder.keyOf(reference) + " holds several entries, which only a list can take");
                }
                return settings.fromJsonTree(held);
            }

            @Override
            public void write(JsonWriter out, T value) throws IOException {
                settings.write(out, value);
            }
        };
    }

    /** Inside a list, a snippet file holding a list stands for all of its entries. */
    private <T> TypeAdapter<T> listOf(Gson gson, TypeToken<T> type, SnippetFolder folder) {
        TypeAdapter<T> list = gson.getDelegateAdapter(this, type);
        return new TypeAdapter<>() {
            @Override
            public T read(JsonReader in) throws IOException {
                if (in.peek() != JsonToken.BEGIN_ARRAY) {
                    return list.read(in);
                }
                JsonArray entries = gson.getAdapter(JsonArray.class).read(in);
                JsonArray inlined = new JsonArray();
                for (JsonElement entry : entries) {
                    boolean reference = entry.isJsonPrimitive() && entry.getAsString().startsWith(SnippetFolder.PREFIX);
                    JsonElement held = reference ? held(folder, entry.getAsString()) : entry;
                    if (reference && held.isJsonArray()) {
                        IrisData.entriesOfSnippet(held.getAsJsonArray()).forEach(inlined::add);
                    } else {
                        inlined.add(held);
                    }
                }
                return list.fromJsonTree(inlined);
            }

            @Override
            public void write(JsonWriter out, T value) throws IOException {
                list.write(out, value);
            }
        };
    }

    private JsonElement held(SnippetFolder folder, String reference) throws IOException {
        String key = folder.keyOf(reference);
        JsonElement cached = snippets.get(key);
        if (cached != null) {
            return cached;
        }
        SnippetFolder.Lookup found = folder.find(pack, reference);
        if (!found.found()) {
            throw new JsonParseException("Missing " + found.key());
        }
        JsonElement parsed = JsonParser.parseString(Files.readString(found.file().toPath()));
        JsonElement existing = snippets.putIfAbsent(key, parsed);
        return existing == null ? parsed : existing;
    }
}
