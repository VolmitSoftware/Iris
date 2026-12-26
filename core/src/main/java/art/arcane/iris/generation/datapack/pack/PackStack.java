package art.arcane.iris.generation.datapack.pack;

import art.arcane.iris.generation.datapack.upgrade.FormatSteps;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Packs on top of each other, the lowest first. The lowest is vanilla, and its format tells which game the files belong to.
 * Used while a dimension is loaded, by one thread.
 */
public final class PackStack implements DataFiles {
    private static final String ROOT = "data/";
    private static final String SUFFIX = ".json";

    private final List<PackFiles> packs;
    private final Map<String, DataFile> found = new HashMap<>();
    private final Map<String, Set<String>> tags = new HashMap<>();
    private final Set<String> notes = new TreeSet<>();

    public PackStack(List<PackFiles> lowestFirst) {
        packs = List.copyOf(lowestFirst);
    }

    /**
     * What files of an older format say and the current format cannot, a sentence each that begins with the file. Complete
     * once the dimension is loaded.
     */
    public List<String> notes() {
        return List.copyOf(notes);
    }

    @Override
    public DataFile find(String registry, String id) {
        String key = registry + ' ' + id;
        if (found.containsKey(key)) {
            return found.get(key);
        }
        DataFile file = search(registry, id);
        found.put(key, file);
        return file;
    }

    private DataFile search(String registry, String id) {
        // A cell size that an old file leaves to its noise settings travels behind the id.
        int context = id.indexOf('#');
        String name = DataFiles.fullId(context < 0 ? id : id.substring(0, context));
        int colon = name.indexOf(':');
        String namespace = name.substring(0, colon);
        for (int i = packs.size() - 1; i >= 0; i--) {
            PackFiles pack = packs.get(i);
            String path = FormatSteps.folder(pack.format(), registry) + '/' + name.substring(colon + 1) + SUFFIX;
            byte[] bytes = pack.files().get(ROOT + namespace + '/' + path);
            if (bytes != null) {
                String origin = pack.name() + '/' + ROOT + namespace + '/' + path;
                String upgraded = context < 0 ? name : name + id.substring(context);
                return new DataFile(name, origin, read(pack.format(), registry, upgraded, origin, bytes));
            }
            if (pack.filter().hides(namespace, path)) {
                return null;
            }
        }
        Json added = packs.isEmpty() ? null : FormatSteps.added(packs.getFirst().format(), registry, name);
        return added == null ? null : new DataFile(name, name, added);
    }

    private Json read(PackFormat format, String registry, String id, String origin, byte[] bytes) {
        try {
            return FormatSteps.upgrade(format, registry, id, Json.parse(new String(bytes, StandardCharsets.UTF_8)),
                    note -> notes.add(origin + ": " + note));
        } catch (IllegalArgumentException error) {
            throw new DatapackException(origin + ": " + error.getMessage(), error);
        }
    }

    @Override
    public Set<String> ids(String registry) {
        Set<String> ids = new TreeSet<>();
        for (PackFiles pack : packs) {
            String folder = '/' + FormatSteps.folder(pack.format(), registry) + '/';
            String current = registry + '/';
            ids.removeIf(id -> pack.filter().hides(namespace(id), current + id.substring(id.indexOf(':') + 1) + SUFFIX));
            for (String path : pack.files().keySet()) {
                int end = path.indexOf('/', ROOT.length());
                if (path.startsWith(ROOT) && end > 0 && path.startsWith(folder, end) && path.endsWith(SUFFIX)) {
                    ids.add(path.substring(ROOT.length(), end) + ':'
                            + path.substring(end + folder.length(), path.length() - SUFFIX.length()));
                }
            }
        }
        return ids;
    }

    private static String namespace(String id) {
        return id.substring(0, id.indexOf(':'));
    }

    @Override
    public Set<String> tag(String registry, String id) {
        String name = DataFiles.fullId(id);
        Set<String> known = tags.get(registry + ' ' + name);
        if (known == null) {
            if (packs.stream().noneMatch(pack -> pack.files().containsKey(ROOT + namespace(name) + '/' + tagPath(pack, registry, name)))) {
                throw new DatapackException("No pack has the tag " + name + " of " + registry);
            }
            known = new LinkedHashSet<>();
            collect(registry, name, known, new HashSet<>(), new HashSet<>());
            known = Collections.unmodifiableSet(known);
            tags.put(registry + ' ' + name, known);
        }
        return known;
    }

    @Override
    public boolean isTagged(String registry, String tag, String entry) {
        Boolean older = packs.isEmpty() ? null : FormatSteps.tagged(packs.getFirst().format(), this, registry, DataFiles.fullId(tag), entry);
        return older == null ? DataFiles.super.isTagged(registry, tag, entry) : older;
    }

    private void collect(String registry, String id, Set<String> into, Set<String> open, Set<String> done) {
        if (!open.add(id)) {
            throw new DatapackException("The tag " + id + " of " + registry + " contains itself");
        }
        if (!done.add(id)) {
            open.remove(id);
            return;
        }
        List<Json> values = new ArrayList<>();
        String namespace = namespace(id);
        for (PackFiles pack : packs) {
            String path = tagPath(pack, registry, id);
            if (pack.filter().hides(namespace, path)) {
                values.clear();
            }
            byte[] bytes = pack.files().get(ROOT + namespace + '/' + path);
            if (bytes != null) {
                Json tag = parseTag(pack.name() + '/' + ROOT + namespace + '/' + path, bytes);
                if (tag.has("replace") && tag.get("replace").asBoolean()) {
                    values.clear();
                }
                values.addAll(tag.get("values").elements());
            }
        }
        for (Json value : values) {
            String entry = value.isObject() ? value.get("id").asString() : value.asString();
            if (entry.startsWith("#")) {
                collect(registry, DataFiles.fullId(entry.substring(1)), into, open, done);
            } else {
                into.add(DataFiles.fullId(entry));
            }
        }
        open.remove(id);
    }

    private static String tagPath(PackFiles pack, String registry, String id) {
        return "tags/" + FormatSteps.folder(pack.format(), registry) + '/' + id.substring(id.indexOf(':') + 1) + SUFFIX;
    }

    private static Json parseTag(String origin, byte[] bytes) {
        try {
            Json tag = Json.parse(new String(bytes, StandardCharsets.UTF_8));
            if (tag.get("values") == null || !tag.get("values").isArray()) {
                throw new IllegalArgumentException("the list values is missing");
            }
            return tag;
        } catch (IllegalArgumentException error) {
            throw new DatapackException(origin + ": " + error.getMessage(), error);
        }
    }
}
