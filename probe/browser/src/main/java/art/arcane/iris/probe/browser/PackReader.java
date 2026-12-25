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

package art.arcane.iris.probe.browser;

import art.arcane.iris.pack.loading.SnippetFolder;
import art.arcane.iris.pack.value.WeightedReference;
import art.arcane.iris.pack.value.WeightedReferenceAdapter;
import art.arcane.volmlib.util.collection.KList;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.function.DoubleFunction;
import java.util.function.Function;

/**
 * Reads one file as leniently as Iris, with the JSON reader that Iris uses. Where Iris logs an error and goes on with a
 * default, this throws a {@link PackProblem}.
 */
final class PackReader {
    private final PreviewPack pack;
    private final PackReader user;
    private final String file;
    private final Reading reading;
    private final JsonReader json;
    private int propertyStart;

    PackReader(PreviewPack pack, String file, String text) {
        this(pack, null, file, text, new Reading());
    }

    private PackReader(PreviewPack pack, PackReader user, String file, String text, Reading reading) {
        this.pack = pack;
        this.user = user;
        this.file = file;
        this.reading = reading;
        reading.files.add(file);
        this.json = new JsonReader(new StringReader(text));
        json.setStrictness(Strictness.LENIENT);
    }

    Reading reading() {
        return reading;
    }

    /** The content of the file, or of the snippet that is there in its place. */
    <T> T whole(Entry<T> entry) {
        T value = required(entry);
        if (peek() != JsonToken.END_DOCUMENT) {
            throw problem("Something follows the end of the content");
        }
        return value;
    }

    /** Null when the file says so. */
    <T> T object(Entry<T> entry) {
        return switch (peek()) {
            case NULL -> nothing(null);
            case STRING -> snippet(json(json::nextString), entry).required(entry);
            case BEGIN_OBJECT -> {
                PackProblem.Place place = new PackProblem.Place(file, json.getPath());
                T value = entry.read.apply(this);
                reading.parts.add(new Reading.Part(value, place));
                yield value;
            }
            default -> throw problem("Expected an object");
        };
    }

    /** An object that a pack may write as a number alone. */
    <T> T value(Entry<T> entry, DoubleFunction<T> plain) {
        return peek() == JsonToken.NUMBER ? plain.apply(number(0D)) : object(entry);
    }

    PackProblem unknown(String property) {
        return problem("Unknown property " + property);
    }

    void require(String property, List<String> seen) {
        if (!seen.contains(property)) {
            throw previous().problem("The property " + property + " is missing");
        }
    }

    /** A snippet that holds a list stands for all of its entries. */
    <T> KList<T> list(Entry<T> entry) {
        KList<T> list = new KList<>();
        addTo(list, entry);
        return list;
    }

    <T extends WeightedReference> KList<T> references(WeightedReferenceAdapter<T> adapter) {
        KList<T> list = new KList<>();
        elements(() -> {
            String start = json.getPath();
            T entry;
            try {
                entry = adapter.read(json);
            } catch (JsonParseException failure) {
                String message = failure.getMessage();
                int end = message.lastIndexOf(" at $");
                String at = message.substring(end + " at ".length());
                throw new PackProblem.Place(file, at.startsWith(start) ? at : start).problem(message.substring(0, end));
            }
            reading.add(entry.getReferenceKey());
            reading.add(entry.getWeight());
            reading.add(entry.isWrittenAsObject());
            list.add(entry);
        });
        return list;
    }

    /** What a snippet file holds, which is one entry or a list of them. */
    <T> List<T> snippetContent(Entry<T> entry) {
        return peek() == JsonToken.BEGIN_ARRAY ? list(entry) : List.of(required(entry));
    }

    /** The name of the next property, or null at the end of the object. */
    String property(boolean first) {
        return json(() -> {
            if (first) {
                json.beginObject();
                reading.add('{');
            }
            if (json.hasNext()) {
                propertyStart = reading.content.length();
                return reading.add(json.nextName());
            }
            json.endObject();
            reading.add('}');
            return null;
        });
    }

    /** Leaves out the property that was named last. */
    void skip() {
        reading.content.setLength(propertyStart);
        json(() -> {
            json.skipValue();
            return null;
        });
    }

    double number(double fallback) {
        return switch (peek()) {
            case NULL -> nothing(fallback);
            case NUMBER, STRING -> {
                double number = json(json::nextDouble);
                reading.add(Double.doubleToLongBits(number));
                yield number;
            }
            default -> throw problem("Expected a number");
        };
    }

