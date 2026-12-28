package art.arcane.iris.studio.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;

/** The hash and size of every file of a pack, by path. The revision is the hash of that list. */
record PackManifest(String pack, NavigableMap<String, Entry> files, String revision) {
    static final int PAGE_FILES = 4_000;
    static final int PAGE_BYTES = 512 << 10;
    static final int FRAME_BYTES = 48 << 10;

    record Entry(String sha256, long bytes) {
        private JsonArray json() {
            JsonArray json = new JsonArray(2);
            json.add(sha256);
            json.add(bytes);
            return json;
        }
    }

    static PackManifest of(String pack, NavigableMap<String, Entry> files) {
        MessageDigest digest = EditorSnapshot.sha256();
        files.forEach((path, entry) -> digest.update((path + "\n" + entry.sha256() + "\n").getBytes(StandardCharsets.UTF_8)));
        return new PackManifest(pack, files, HexFormat.of().formatHex(digest.digest()));
    }

    /** This pack with some files written and, where the entry is empty, deleted. */
    PackManifest with(Map<String, Optional<Entry>> changes) {
        NavigableMap<String, Entry> next = new TreeMap<>(files);
        changes.forEach((path, entry) -> entry.ifPresentOrElse(written -> next.put(path, written), () -> next.remove(path)));
        return of(pack, next);
    }

    /** The files behind {@code after}, all from the start when it is empty, up to the limits of a page. */
    JsonObject page(String after) {
        JsonArray entries = new JsonArray();
        int left = PAGE_BYTES;
        String next = null;
        for (Map.Entry<String, Entry> file : files.tailMap(after, false).entrySet()) {
            JsonArray entry = new JsonArray(3);
            entry.add(file.getKey());
            entry.addAll(file.getValue().json());
            left -= size(entry);
            if (left < 0 || entries.size() == PAGE_FILES) {
                next = entries.get(entries.size() - 1).getAsJsonArray().get(0).getAsString();
                break;
            }
            entries.add(entry);
        }
        JsonObject page = new JsonObject();
        page.addProperty("pack", pack);
        page.addProperty("revision", revision);
        page.add("files", entries);
        if (next != null) {
            page.addProperty("next", next);
        }
        return page;
    }

    /** The event that leads from {@code before}, or to a first state when that is null. A long list of files is left out. */
    JsonObject frame(PackManifest before) {
        JsonObject frame = new JsonObject();
        frame.addProperty("type", "pack");
        frame.addProperty("pack", pack);
        if (before != null) {
            frame.addProperty("from", before.revision);
        }
        frame.addProperty("revision", revision);
        if (before != null) {
            JsonObject changed = new JsonObject();
            files.forEach((path, entry) -> {
                if (!entry.equals(before.files.get(path))) {
                    changed.add(path, entry.json());
                }
            });
            before.files.keySet().stream().filter(path -> !files.containsKey(path)).forEach(path -> changed.add(path, JsonNull.INSTANCE));
            if (size(changed) <= FRAME_BYTES) {
                frame.add("files", changed);
            }
        }
        return frame;
    }

    private static int size(Object json) {
        return json.toString().getBytes(StandardCharsets.UTF_8).length + 1;
    }
}
