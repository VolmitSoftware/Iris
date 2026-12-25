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
package art.arcane.iris.probe;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.volmlib.util.json.JSONException;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What the files of a pack mean for a dimension. Two packs with the same {@link #blocks} generate the same blocks, and
 * two with the same {@link #water} plan the same rivers and ponds, which follow the land and not what lies on it.
 */
final class StudioPack {
    /** Iris only reads a file in here by its key. It counts when the dimension leads to a file that names the key. */
    static final Set<String> KEYED_FOLDERS = Set.of("biomes", "caves", "dimensions", "doors", "expressions", "generators",
            "image-maps", "images", "objects", "procedural", "regions", "structures");
    /** What happens in a world after its blocks are there. */
    static final Set<String> PLAY_FOLDERS = Set.of("entities", "loot", "markers", "spawners");
    static final Set<String> PLAY_SETTINGS = Set.of("blockDrops", "color", "effects", "entitySpawners", "loot");
    /** What Iris places on finished land. */
    static final Set<String> LAID_FOLDERS = Set.of("objects", "procedural");
    static final Set<String> LAID_SETTINGS = Set.of("decorators", "deposits", "layers", "objects", "ores", "proceduralObjects");
    /** Folders of files with a name, a color or play settings, and what Iris reads them into. */
    static final Map<String, Class<? extends IrisRegistrant>> DESCRIBED_FOLDERS = Map.of(
            "biomes", IrisBiome.class, "dimensions", IrisDimension.class, "regions", IrisRegion.class);
    private static final String DIMENSIONS = "dimensions";
    private static final String REGIONS = "regions";
    private static final String NAME = "name";
    private static final String LANDMARKS = "landmarks";
    /** The key of a reference that a file leaves out. */
    private static final String DEFAULT = "default";
    private static final char VARIANT = '#';

    private final SortedMap<String, Resource> files;

    StudioPack(SortedMap<String, Resource> files) {
        this.files = files;
    }

    /** All that shapes the blocks of a dimension, and of the resources in {@code asked} beside it. */
    String blocks(String dimension, Set<String> asked) {
        MessageDigest digest = sha256();
        for (String name : shaping(dimension, asked)) {
            digest.update(files.get(name).blocks());
        }
        for (String block : new TreeSet<>(modded())) {
            digest.update((block + "\n").getBytes(StandardCharsets.UTF_8));
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** The files that {@link #blocks} covers, in lower case. */
    Set<String> used(String dimension, Set<String> asked) {
        return shaping(dimension, asked).stream().map(name -> name.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
    }

    /** All that its check reads. */
    String content() {
        MessageDigest digest = sha256();
        files.values().forEach(file -> digest.update(file.content()));
        return HexFormat.of().formatHex(digest.digest());
    }

    /** All that shapes the water of a dimension. */
    String water(String dimension) {
        // Landmarks move land to where their objects fit.
        boolean landmarks = files.entrySet().stream()
                .anyMatch(file -> folder(file.getKey()).equals(DIMENSIONS) && file.getValue().words().contains(LANDMARKS));
        MessageDigest digest = sha256();
        for (String name : shaping(dimension, Set.of())) {
            if (landmarks || !LAID_FOLDERS.contains(folder(name))) {
                digest.update(files.get(name).land());
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** The blocks of mods that the pack names. */
    Set<String> modded() {
        Set<String> names = new HashSet<>();
        files.values().forEach(file -> names.addAll(file.modded()));
        return names;
    }

    /** The files a dimension leads to, and all that Iris could read without their key. */
    private Collection<String> shaping(String dimension, Set<String> asked) {
        Map<String, List<String>> keyed = new HashMap<>();
        Deque<String> pending = new ArrayDeque<>();
        Set<String> reached = new TreeSet<>();
        for (String name : files.keySet()) {
            String folder = folder(name);
            if (KEYED_FOLDERS.contains(folder)) {
                keys(folder, name).forEach(key -> keyed.computeIfAbsent(key, ignored -> new ArrayList<>()).add(name));
            } else if (!PLAY_FOLDERS.contains(folder)) {
                reached.add(name);
                pending.add(name);
            }
        }
        Set<String> roots = new HashSet<>(asked);
        roots.addAll(List.of(DIMENSIONS + "/" + dimension, DEFAULT));
        for (String root : roots) {
            follow(keyed.remove(key(root)), reached, pending);
        }
        while (!pending.isEmpty()) {
            for (String word : files.get(pending.remove()).words()) {
                follow(keyed.remove(word), reached, pending);
            }
        }
        return reached;
    }

    private static void follow(List<String> named, Set<String> reached, Deque<String> pending) {
        if (named == null) {
            return;
        }
        for (String name : named) {
            if (reached.add(name)) {
                pending.add(name);
            }
        }
    }

    /** What a file can be called. A key without an exact match also finds {@code key.anything.json}. */
    private static Set<String> keys(String folder, String name) {
        String path = key(name.substring(folder.length() + 1));
        int file = path.lastIndexOf('/') + 1;
        int last = path.lastIndexOf('.');
        int first = path.indexOf('.', file);
        String exact = last < file ? path : path.substring(0, last);
        String prefix = first < 0 ? path : path.substring(0, first);
        return new HashSet<>(List.of(exact, prefix, folder + "/" + exact, folder + "/" + prefix));
    }

    /** Some file systems find a file whatever the case of its key. */
    private static String key(String text) {
        int variant = text.indexOf(VARIANT);
        return (variant < 0 ? text : text.substring(0, variant)).toLowerCase(Locale.ROOT);
    }

    private static String folder(String name) {
        int end = name.indexOf('/');
        return end < 0 ? "" : name.substring(0, end);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    /**
     * One file.
     *
     * @param content the whole file, as a digest
     * @param land what shapes the land, as a digest
     * @param blocks what shapes the blocks, as a digest
     * @param words every text in it that can be the key of another file
     * @param modded the blocks of mods it names
     */
    record Resource(byte[] content, byte[] land, byte[] blocks, Set<String> words, Set<String> modded) {
        /** @param name the path in the pack, with slashes */
        static Resource read(String name, byte[] content) {
            boolean json = name.endsWith(".json");
            byte[] blocks = content;
            byte[] land = content;
            Class<? extends IrisRegistrant> type = json ? DESCRIBED_FOLDERS.get(folder(name)) : null;
            if (type != null && read(content) instanceof JsonObject settings) {
                PLAY_SETTINGS.forEach(setting -> forget(settings, setting, type));
                JsonElement title = settings.get(NAME);
                forget(settings, NAME, type);
                // Iris seeds the shores of a region with the length of its name.
                if (folder(name).equals(REGIONS) && title != null && title.isJsonPrimitive()) {
                    settings.addProperty(NAME, title.getAsString().length());
                }
                blocks = settings.toString().getBytes(StandardCharsets.UTF_8);
                if (!folder(name).equals(DIMENSIONS)) {
                    LAID_SETTINGS.forEach(settings::remove);
                }
                land = settings.toString().getBytes(StandardCharsets.UTF_8);
            }
            byte[] whole = digest(name, content);
            byte[] shown = blocks == content ? whole : digest(name, blocks);
            return new Resource(whole, land == blocks ? shown : digest(name, land), shown, json ? words(blocks) : Set.of(),
                    json || name.endsWith(".iob") ? StudioBlocks.namesIn(content) : Set.of());
        }

        // Iris leaves out a file with a value that it cannot read, so such a value shapes the land.
        private static void forget(JsonObject settings, String setting, Class<?> type) {
            JsonElement value = settings.get(setting);
            if (value != null && Stream.of(type.getDeclaredFields()).filter(field -> field.getName().equals(setting))
                    .allMatch(field -> IrisData.canRead(field.getGenericType(), value))) {
                settings.remove(setting);
            }
        }

        /** Reads a file the way Iris does, which refuses more than the parser that comes after. */
        private static JsonElement read(byte[] content) {
            try {
                return parse(new JSONObject(new String(content, StandardCharsets.UTF_8)).toString(0));
            } catch (JSONException unreadable) {
                // Iris names the mistake itself.
                return null;
            }
        }

        private static JsonElement parse(String text) {
            try {
                return JsonParser.parseString(text);
            } catch (JsonParseException unreadable) {
                return null;
            }
        }

        private static byte[] digest(String name, byte[] content) {
            MessageDigest digest = sha256();
            digest.update(content);
            return digest.digest(name.getBytes(StandardCharsets.UTF_8));
        }

        // Bytes instead of a parser: this runs over the whole pack.
        private static Set<String> words(byte[] json) {
            Set<String> words = new HashSet<>();
            for (int i = 0; i < json.length; i++) {
                if (json[i] != '"') {
                    continue;
                }
                int start = ++i;
                boolean escaped = false;
                while (i < json.length && json[i] != '"') {
                    escaped |= json[i] == '\\';
                    i += json[i] == '\\' ? 2 : 1;
                }
                int end = Math.min(i, json.length);
                String word = new String(json, start, end - start, StandardCharsets.UTF_8);
                if (escaped && parse("\"" + word + "\"") instanceof JsonElement text && text.isJsonPrimitive()) {
                    word = text.getAsString();
                }
                words.add(key(word).intern());
            }
            return words;
        }
    }
}