    Integer integer(Integer fallback) {
        return switch (peek()) {
            case NULL -> nothing(fallback);
            case NUMBER, STRING -> reading.add(json(json::nextInt));
            default -> throw problem("Expected a whole number");
        };
    }

    Long seed(Long fallback) {
        return switch (peek()) {
            case NULL -> nothing(fallback);
            case NUMBER, STRING -> reading.add(json(json::nextLong));
            default -> throw problem("Expected a whole number");
        };
    }

    boolean flag(boolean fallback) {
        return switch (peek()) {
            case NULL -> nothing(fallback);
            case BOOLEAN -> reading.add(json(json::nextBoolean));
            case STRING -> reading.add(Boolean.parseBoolean(json(json::nextString)));
            default -> throw problem("Expected true or false");
        };
    }

    String text() {
        return switch (peek()) {
            case NULL -> nothing(null);
            case BOOLEAN -> reading.add(Boolean.toString(json(json::nextBoolean)));
            case NUMBER, STRING -> reading.add(json(json::nextString));
            default -> throw problem("Expected a text");
        };
    }

    /** The values are passed in, since a lookup by the class of an enum also loads what its methods name. */
    <T extends Enum<T>> T choice(T[] values) {
        String name = text();
        if (name == null) {
            return null;
        }
        for (T value : values) {
            if (value.name().equals(name)) {
                return value;
            }
        }
        throw problem("Unknown value " + name);
    }

    KList<String> texts() {
        if (peek() == JsonToken.NULL) {
            return nothing(null);
        }
        KList<String> list = new KList<>();
        elements(() -> list.add(text()));
        return list;
    }

    private <T> T required(Entry<T> entry) {
        T value = object(entry);
        if (value == null) {
            throw problem("Expected an object");
        }
        return value;
    }

    private <T> void addTo(KList<T> list, Entry<T> entry) {
        elements(() -> {
            if (json.peek() == JsonToken.NULL) {
                skipTrailingComma();
                return;
            }
            if (json.peek() != JsonToken.STRING) {
                list.add(required(entry));
                return;
            }
            PackReader snippet = snippet(json.nextString(), entry);
            if (snippet.peek() == JsonToken.BEGIN_ARRAY) {
                snippet.addTo(list, entry);
            } else {
                list.add(snippet.required(entry));
            }
        });
    }

    private void elements(Element element) {
        if (peek() != JsonToken.BEGIN_ARRAY) {
            throw problem("Expected a list");
        }
        json(() -> {
            json.beginArray();
            reading.add('[');
            while (json.hasNext()) {
                element.read();
            }
            json.endArray();
            reading.add(']');
            return null;
        });
    }

    /** Lenient JSON has a null after the last comma. */
    private void skipTrailingComma() throws IOException {
        json.nextNull();
        if (json.hasNext()) {
            throw previous().problem("Expected an object");
        }
    }

    private PackReader snippet(String reference, Entry<?> entry) {
        if (entry.snippetType == null || !reference.startsWith(SnippetFolder.PREFIX)) {
            throw previous().problem("Expected an object");
        }
        String path = new SnippetFolder(entry.snippetType).keyOf(reference) + PreviewPack.SUFFIX;
        for (PackReader reader = this; reader != null; reader = reader.user) {
            if (reader.file.equals(path)) {
                throw previous().problem("The snippet " + reference + " contains itself");
            }
        }
        return new PackReader(pack, this, path, pack.text(path, previous()), reading);
    }

    private <T> T nothing(T fallback) {
        return json(() -> {
            json.nextNull();
            reading.add(null);
            return fallback;
        });
    }

    private JsonToken peek() {
        return json(json::peek);
    }

    private <T> T json(Read<T> read) {
        try {
            return read.read();
        } catch (IOException | IllegalStateException | NumberFormatException failure) {
            throw problem(shortened(failure.getMessage()));
        }
    }

    // The JSON reader ends its messages with the path, which a problem has anyway, and a link for programmers.
    private static String shortened(String message) {
        int end = message.indexOf(" path $");
        return end < 0 ? message : message.substring(0, end);
    }

    private PackProblem problem(String message) {
        return new PackProblem.Place(file, json.getPath()).problem(message);
    }

    /** Where the value lies that was read last. */
    private PackProblem.Place previous() {
        return new PackProblem.Place(file, json.getPreviousPath());
    }

    /** How one kind of object is read, and the folder of the snippets that may stand for it, or null. */
    record Entry<T>(Function<PackReader, T> read, String snippetType) {
    }

    @FunctionalInterface
    private interface Read<T> {
        T read() throws IOException;
    }

    @FunctionalInterface
    private interface Element {
        void read() throws IOException;
    }
}
