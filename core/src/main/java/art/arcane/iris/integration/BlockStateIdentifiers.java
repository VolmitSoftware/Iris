package art.arcane.iris.integration;

import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.collection.Pair;

import java.util.stream.Collectors;

public final class BlockStateIdentifiers {
    private BlockStateIdentifiers() {
    }

    public static Pair<Identifier, KMap<String, String>> parseState(Identifier key) {
        String raw = key.key();
        int open = raw.indexOf('[');
        int close = raw.lastIndexOf(']');
        if (open < 0 && close < 0) {
            return new Pair<>(key, new KMap<>());
        }
        if (!isSingleTrailingStateSuffix(raw, open, close)) {
            throw new IllegalArgumentException("Malformed block state \"" + key + "\" (expected block[key=value])");
        }

        KMap<String, String> properties = parseProperties(key, raw.substring(open + 1, close));
        return new Pair<>(new Identifier(key.namespace(), raw.substring(0, open)), properties);
    }

    public static Identifier buildState(Identifier key, KMap<String, String> state) {
        if (state.isEmpty()) {
            return key;
        }
        String path = state.entrySet()
                .stream()
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining(",", key.key() + "[", "]"));
        return new Identifier(key.namespace(), path);
    }

    private static boolean isSingleTrailingStateSuffix(String raw, int open, int close) {
        return open > 0 && close == raw.length() - 1 && close >= open
                && raw.indexOf('[', open + 1) < 0 && raw.indexOf(']') == close;
    }

    private static KMap<String, String> parseProperties(Identifier key, String state) {
        KMap<String, String> properties = new KMap<>();
        if (state.isEmpty()) {
            return properties;
        }
        for (String entry : state.split(",", -1)) {
            String[] pair = entry.split("=", 2);
            if (pair.length != 2 || pair[0].isBlank() || pair[1].isBlank()) {
                throw new IllegalArgumentException("Malformed block state \"" + entry + "\" in \"" + key + "\" (expected key=value)");
            }
            if (properties.put(pair[0].trim(), pair[1].trim()) != null) {
                throw new IllegalArgumentException("Duplicate block property \"" + pair[0] + "\" in \"" + key + "\"");
            }
        }
        return properties;
    }
}
