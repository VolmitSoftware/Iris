package art.arcane.iris.studio.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.IOException;

/**
 * Reads the text of a block entity as Minecraft writes it. The game accepts more, such as white space inside an escape,
 * and its versions differ in it: all of that is refused here, so that text which is read means the same to the game.
 */
final class SnbtText {
    private static final int MAX_DEPTH = 64;

    private final String text;
    private int at;

    private SnbtText(String text) {
        this.text = text;
    }

    /** The members of the block entity, with numbers as the text they stand as. */
    static JsonObject read(String text) throws IOException {
        SnbtText reader = new SnbtText(text);
        JsonElement root = reader.value(0);
        reader.skip();
        if (reader.at < text.length() || !(root instanceof JsonObject compound)) {
            throw reader.unknown();
        }
        return compound;
    }

    private JsonElement value(int depth) throws IOException {
        if (depth > MAX_DEPTH) {
            throw unknown();
        }
        if (next('{')) {
            return compound(depth);
        }
        return next('[') ? list(depth) : new JsonPrimitive(string());
    }

    private JsonObject compound(int depth) throws IOException {
        JsonObject compound = new JsonObject();
        while (!next('}')) {
            String key = string();
            if (compound.has(key) || !next(':')) {
                throw unknown();
            }
            compound.add(key, value(depth + 1));
            separator('}');
        }
        return compound;
    }

    private JsonArray list(int depth) throws IOException {
        JsonArray list = new JsonArray();
        if (text.startsWith("B;", at) || text.startsWith("I;", at) || text.startsWith("L;", at)) {
            at += 2;
        }
        while (!next(']')) {
            list.add(value(depth + 1));
            separator(']');
        }
        return list;
    }

    private void separator(char end) throws IOException {
        if (!next(',') && (at == text.length() || text.charAt(at) != end)) {
            throw unknown();
        }
    }

    private String string() throws IOException {
        if (next('"')) {
            return quoted('"');
        }
        if (next('\'')) {
            return quoted('\'');
        }
        int start = at;
        while (at < text.length() && bare(text.charAt(at))) {
            at++;
        }
        if (start == at) {
            throw unknown();
        }
        return text.substring(start, at);
    }

    private String quoted(char quote) throws IOException {
        StringBuilder string = new StringBuilder();
        for (char each = take(); each != quote; each = take()) {
            if (each == '\\') {
                string.append(escaped(take()));
            } else {
                string.append(each);
            }
        }
        return string.toString();
    }

    private String escaped(char kind) throws IOException {
        return switch (kind) {
            case '\\', '"', '\'' -> String.valueOf(kind);
            case 's' -> " ";
            case 'b' -> "\b";
            case 't' -> "\t";
            case 'n' -> "\n";
            case 'f' -> "\f";
            case 'r' -> "\r";
            case 'x' -> point(2);
            case 'u' -> point(4);
            case 'U' -> point(8);
            default -> throw unknown();
        };
    }

    private String point(int digits) throws IOException {
        int point = 0;
        for (int index = 0; index < digits; index++) {
            char digit = take();
            if (digit > 'f' || Character.digit(digit, 16) < 0) {
                throw unknown();
            }
            point = point << 4 | Character.digit(digit, 16);
        }
        if (!Character.isValidCodePoint(point)) {
            throw unknown();
        }
        return Character.toString(point);
    }

    private static boolean bare(char each) {
        return each >= '0' && each <= '9' || each >= 'a' && each <= 'z' || each >= 'A' && each <= 'Z' || each == '_' || each == '-' || each == '.' || each == '+';
    }

    private boolean next(char expected) {
        skip();
        if (at == text.length() || text.charAt(at) != expected) {
            return false;
        }
        at++;
        return true;
    }

    private void skip() {
        while (at < text.length() && " \t\r\n".indexOf(text.charAt(at)) >= 0) {
            at++;
        }
    }

    private char take() throws IOException {
        if (at == text.length()) {
            throw unknown();
        }
        return text.charAt(at++);
    }

    private IOException unknown() {
        return new IOException("Unreadable block entity text at " + at);
    }
}
