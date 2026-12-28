package art.arcane.iris.studio.editor;

import art.arcane.volmlib.util.editor.EditorRefusal;
import art.arcane.volmlib.util.editor.EditorTokens;
import art.arcane.volmlib.util.editor.service.EditorContext;
import art.arcane.volmlib.util.editor.service.EditorError;
import art.arcane.volmlib.util.editor.service.EditorReplies;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** The change sets pairings sent: one at a time for each pack. Each answers how far it is, and for an hour how it ended. */
final class EditorChanges {
    static final Duration KEEP = Duration.ofHours(1);
    static final int LIMIT = 64;
    private static final Duration CLOSING = Duration.ofSeconds(15);
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{16,64}");
    private static final Pattern PATH = Pattern.compile("[a-z0-9_-]+/(?:[a-z0-9_-]+/)*[a-z0-9_-]+[.](?:json|iob|png)");

    enum State {
        WAITING, CHECKING, WRITING, RELOADING, DONE, REFUSED
    }

    private static final class Job {
        private final String id;
        private final EditorTokens.Token<IrisEditorScope> token;
        private final EditorApply.Change change;
        private State state = State.WAITING;
        private EditorApply.Applied applied;
        private JsonElement error;
        private Instant finished;

        private Job(String id, EditorTokens.Token<IrisEditorScope> token, EditorApply.Change change) {
            this.id = id;
            this.token = token;
            this.change = change;
        }
    }

    private final EditorContext<IrisEditorScope> context;
    private final EditorUploads uploads;
    private final OpenStudios studios;
    private final Consumer<PackManifest> written;
    private final Map<String, Job> jobs = new LinkedHashMap<>();
    /** The jobs of each pack whose thread runs, the running one first. */
    private final Map<String, Deque<Job>> packs = new HashMap<>();
    private boolean closed;

    /** {@code written} hears what a pack holds after each change. */
    EditorChanges(EditorContext<IrisEditorScope> context, EditorUploads uploads, OpenStudios studios, Consumer<PackManifest> written) {
        this.context = context;
        this.uploads = uploads;
        this.studios = studios;
        this.written = written;
    }

    /** Takes {@code {"change","revision","files"}} and answers its state. The same change again is not applied twice. */
    synchronized JsonObject submit(EditorTokens.Token<IrisEditorScope> token, EditorSnapshot pack, JsonObject body) throws EditorError, IOException {
        EditorReplies.fields(body, Set.of("change", "revision", "files"));
        String id = EditorReplies.string(body, "change", ID);
        Job known = jobs.get(id);
        if (known != null) {
            if (!known.change.pack().key().equals(pack.key())) {
                throw invalid("This change belongs to another pack.");
            }
            return json(known);
        }
        Job job = new Job(id, token, new EditorApply.Change(pack, EditorReplies.string(body, "revision", EditorUploads.HASH), files(pack, body.get("files"))));
        if (closed || jobs.size() >= LIMIT && !dropOldest()) {
            throw new EditorError(EditorError.Code.BUSY, "Too many changes are waiting.", 5000, null);
        }
        jobs.put(id, job);
        Deque<Job> queue = packs.get(pack.key());
        if (queue == null) {
            packs.put(pack.key(), new ArrayDeque<>(List.of(job)));
            Thread.ofVirtual().name("Iris-editor-apply").start(() -> run(pack.key()));
        } else {
            queue.addLast(job);
        }
        return json(job);
    }

    /** How far a change is, for every pairing that reaches its pack. */
    synchronized JsonObject state(EditorTokens.Token<IrisEditorScope> token, String id) throws EditorError {
        Job job = jobs.get(id);
        if (job == null) {
            throw new EditorError(EditorError.Code.NOT_FOUND, "No change " + (id.length() > 64 ? id.substring(0, 64) : id) + ".");
        }
        reach(token, job.change.pack().key());
        return json(job);
    }

    static void reach(EditorTokens.Token<IrisEditorScope> token, String pack) throws EditorError {
        if (!token.reaches(pack)) {
            JsonObject extra = new JsonObject();
            extra.add("folders", EditorReplies.strings(token.folders()));
            throw new EditorError(EditorError.Code.FOLDER_DENIED, "This pairing does not reach " + pack + ".", -1, extra);
        }
    }

    private static Map<String, Optional<String>> files(EditorSnapshot pack, JsonElement asked) throws EditorError, IOException {
        if (!(asked instanceof JsonObject object) || object.isEmpty()) {
            throw invalid("files names no file.");
        }
        Map<String, Optional<String>> files = new TreeMap<>();
        for (Map.Entry<String, JsonElement> file : object.entrySet()) {
            String path = file.getKey();
            boolean dimension = path.startsWith("dimensions/");
            if (path.length() > 512 || !named(pack, path)
                    || dimension && (!path.equals(pack.dimension()) || file.getValue().isJsonNull())) {
                throw invalid("This file cannot be written: " + (path.length() > 512 ? path.substring(0, 512) : path));
            }
            if (file.getValue().isJsonNull()) {
                files.put(path, Optional.empty());
            } else {
                files.put(path, Optional.of(EditorReplies.string(object, path, EditorUploads.HASH)));
            }
        }
        return files;
    }

