package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.loading.SnippetFolder;
import art.arcane.iris.structure.object.IrisObjectIO;
import art.arcane.volmlib.util.editor.StrictJson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds the files of a pack that run console commands: through {@code rawCommands} and {@code commandRegistry}, through
 * a snippet that does, and through block entities such as command blocks and signs.
 */
final class EditorCommandFiles {
    /** The settings Iris runs commands from. */
    static final String RAW_COMMANDS = "rawCommands";
    static final String COMMAND_REGISTRY = "commandRegistry";
    private static final String COMMAND_SNIPPETS = "snippet/command/";
    private static final String BLOCK_ENTITY = "tileData";
    // The original SNBT of a captured block entity, which wins over the other fields.
    private static final String SNBT = "nbt";
    private static final String COMMAND = "Command";
    private static final Pattern CLICK = Pattern.compile("click_event|clickEvent|run_command");
    // Before 1.21.5 the lines of a sign are JSON, which can spell any letter this way.
    private static final Pattern JSON_ESCAPE = Pattern.compile("\\\\u([0-9a-fA-F]{4})");

    private final Path root;
    private final Set<String> harmless = new HashSet<>();
    private List<String> snippetTypes;

    private EditorCommandFiles(Path root) {
        this.root = root;
    }

    /** Those of {@code names} that run commands, in the pack at {@code root}. */
    static List<String> among(Path root, Collection<String> names) throws IOException {
        EditorCommandFiles files = new EditorCommandFiles(root);
        List<String> found = new ArrayList<>();
        for (String name : names) {
            Set<String> seen = new HashSet<>();
            if (files.runs(name, seen)) {
                found.add(name);
            } else {
                files.harmless.addAll(seen);
            }
        }
        return found;
    }

    /** {@code seen} takes every file that was looked at, which also ends a circle of snippets. */
    private boolean runs(String name, Set<String> seen) throws IOException {
        if (harmless.contains(name) || !seen.add(name)) {
            return false;
        }
        Path file = root.resolve(name);
        return EditorSnapshot.ends(name, ".iob") ? objectRuns(file) : EditorSnapshot.ends(name, ".json") && jsonRuns(name, file, seen);
    }

    private static boolean objectRuns(Path file) throws IOException {
        for (String properties : IrisObjectIO.readTileProperties(file.toFile())) {
            try {
                if (blockEntityRuns(StrictJson.object(properties))) {
                    return true;
                }
            } catch (IOException unreadable) {
                return true;
            }
        }
        return false;
    }

    private boolean jsonRuns(String name, Path file, Set<String> seen) throws IOException {
        JsonElement content;
        try {
            content = JsonParser.parseString(Files.readString(file));
        } catch (JsonParseException unreadable) {
            return true;
        }
        return name.toLowerCase(Locale.ROOT).startsWith(COMMAND_SNIPPETS) && entries(content).stream().anyMatch(entry -> filled(entry, "commands")) || runs(content, seen);
    }

    private static List<JsonElement> entries(JsonElement content) {
        return content instanceof JsonArray list ? list.asList() : List.of(content);
    }

    private static boolean filled(JsonElement element, String field) {
        JsonElement value = element instanceof JsonObject object ? object.get(field) : null;
        return value != null && !value.isJsonNull() && !(value instanceof JsonArray list && list.isEmpty());
    }

    private boolean runs(JsonElement element, Set<String> seen) throws IOException {
        if (element instanceof JsonArray list) {
            for (JsonElement entry : list) {
                if (runs(entry, seen)) {
                    return true;
                }
            }
            return false;
        }
        if (element instanceof JsonObject object) {
            JsonElement registry = object.get(COMMAND_REGISTRY);
            if (filled(object, RAW_COMMANDS) || registry != null && registry.isJsonPrimitive()) {
                return true;
            }
            for (Map.Entry<String, JsonElement> field : object.entrySet()) {
                if (field.getKey().equals(BLOCK_ENTITY) ? blockEntityRuns(field.getValue()) : runs(field.getValue(), seen)) {
                    return true;
                }
            }
            return false;
        }
        return element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()
                && element.getAsString().startsWith(SnippetFolder.PREFIX) && snippetRuns(element.getAsString(), seen);
    }

    /** "snippet/name" leaves out the type, which stands with the setting, so every type is looked at. */
    private boolean snippetRuns(String reference, Set<String> seen) throws IOException {
        if (snippetRuns(reference, "", seen)) {
            return true;
        }
        for (String type : snippetTypes()) {
            if (snippetRuns(new SnippetFolder(type).keyOf(reference), type, seen)) {
                return true;
            }
        }
        return false;
    }

    private boolean snippetRuns(String key, String type, Set<String> seen) throws IOException {
        String name = key + ".json";
        try {
            Path file = root.resolve(name).normalize();
            return file.startsWith(root.resolve(SnippetFolder.PREFIX + type)) && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                    && runs(root.relativize(file).toString().replace(File.separatorChar, '/'), seen);
        } catch (InvalidPathException malformed) {
            return false;
        }
    }

    private List<String> snippetTypes() throws IOException {
        if (snippetTypes == null) {
            Path folder = root.resolve(SnippetFolder.PREFIX);
            if (!Files.isDirectory(folder)) {
                snippetTypes = List.of();
            } else {
                try (Stream<Path> types = Files.list(folder)) {
                    snippetTypes = types.filter(Files::isDirectory).map(type -> type.getFileName().toString()).sorted().toList();
                }
            }
        }
        return snippetTypes;
    }

    /** Text that cannot be read with certainty counts as a command. */
    static boolean blockEntityRuns(JsonElement properties) {
        if (properties instanceof JsonObject object && object.has(SNBT)) {
            if (!(object.get(SNBT) instanceof JsonPrimitive text && text.isString())) {
                return true;
            }
            try {
                if (tagRuns(SnbtText.read(text.getAsString()))) {
                    return true;
                }
            } catch (IOException unreadable) {
                return true;
            }
        }
        return tagRuns(properties);
    }

    static boolean tagRuns(JsonElement tag) {
        if (tag instanceof JsonObject compound) {
            return compound.entrySet().stream().anyMatch(field -> CLICK.matcher(field.getKey()).find() || tagRuns(field.getValue())
                    || field.getKey().equalsIgnoreCase(COMMAND) && !field.getValue().equals(new JsonPrimitive("")));
        }
        if (tag instanceof JsonArray list) {
            return list.asList().stream().anyMatch(EditorCommandFiles::tagRuns);
        }
        return tag.isJsonPrimitive() && CLICK.matcher(JSON_ESCAPE.matcher(tag.getAsString())
                .replaceAll(letter -> Matcher.quoteReplacement(String.valueOf((char) Integer.parseInt(letter.group(1), 16))))).find();
    }
}
