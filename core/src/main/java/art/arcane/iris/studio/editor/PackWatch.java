package art.arcane.iris.studio.editor;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/** Finds out what changed in the packs that open streams name. Nothing is read while no stream names a pack. */
final class PackWatch {
    private static final class Watched {
        private int streams;
        private PackManifest seen;
    }

    private final PackReader reader;
    private final Consumer<JsonObject> publish;
    private final Map<String, Watched> packs = new HashMap<>();
    /** Keeps events in the order of the states they lead to. A stream's end takes the other lock only. */
    private final Object order = new Object();

    PackWatch(PackReader reader, Consumer<JsonObject> publish) {
        this.reader = reader;
        this.publish = publish;
    }

    /** Counts a stream that names the pack. Returns the revision it can start from, once the pack was read. */
    Optional<String> enter(String pack) {
        synchronized (packs) {
            Watched watched = packs.computeIfAbsent(pack, key -> new Watched());
            watched.streams++;
            return Optional.ofNullable(watched.seen).map(PackManifest::revision);
        }
    }

    void leave(String pack) {
        synchronized (packs) {
            Watched watched = packs.get(pack);
            if (watched != null && --watched.streams == 0) {
                packs.remove(pack);
            }
        }
    }

    /** Compares every named pack with what was seen last. */
    void look(Path workspace) throws IOException {
        Set<String> named;
        synchronized (packs) {
            named = Set.copyOf(packs.keySet());
        }
        IOException failed = null;
        for (String name : named) {
            try {
                Optional<EditorSnapshot> pack = EditorSnapshot.find(workspace, name);
                if (pack.isPresent()) {
                    synchronized (order) {
                        seen(reader.read(pack.get(), EditorWork.Progress.NONE));
                    }
                }
            } catch (IOException failure) {
                failed = failure;
            }
        }
        if (failed != null) {
            throw failed;
        }
    }

    /** An apply wrote the pack, which nobody has to find out by looking. */
    void written(PackManifest pack) {
        synchronized (order) {
            seen(pack);
        }
    }

    private void seen(PackManifest now) {
        JsonObject frame;
        synchronized (packs) {
            Watched watched = packs.get(now.pack());
            if (watched == null || now.equals(watched.seen)) {
                return;
            }
            frame = now.frame(watched.seen);
            watched.seen = now;
        }
        publish.accept(frame);
    }
}