    // A new file has a plain name. One the pack holds keeps the name it has.
    private static boolean named(EditorSnapshot pack, String path) throws IOException {
        return PATH.matcher(path).matches() ? pack.include(pack.root().resolve(path)) : LinkArchive.isPath(path) && pack.file(path).isPresent();
    }

    private boolean dropOldest() {
        for (Iterator<Job> oldest = jobs.values().iterator(); oldest.hasNext(); ) {
            if (oldest.next().finished != null) {
                oldest.remove();
                return true;
            }
        }
        return false;
    }

    private void run(String pack) {
        while (true) {
            Job job;
            synchronized (this) {
                job = packs.get(pack).peekFirst();
            }
            if (job != null) {
                apply(job);
            }
            synchronized (this) {
                Deque<Job> queue = packs.get(pack);
                queue.pollFirst();
                notifyAll();
                if (queue.isEmpty()) {
                    packs.remove(pack);
                    return;
                }
            }
        }
    }

    private void apply(Job job) {
        try {
            running();
            String tokenId = job.token.id();
            EditorApply.Applied applied = EditorApply.apply(job.change, hash -> uploads.find(tokenId, hash), studios, authority(job), state -> state(job, state));
            finish(job, State.DONE, applied, null);
            tell(job, applied);
            written.accept(applied.pack());
            uploads.applied(tokenId, job.change.files().values().stream().flatMap(Optional::stream).toList());
        } catch (EditorError refused) {
            finish(job, State.REFUSED, null, EditorReplies.detail(refused));
        } catch (LinkArchive.TooLarge tooLarge) {
            finish(job, State.REFUSED, null, EditorReplies.detail(new EditorError(EditorError.Code.TOO_LARGE, tooLarge.getMessage())));
        } catch (IOException | RuntimeException | Error failure) {
            finish(job, State.REFUSED, null, context.internal(failure).body().orElseThrow().getAsJsonObject().get("error"));
        }
    }

    private synchronized void running() throws EditorError {
        if (closed) {
            throw new EditorError(EditorError.Code.BUSY, "The editor is closing.");
        }
    }

    private EditorApply.Authority authority(Job job) {
        return new EditorApply.Authority() {
            @Override
            public void check() throws EditorError {
                running();
                try {
                    context.tokens().stillValid(job.token.id());
                } catch (EditorRefusal ended) {
                    throw EditorError.of(ended);
                }
                if (!has(IrisEditorScope.APPLY)) {
                    throw EditorError.scopeMissing(IrisEditorScope.APPLY);
                }
            }

            @Override
            public boolean commands() {
                return has(IrisEditorScope.APPLY_COMMANDS);
            }

            // A scope can be taken from a token while the change waits.
            private boolean has(IrisEditorScope scope) {
                return context.tokens().find(job.token.id()).filter(token -> token.has(scope)).isPresent();
            }
        };
    }

    private void tell(Job job, EditorApply.Applied applied) {
        int files = job.change.files().size();
        String line = context.notices().who(job.token.admin()) + "'s editor applied " + files + (files == 1 ? " file" : " files") + " to " + applied.pack().pack() + " (backup " + applied.backup() + ")";
        context.host().log(line);
        context.host().notice(job.token.admin(), line);
    }

    private synchronized void state(Job job, State state) {
        job.state = state;
        notifyAll();
    }

    private synchronized void finish(Job job, State state, EditorApply.Applied applied, JsonElement error) {
        if (job.finished != null) {
            return;
        }
        job.state = state;
        job.applied = applied;
        job.error = error;
        job.finished = context.clock().instant();
    }

    synchronized void sweep() {
        Instant old = context.clock().instant().minus(KEEP);
        jobs.values().removeIf(job -> job.finished != null && job.finished.isBefore(old));
    }

    /** Refuses what waits, and gives a change that is written the time to end or to be put back. */
    synchronized void close() {
        closed = true;
        long end = System.nanoTime() + CLOSING.toNanos();
        try {
            for (long left = CLOSING.toMillis(); left > 0 && writing(); left = TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime())) {
                wait(left);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    // A reload waits for the server thread, which may be the one that closes.
    private boolean writing() {
        return packs.values().stream().map(Deque::peekFirst).anyMatch(job -> job != null && job.state != State.RELOADING);
    }

    private static JsonObject json(Job job) {
        JsonObject json = new JsonObject();
        json.addProperty("change", job.id);
        json.addProperty("pack", job.change.pack().key());
        json.addProperty("state", job.state.name().toLowerCase(Locale.ROOT));
        if (job.applied != null) {
            json.addProperty("revision", job.applied.pack().revision());
            json.addProperty("backup", job.applied.backup());
            if (job.applied.hotload() != null) {
                json.add("hotload", job.applied.hotload());
            }
        }
        if (job.error != null) {
            json.add("error", job.error);
        }
        return json;
    }

    private static EditorError invalid(String message) {
        return new EditorError(EditorError.Code.INVALID_REQUEST, message);
    }
}
