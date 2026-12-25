package art.arcane.iris.modded.command;

import art.arcane.iris.studio.editor.StudioPairing;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Reads {@code name=value} arguments, or plain values in the order of the names, as the Bukkit command does. */
final class ModdedEditorArguments {
    private static final List<String> NAMES = List.of("pack", "stop", "apply", "pregen", "launch");

    private ModdedEditorArguments() {
    }

    static StudioPairing.Request parse(String raw) {
        Map<String, String> values = new HashMap<>();
        List<String> tokens = raw.isBlank() ? List.of() : List.of(raw.strip().split("\\s+"));
        for (String token : tokens) {
            int equals = token.indexOf('=');
            if (equals >= 0) {
                put(values, token.substring(0, equals).toLowerCase(Locale.ROOT), token.substring(equals + 1));
            }
        }
        for (String token : tokens) {
            if (token.indexOf('=') < 0) {
                put(values, nextName(values, token), token);
            }
        }
        return new StudioPairing.Request(values.getOrDefault("pack", "overworld"), flag(values, "stop"),
                flag(values, "apply"), flag(values, "pregen"), values.getOrDefault("launch", "manual"));
    }

    private static void put(Map<String, String> values, String name, String value) {
        if (!NAMES.contains(name)) {
            throw new IllegalArgumentException("unknown option '" + name + "'");
        }
        if (value.isEmpty()) {
            throw new IllegalArgumentException("option '" + name + "' needs a value");
        }
        if (values.putIfAbsent(name, value) != null) {
            throw new IllegalArgumentException("option '" + name + "' given twice");
        }
    }

    private static String nextName(Map<String, String> values, String token) {
        for (String name : NAMES) {
            if (!values.containsKey(name)) {
                return name;
            }
        }
        throw new IllegalArgumentException("unexpected argument '" + token + "'");
    }

    private static boolean flag(Map<String, String> values, String name) {
        String value = values.getOrDefault(name, "false").toLowerCase(Locale.ROOT);
        return switch (value) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException(name + " must be true or false");
        };
    }
}
