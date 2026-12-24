package art.arcane.iris.pack;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.SnippetFolder;
import art.arcane.iris.pack.schema.SchemaOptions;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.value.WeightedReference;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CancellationException;

/** A read-only index of the authored files. Never load objects or expand snippets while looking for their users. */
public final class PackReferences {
    public record Link(String source, String field, String target) {}

    private final Map<Class<?>, String> folders = new HashMap<>();
    private final Map<String, Class<?>> types = new HashMap<>();
    private final Map<Class<?>, Map<String, Field>> fields = new HashMap<>();
    private final Map<String, List<Link>> outgoing = new TreeMap<>();
    private final Map<String, List<Link>> incoming = new HashMap<>();
    private final Map<String, List<Link>> optional = new HashMap<>();
    private final Map<String, String> problems = new TreeMap<>();

    public static PackReferences scan(IrisData data) throws IOException {
        Map<Class<?>, String> folders = new HashMap<>();
        data.getLoaders().forEach((type, loader) -> folders.put(type, loader.getFolderName()));
        for (Class<?> type : data.resolveSnippets()) {
            folders.putIfAbsent(type, new SnippetFolder(type.getAnnotation(Snippet.class).value()).path());
        }
        return new PackReferences(data.getDataFolder().toPath(), folders);
    }

    PackReferences(Path root, Map<Class<?>, String> registrations) throws IOException {
        folders.putAll(registrations);
        folders.forEach((type, folder) -> types.put(folder, type));
        Set<String> roots = new TreeSet<>(types.keySet());
        roots.removeIf(path -> path.startsWith("snippet/"));
        roots.add("snippet");
        for (String folder : roots) {
            Path directory = root.resolve(folder);
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) continue;
            try (var walk = Files.walk(directory)) {
                for (Path file : walk.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).sorted().toList()) {
                    if (Thread.interrupted()) throw new CancellationException();
                    String relative = root.relativize(file).toString().replace(File.separatorChar, '/');
                    if (relative.contains("/.") || !relative.matches(".*\\.(json|iob|png|mat)$")) continue;
                    String key = relative.substring(0, relative.lastIndexOf('.'));
                    outgoing.putIfAbsent(key, new ArrayList<>());
                    if (!relative.endsWith(".json")) continue;
                    String kind = folder.equals("snippet") ? "snippet/" + relative.split("/", 3)[1] : folder;
                    try {
                        var json = JsonParser.parseString(PackValidationIo.parseValue(file.toFile()).toString());
                        visit(key, "", json, types.get(kind), null);
                    } catch (IOException | RuntimeException invalid) {
                        problems.put(key, "Unable to read " + relative + " · " + invalid.getMessage());
                    }
                }
            }
        }
        // These settings also take values that are not files, so only an existing file makes a link.
        optional.forEach((key, links) -> links.stream().filter(link -> outgoing.containsKey(link.target))
                .forEach(outgoing.get(key)::add));
        outgoing.forEach((key, links) -> {
            for (Link link : links) {
                incoming.computeIfAbsent(link.target, ignored -> new ArrayList<>()).add(link);
                if (!outgoing.containsKey(link.target)) problems.putIfAbsent(key, "Missing " + link.target);
            }
        });
    }

    private Map<String, Field> members(Class<?> type) {
        if (type == null || !type.getPackageName().startsWith("art.arcane.iris")) return Map.of();
        return fields.computeIfAbsent(type, k -> {
            var result = new LinkedHashMap<String, Field>();
            for (Class<?> c = k; c != null; c = c.getSuperclass()) {
                for (Field field : c.getDeclaredFields()) {
                    if (!Modifier.isStatic(field.getModifiers()) && !Modifier.isTransient(field.getModifiers())) {
                        result.putIfAbsent(field.getName(), field);
                    }
                }
            }
            return result;
        });
    }

    private void visit(String source, String path, JsonElement value, Class<?> type, Field field) {
        if (value.isJsonArray()) {
            int i = 0;
            for (var entry : value.getAsJsonArray()) visit(source, path + "[" + i++ + "]", entry, type, field);
        } else if (value.isJsonObject()) {
            var members = members(type);
            for (var entry : value.getAsJsonObject().entrySet()) {
                Field child = members.get(entry.getKey());
                ArrayType list = child == null ? null : child.getAnnotation(ArrayType.class);
                Class<?> nested = list != null ? list.type() : child == null ? null : child.getType();
                visit(source, path.isEmpty() ? entry.getKey() : path + "." + entry.getKey(), entry.getValue(), nested, child);
            }
        } else if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
            String key = value.getAsString();
            if (key.isBlank()) return;
            if (key.startsWith(SnippetFolder.PREFIX)) {
                var snippet = type == null ? null : type.getAnnotation(Snippet.class);
                String target = snippet == null ? key : new SnippetFolder(snippet.value()).keyOf(key);
                outgoing.get(source).add(new Link(source, path, target));
                return;
            }
            if (type != null && WeightedReference.class.isAssignableFrom(type)) {
                field = members(type).values().stream().filter(f -> f.isAnnotationPresent(RegistryListResource.class))
                        .findFirst().orElse(field);
            }
            var ref = field == null ? null : field.getAnnotation(RegistryListResource.class);
            if (ref == null) return;
            boolean required = SchemaOptions.namesOneResourceType(field);
            for (var resource : ref.value()) {
                String folder = folders.get(resource);
                if (folder == null) continue;
                String target = folder.equals("objects") && key.startsWith("procedural/") ? key : folder + "/" + key;
                (required ? outgoing : optional).computeIfAbsent(source, ignored -> new ArrayList<>())
                        .add(new Link(source, path, target));
            }
        }
    }

    public Set<String> resources() { return Collections.unmodifiableSet(outgoing.keySet()); }
    public List<Link> uses(String key) { return List.copyOf(outgoing.getOrDefault(key, List.of())); }
    public List<Link> users(String key) { return List.copyOf(incoming.getOrDefault(key, List.of())); }
    public String problem(String key) { return problems.get(key); }

    /** Only report paths back to this particular file. Cycles can be intentional, e.g. a jigsaw pool. */
    public List<String> cycle(String key) {
        Map<String, String> previous = new HashMap<>();
        Queue<String> queue = new ArrayDeque<>();
        queue.add(key);
        while (!queue.isEmpty()) {
            String here = queue.remove();
            for (Link edge : outgoing.getOrDefault(here, List.of())) {
                if (edge.target.equals(key)) {
                    var route = new LinkedList<String>();
                    route.add(key);
                    for (String at = here; at != null; at = previous.get(at)) route.addFirst(at);
                    return route;
                }
                if (previous.putIfAbsent(edge.target, here) == null) queue.add(edge.target);
            }
        }
        return List.of();
    }
}
