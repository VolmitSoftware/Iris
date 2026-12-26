package art.arcane.iris.generation.datapack.pack;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.MalformedJsonException;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** A JSON value that keeps numbers as text, so a float is read from the digits of the file and never through a double. */
public final class Json {
    public enum Kind {OBJECT, ARRAY, STRING, NUMBER, BOOLEAN, NULL}

    private static final Json NOTHING = new Json(Kind.NULL, null);
    private static final Json TRUE = new Json(Kind.BOOLEAN, Boolean.TRUE);
    private static final Json FALSE = new Json(Kind.BOOLEAN, Boolean.FALSE);

    private final Kind kind;
    private final Object content;

    private Json(Kind kind, Object content) {
        this.kind = kind;
        this.content = content;
    }

    public static Json object() {
        return new Json(Kind.OBJECT, new LinkedHashMap<String, Json>());
    }

    public static Json array() {
        return new Json(Kind.ARRAY, new ArrayList<Json>());
    }

    public static Json of(String text) {
        return new Json(Kind.STRING, text);
    }

    public static Json of(boolean value) {
        return value ? TRUE : FALSE;
    }

    public static Json of(int value) {
        return new Json(Kind.NUMBER, Integer.toString(value));
    }

    public static Json of(float value) {
        return new Json(Kind.NUMBER, Float.toString(value));
    }

    public static Json of(double value) {
        return new Json(Kind.NUMBER, Double.toString(value));
    }

    public static Json typed(String type) {
        return object().with("type", of(type));
    }

    public static Json parse(String text) {
        try (JsonReader reader = new JsonReader(new StringReader(text))) {
            Json value = read(reader);
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw new MalformedJsonException("text after the end of the value");
            }
            return value;
        } catch (IOException | IllegalStateException | NumberFormatException error) {
            throw new IllegalArgumentException("Not valid JSON: " + error.getMessage(), error);
        }
    }

    private static Json read(JsonReader reader) throws IOException {
        switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                Json object = object();
                Map<String, Json> members = object.members();
                reader.beginObject();
                while (reader.hasNext()) {
                    String name = reader.nextName();
                    if (members.put(name, read(reader)) != null) {
                        throw new MalformedJsonException("the field " + name + " is there twice");
                    }
                }
                reader.endObject();
                return object;
            }
            case BEGIN_ARRAY -> {
                Json array = array();
                List<Json> elements = array.elements();
                reader.beginArray();
                while (reader.hasNext()) {
                    elements.add(read(reader));
                }
                reader.endArray();
                return array;
            }
            case STRING -> {
                return of(reader.nextString());
            }
            case NUMBER -> {
                return new Json(Kind.NUMBER, reader.nextString());
            }
            case BOOLEAN -> {
                return of(reader.nextBoolean());
            }
            case NULL -> {
                reader.nextNull();
                return NOTHING;
            }
            default -> throw new MalformedJsonException("unexpected " + reader.peek());
        }
    }

    public Kind kind() {
        return kind;
    }

    public boolean isObject() {
        return kind == Kind.OBJECT;
    }

    public boolean isArray() {
        return kind == Kind.ARRAY;
    }

    public boolean isString() {
        return kind == Kind.STRING;
    }

    public boolean isNumber() {
        return kind == Kind.NUMBER;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Json> members() {
        return isObject() ? (Map<String, Json>) content : Collections.emptyMap();
    }

    @SuppressWarnings("unchecked")
    public List<Json> elements() {
        return isArray() ? (List<Json>) content : Collections.emptyList();
    }

    public Json get(String name) {
        return members().get(name);
    }

    /** Like {@link #get}, but a missing field is an error. */
    public Json need(String name) {
        Json value = get(name);
        if (value == null) {
            throw new IllegalArgumentException("the field " + name + " is missing");
        }
        return value;
    }

    public boolean has(String name) {
        return members().containsKey(name);
    }

    public Json with(String name, Json value) {
        require(Kind.OBJECT);
        members().put(name, value);
        return this;
    }

    public Json add(Json value) {
        require(Kind.ARRAY);
        elements().add(value);
        return this;
    }

    public String asString() {
        require(Kind.STRING);
        return (String) content;
    }

    public boolean asBoolean() {
        require(Kind.BOOLEAN);
        return (Boolean) content;
    }

    public float asFloat() {
        return Float.parseFloat(digits());
    }

    public double asDouble() {
        return Double.parseDouble(digits());
    }

    public int asInt() {
        String digits = digits();
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException notWhole) {
            return new BigDecimal(digits).intValue();
        }
    }

    public Json copy() {
        if (isObject()) {
            Json copy = object();
            for (Map.Entry<String, Json> member : members().entrySet()) {
                copy.members().put(member.getKey(), member.getValue().copy());
            }
            return copy;
        }
        if (isArray()) {
            Json copy = array();
            for (Json element : elements()) {
                copy.elements().add(element.copy());
            }
            return copy;
        }
        return this;
    }

    private String digits() {
        require(Kind.NUMBER);
        return (String) content;
    }

    private void require(Kind expected) {
        if (kind != expected) {
            throw new IllegalArgumentException("Expected " + expected.name().toLowerCase(Locale.ROOT) + " and found " + brief());
        }
    }

    public String brief() {
        String text = toString();
        return text.length() <= 80 ? text : text.substring(0, 77) + "...";
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Json json && kind == json.kind && Objects.equals(content, json.content);
    }

    @Override
    public int hashCode() {
        return 31 * kind.ordinal() + Objects.hashCode(content);
    }

    @Override
    public String toString() {
        StringBuilder text = new StringBuilder();
        write(text);
        return text.toString();
    }

    private void write(StringBuilder text) {
        switch (kind) {
            case OBJECT -> {
                text.append('{');
                boolean first = true;
                for (Map.Entry<String, Json> member : members().entrySet()) {
                    if (!first) {
                        text.append(',');
                    }
                    first = false;
                    quote(text, member.getKey());
                    text.append(':');
                    member.getValue().write(text);
                }
                text.append('}');
            }
            case ARRAY -> {
                text.append('[');
                boolean first = true;
                for (Json element : elements()) {
                    if (!first) {
                        text.append(',');
                    }
                    first = false;
                    element.write(text);
                }
                text.append(']');
            }
            case STRING -> quote(text, (String) content);
            default -> text.append(content);
        }
    }

    private static void quote(StringBuilder text, String raw) {
        text.append('"');
        for (int i = 0; i < raw.length(); i++) {
            char character = raw.charAt(i);
            if (character == '"' || character == '\\') {
                text.append('\\').append(character);
            } else if (character < ' ') {
                String hex = Integer.toHexString(character);
                text.append("\\u").append("0000", 0, 4 - hex.length()).append(hex);
            } else {
                text.append(character);
            }
        }
        text.append('"');
    }
}
