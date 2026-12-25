package art.arcane.iris.studio.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** The files of one mod or datapack that Iris Studio reads, as the running game sees them. Jars inside a jar are read the same way. */
final class ContentFiles implements AutoCloseable {
    private static final int MAX_DEPTH = 4;
    private static final int MAX_JARS = 256;
    private static final long MAX_TEXT = 8L << 20;
    private static final String MANIFEST = "META-INF/MANIFEST.MF";
    private static final String PACK = "pack.mcmeta";
    private static final String FABRIC = "fabric.mod.json";
    private static final List<String> TOMLS = List.of("META-INF/neoforge.mods.toml", "META-INF/mods.toml");
    private static final List<String> INNER = List.of("META-INF/jars", "META-INF/jarjar");
    private static final Pattern NAME = Pattern.compile("[a-z0-9_.-]+");
    private static final Pattern TEXTURE = Pattern.compile("[a-z0-9_./-]+");
    private static final Pattern FOLDER = Pattern.compile("[-_a-zA-Z0-9.]+");
    private static final Pattern CONTENT = Pattern.compile("data/[^/]+/(?:worldgen|dimension|dimension_type|lithostitched|(?:neo)?forge/biome_modifier)/.+"
            + "|assets/[^/]+/(?:blockstates|items|models/item)/.+");

    /** What each folder of a namespace is read for. */
    private static final Map<String, List<String>> DATA = Map.ofEntries(
            Map.entry("worldgen", List.of(".json")), Map.entry("tags", List.of(".json")),
            Map.entry("dimension", List.of(".json")), Map.entry("dimension_type", List.of(".json")),
            Map.entry("context_int_provider", List.of(".json")), Map.entry("context_float_provider", List.of(".json")),
            Map.entry("forge/biome_modifier", List.of(".json")), Map.entry("neoforge/biome_modifier", List.of(".json")),
            Map.entry("lithostitched", List.of(".json")),
            Map.entry("structure", List.of(".nbt")), Map.entry("structures", List.of(".nbt")));
    private static final Map<String, List<String>> ASSETS = Map.of(
            "blockstates", List.of(".json"), "models", List.of(".json"), "items", List.of(".json"),
            "textures/block", List.of(".png", ".png.mcmeta"), "textures/item", List.of(".png", ".png.mcmeta"));

    private final List<FileSystem> opened = new ArrayList<>();
    private final Map<String, Path> files = new TreeMap<>();
    private final Map<String, ContentFiles> inner = new TreeMap<>();

    private ContentFiles() {
    }

    /** @param format the data format of the running game, which decides which overlays of a pack count */
    static ContentFiles open(List<Path> roots, int format) throws IOException {
        return open(roots, format, 0, new int[]{MAX_JARS});
    }

    private static ContentFiles open(List<Path> roots, int format, int depth, int[] jars) throws IOException {
        ContentFiles found = new ContentFiles();
        try {
            for (Path root : roots) {
                found.read(found.enter(root), format, depth, jars);
            }
            return found;
        } catch (IOException | RuntimeException failure) {
            found.close();
            throw failure;
        }
    }

    private Path enter(Path root) throws IOException {
        if (Files.isDirectory(root)) {
            return root.toRealPath();
        }
        FileSystem archive = FileSystems.newFileSystem(root, Map.of("accessMode", "readOnly"));
        opened.add(archive);
        return archive.getRootDirectories().iterator().next();
    }

    private void read(Path root, int format, int depth, int[] jars) throws IOException {
        Map<String, Path> own = new TreeMap<>();
        collect(root, own);
        for (String overlay : overlays(json(root.resolve(PACK)), format)) {
            if (isFolder(root, root.resolve(overlay))) {
                data(root.resolve(overlay), own);
            }
        }
        for (Path model : own.entrySet().stream().filter(file -> file.getKey().startsWith("assets/") && file.getKey().contains("/models/"))
                .map(Map.Entry::getValue).toList()) {
            for (String texture : textures(json(model))) {
                keep(root, texture, own);
                keep(root, texture + ".mcmeta", own);
            }
        }
        JsonObject fabric = json(root.resolve(FABRIC));
        keep(root, FABRIC, own);
        keep(root, PACK, own);
        for (String toml : TOMLS) {
            keep(root, toml, own);
            if (own.containsKey(toml) && text(root.resolve(toml)).contains("${")) {
                keep(root, MANIFEST, own);
            }
        }
        own.forEach(files::putIfAbsent);
        if (depth >= MAX_DEPTH) {
            return;
        }
        for (String jar : jars(root, fabric)) {
            if (inner.containsKey(jar) || jars[0]-- <= 0) {
                continue;
            }
            try {
                ContentFiles nested = open(List.of(root.resolve(jar)), format, depth + 1, jars);
                if (nested.namespaces().isEmpty()) {
                    nested.close();
                } else {
                    inner.put(jar, nested);
                }
            } catch (IOException | RuntimeException unreadable) {
                // The game loads a mod whose inner library it cannot use.
            }
        }
    }

    private static void collect(Path root, Map<String, Path> into) throws IOException {
        data(root, into);
        for (Path namespace : folders(root.resolve("assets"))) {
            String name = name(namespace);
            if (name.equals("minecraft")) {
                continue;
            }
            for (Map.Entry<String, List<String>> folder : ASSETS.entrySet()) {
                walk(root, namespace.resolve(folder.getKey()), folder.getValue(), into);
            }
            keep(root, "assets/" + name + "/lang/en_us.json", into);
        }
    }

    private static void data(Path root, Map<String, Path> into) throws IOException {
        for (Path namespace : folders(root.resolve("data"))) {
            for (Map.Entry<String, List<String>> folder : DATA.entrySet()) {
                walk(root, namespace.resolve(folder.getKey()), folder.getValue(), into);
            }
        }
    }

    private static String name(Path path) {
        return path.getFileName().toString().replace("/", "");
    }

    private static List<Path> folders(Path parent) throws IOException {
        if (!Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(parent)) {
            return children.filter(child -> NAME.matcher(name(child)).matches() && isFolder(parent, child)).sorted().toList();
        }
    }

    // Files.walkFileTree follows no links, so nothing outside of the root is read.
    private static void walk(Path root, Path folder, List<String> endings, Map<String, Path> into) throws IOException {
        if (!isFolder(root, folder)) {
            return;
        }
        Files.walkFileTree(folder, new SimpleFileVisitor<>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                if (attributes.isRegularFile() && endings.stream().anyMatch(name(file)::endsWith)) {
                    into.put(relative(root, file), file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace(file.getFileSystem().getSeparator(), "/");
    }

    private static void keep(Path root, String path, Map<String, Path> into) {
        Path file = root.resolve(path).normalize();
        if (isFile(root, file)) {
            into.putIfAbsent(relative(root, file), file);
        }
    }

    private static boolean isFile(Path root, Path file) {
        return isFolder(root, file.getParent()) && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS);
    }

    /** Whether {@code folder} is in {@code root} without a link on the way. */
    private static boolean isFolder(Path root, Path folder) {
        if (folder == null || !folder.startsWith(root)) {
            return false;
        }
        for (Path each = folder; !each.equals(root); each = each.getParent()) {
            if (!Files.isDirectory(each, LinkOption.NOFOLLOW_LINKS)) {
                return false;
            }
        }
        return true;
    }

    private static List<String> textures(JsonObject model) {
        List<String> found = new ArrayList<>();
        if (model != null && model.get("textures") instanceof JsonObject textures) {
            for (Map.Entry<String, JsonElement> texture : textures.entrySet()) {
                JsonElement value = texture.getValue() instanceof JsonObject sprite ? sprite.get("sprite") : texture.getValue();
                if (value == null || !value.isJsonPrimitive() || value.getAsString().startsWith("#")) {
                    continue;
                }
                String[] name = value.getAsString().split(":", -1);
                if (name.length == 2 && !name[0].equals("minecraft") && TEXTURE.matcher(name[1]).matches() && !name[1].contains("..")) {
                    found.add("assets/" + name[0] + "/textures/" + name[1] + ".png");
                }
            }
        }
        return found;
    }

    private static Set<String> jars(Path root, JsonObject fabric) throws IOException {
        Set<String> jars = new TreeSet<>();
        for (String folder : INNER) {
            if (isFolder(root, root.resolve(folder))) {
                try (Stream<Path> children = Files.list(root.resolve(folder))) {
                    children.filter(child -> name(child).endsWith(".jar") && isFile(root, child)).forEach(child -> jars.add(relative(root, child)));
                }
            }
        }
        if (fabric != null && fabric.get("jars") instanceof JsonArray named) {
            for (JsonElement each : named) {
                if (each instanceof JsonObject jar && jar.get("file") instanceof JsonElement file && file.isJsonPrimitive()
                        && file.getAsString().endsWith(".jar")) {
                    Path path = root.resolve(file.getAsString()).normalize();
                    if (isFile(root, path)) {
                        jars.add(relative(root, path));
                    }
                }
            }
        }
        return jars;
    }

    /** The overlay folders for {@code format}, the strongest one last. */
    private static List<String> overlays(JsonObject meta, int format) {
        List<String> found = new ArrayList<>();
        if (meta != null && meta.get("overlays") instanceof JsonObject overlays
                && overlays.get("entries") instanceof JsonArray entries) {
            for (JsonElement each : entries) {
                if (each instanceof JsonObject overlay && overlay.get("directory") instanceof JsonElement directory
                        && directory.isJsonPrimitive() && FOLDER.matcher(directory.getAsString()).matches()
                        && !directory.getAsString().matches("\\.+") && covers(overlay, format)) {
                    found.add(directory.getAsString());
                }
            }
        }
        return found;
    }

    private static boolean covers(JsonObject overlay, int format) {
        JsonElement formats = overlay.get("formats");
        JsonElement low = formats;
        JsonElement high = formats;
        if (formats instanceof JsonObject range) {
            low = range.get("min_inclusive");
            high = range.get("max_inclusive");
        } else if (formats != null && formats.isJsonArray() && formats.getAsJsonArray().size() == 2) {
            low = formats.getAsJsonArray().get(0);
            high = formats.getAsJsonArray().get(1);
        }
        Integer least = major(overlay.has("min_format") ? overlay.get("min_format") : low);
        Integer most = major(overlay.has("max_format") ? overlay.get("max_format") : high);
        return least != null && most != null && least <= format && format <= most;
    }

    private static Integer major(JsonElement format) {
        JsonElement number = format != null && format.isJsonArray() && !format.getAsJsonArray().isEmpty()
                ? format.getAsJsonArray().get(0) : format;
        return number != null && number.isJsonPrimitive() && number.getAsJsonPrimitive().isNumber() ? Integer.valueOf(number.getAsInt()) : null;
    }

    private static String text(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > MAX_TEXT) {
            return "";
        }
        return Files.readString(file, StandardCharsets.ISO_8859_1);
    }

    private static JsonObject json(Path file) throws IOException {
        try {
            return JsonParser.parseString(text(file)) instanceof JsonObject json ? json : null;
        } catch (JsonParseException unreadable) {
            return null;
        }
    }

    /** The namespaces with blocks, items or land. {@code minecraft} is only told when it is the only one. */
    Set<String> namespaces() {
        Set<String> found = new TreeSet<>();
        for (String path : files.keySet()) {
            if (CONTENT.matcher(path).matches()) {
                found.add(path.split("/", 3)[1]);
            }
        }
        inner.values().forEach(jar -> found.addAll(jar.namespaces()));
        if (found.size() > 1) {
            found.remove("minecraft");
        }
        return found;
    }

    /** The bytes of all files that are kept. */
    long size() throws IOException {
        long size = 0;
        for (Path file : files.values()) {
            size += Files.size(file);
        }
        return size;
    }

    byte[] archive() throws IOException {
        try (LinkArchive zip = new LinkArchive()) {
            for (Map.Entry<String, Path> file : files.entrySet()) {
                if (file.getKey().equals(MANIFEST)) {
                    zip.put(MANIFEST, head(file.getValue()));
                    continue;
                }
                if (file.getKey().equals(PACK)) {
                    zip.put(PACK, meta(json(file.getValue())));
                    continue;
                }
                try (InputStream in = stream(file.getValue())) {
                    zip.put(file.getKey(), in, Files.size(file.getValue()));
                }
            }
            for (Map.Entry<String, ContentFiles> jar : inner.entrySet()) {
                zip.put(jar.getKey(), jar.getValue().archive());
            }
            return zip.finish();
        }
    }

    // The file system of a ZIP does not take the option and has no links.
    private static InputStream stream(Path file) throws IOException {
        return file.getFileSystem() == FileSystems.getDefault()
                ? Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS) : Files.newInputStream(file);
    }

    /** The overlays are applied already. The filter still switches off files of the packs below. */
    private static byte[] meta(JsonObject pack) {
        JsonObject kept = new JsonObject();
        for (String part : List.of("pack", "filter")) {
            if (pack != null && pack.has(part)) {
                kept.add(part, pack.get(part));
            }
        }
        return kept.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** The rest of a manifest lists the digest of every class. */
    private static byte[] head(Path manifest) throws IOException {
        return text(manifest).split("\r?\n\r?\n", 2)[0].concat("\n").getBytes(StandardCharsets.ISO_8859_1);
    }

    @Override public void close() throws IOException {
        for (ContentFiles jar : inner.values()) {
            jar.close();
        }
        for (FileSystem archive : opened) {
            archive.close();
        }
    }
}
