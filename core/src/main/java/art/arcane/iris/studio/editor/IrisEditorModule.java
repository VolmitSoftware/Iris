package art.arcane.iris.studio.editor;

import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.world.pregen.PregeneratorJob;
import art.arcane.volmlib.util.editor.EditorTokens;
import art.arcane.volmlib.util.editor.service.EditorContext;
import art.arcane.volmlib.util.editor.service.EditorError;
import art.arcane.volmlib.util.editor.service.EditorModule;
import art.arcane.volmlib.util.editor.service.EditorReplies;
import art.arcane.volmlib.util.editor.service.EditorRoute;
import art.arcane.volmlib.util.editor.service.EditorStreams;
import art.arcane.volmlib.util.editor.transport.EditorRequest;
import art.arcane.volmlib.util.editor.transport.EditorResponse;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** What Iris adds to the editor: packs, changes, the content of the server and pregeneration. */
final class IrisEditorModule implements EditorModule<IrisEditorScope> {
    static final EditorError.Code FINISHED = new EditorError.Code("finished", 409);
    private static final Duration LOOK = Duration.ofSeconds(3);
    // A pack on a slow disk is compared less often, so that looking takes a tenth of the time at most.
    private static final int REST = 10;

    private final EditorContext<IrisEditorScope> context;
    private final Supplier<IrisPlatform> platform;
    private final PackReader packs;
    private final PackWatch watch;
    private final EditorMonitor monitor;
    private final EditorWork work;
    private final EditorParts parts;
    private final EditorUploads uploads;
    private final EditorChanges changes;
    private final StudioCatalog catalog;
    private final StudioMods mods;
    private final StudioLand land;
    private final AtomicBoolean looking = new AtomicBoolean();
    private volatile long nextLook = System.nanoTime();

    IrisEditorModule(EditorContext<IrisEditorScope> context, Supplier<IrisPlatform> platform, OpenStudios studios, ServerContent content) throws IOException {
        this.context = context;
        this.platform = platform;
        packs = new PackReader(context.clock());
        watch = new PackWatch(packs, context.streams()::publish);
        monitor = new EditorMonitor(studios);
        work = new EditorWork(context);
        parts = new EditorParts(context.clock());
        uploads = new EditorUploads(context.data().resolve("editor/uploads"), context.clock());
        changes = new EditorChanges(context, uploads, studios, watch::written);
        catalog = new StudioCatalog(platform, context.clock());
        mods = new StudioMods(content, platform, context.clock());
        land = new StudioLand(platform);
    }

    /** Answers a request whose work may take its time. */
    @FunctionalInterface
    private interface Slow {
        JsonObject answer(EditorTokens.Token<IrisEditorScope> token, EditorRequest request, EditorWork.Progress progress) throws EditorError, IOException;
    }

    /** Answers a request at once. */
    @FunctionalInterface
    private interface Quick {
        JsonObject answer(EditorTokens.Token<IrisEditorScope> token, EditorRequest request) throws EditorError, IOException;
    }

    @Override
    public Optional<EditorRoute<IrisEditorScope>> route(String method, String[] segments) {
        String first = segments[0];
        String name = segments.length > 1 ? decode(segments[1]) : "";
        return Optional.ofNullable(switch (method + " " + segments.length + " " + first + (segments.length == 3 ? "/" + segments[2] : "")) {
            case "GET 1 packs" -> slow((token, request, progress) -> packs(token));
            case "GET 2 packs" -> slow((token, request, progress) -> manifest(pack(token, name), EditorReplies.query(request).getOrDefault("after", ""), progress));
            case "POST 3 packs/files" -> slow((token, request, progress) -> PackFiles.answer(pack(token, name), PackFiles.names(EditorReplies.body(request))));
            case "GET 3 packs/file" -> slow((token, request, progress) -> file(pack(token, name), request));
            case "POST 3 packs/apply" -> EditorRoute.counted(IrisEditorScope.APPLY, quick(202, (token, request) -> changes.submit(token, pack(token, name), EditorReplies.body(request))));
            case "GET 2 changes" -> EditorRoute.of(IrisEditorScope.APPLY, quick(200, (token, request) -> changes.state(token, name)));
            case "POST 1 uploads" -> EditorRoute.of(IrisEditorScope.APPLY, quick(200, (token, request) -> uploads.take(token.id(), EditorReplies.body(request))));
            case "GET 1 catalog" -> slow((token, request, progress) -> list("catalog", request, catalog::current));
            case "GET 1 mods" -> slow((token, request, progress) -> list("mods", request, mods::list));
            case "GET 2 mods" -> slow((token, request, progress) -> archive("mod", name, request, () -> mods.archive(name)));
            case "GET 1 land" -> slow((token, request, progress) -> list("land", request, land::list));
            case "GET 2 land" -> slow((token, request, progress) -> archive("dimension", name, request, () -> land.archive(name)));
            case "POST 1 pregen" -> EditorRoute.counted(IrisEditorScope.PREGEN, quick(200, (token, request) -> pregen(EditorReplies.body(request))));
            default -> null;
        });
    }

    private static String decode(String segment) {
        try {
            return URLDecoder.decode(segment.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException malformed) {
            return "";
        }
    }

    private EditorRoute<IrisEditorScope> slow(Slow answer) {
        return EditorRoute.of(IrisEditorScope.READ, (request, token) -> {
            String asked = request.method() + " " + request.path() + request.body().map(body -> " " + EditorSnapshot.digest(body.toString().getBytes(StandardCharsets.UTF_8))).orElse("");
            return work.answer(token, asked, progress -> EditorResponse.json(200, answer.answer(token, request, progress)));
        });
    }

    /** Touches the disk only for what the request brought, but off the thread of the connection. */
    private EditorRoute.Handler<IrisEditorScope> quick(int status, Quick answer) {
        return (request, token) -> context.files(token, now -> EditorResponse.json(status, answer.answer(now, request)));
    }

    private Path workspace() {
        return platform.get().packsFolderNoCreate().toPath();
    }

    private EditorSnapshot pack(EditorTokens.Token<IrisEditorScope> token, String name) throws EditorError, IOException {
        EditorChanges.reach(token, name);
        return EditorSnapshot.find(workspace(), name)
                .orElseThrow(() -> new EditorError(EditorError.Code.NOT_FOUND, "No pack " + (name.length() > 64 ? name.substring(0, 64) : name) + "."));
    }

    private JsonObject packs(EditorTokens.Token<IrisEditorScope> token) throws IOException {
        JsonObject body = new JsonObject();
        body.add("packs", EditorMonitor.reached(monitor.packs(workspace()), token));
        return body;
    }

    private JsonObject manifest(EditorSnapshot pack, String after, EditorWork.Progress progress) throws IOException {
        return (after.isEmpty() ? packs.read(pack, progress) : packs.recent(pack, progress)).page(after);
    }

    private JsonObject file(EditorSnapshot pack, EditorRequest request) throws EditorError, IOException {
        Map<String, String> query = EditorReplies.query(request);
        String path = query.getOrDefault("path", "");
        if (!LinkArchive.isPath(path)) {
            throw new EditorError(EditorError.Code.INVALID_REQUEST, "path is not a path in a pack.");
        }
        return parts.answer("file " + pack.key() + "/" + path, query, () -> EditorParts.Content.gzip(PackFiles.read(pack, path)
                .orElseThrow(() -> new EditorError(EditorError.Code.NOT_FOUND, "The pack has no " + path + "."))));
    }

    private JsonObject list(String name, EditorRequest request, Supplier<CompletableFuture<JsonObject>> content) throws EditorError, IOException {
        return parts.answer(name, EditorReplies.query(request), () -> EditorParts.Content.gzip(content.get().join().toString().getBytes(StandardCharsets.UTF_8)));
    }

    private JsonObject archive(String kind, String name, EditorRequest request, Supplier<CompletableFuture<byte[]>> content) throws EditorError, IOException {
        return parts.answer(kind + " " + name, EditorReplies.query(request), () -> {
            try {
                return EditorParts.Content.zip(content.get().join());
            } catch (CompletionException failure) {
                Throwable cause = failure.getCause();
                if (cause instanceof NoSuchElementException) {
                    throw new EditorError(EditorError.Code.NOT_FOUND, "The server has no " + kind + " " + name + ".");
                }
                if (cause instanceof LinkArchive.TooLarge tooLarge) {
                    throw tooLarge;
                }
                throw failure;
            }
        });
    }

    private JsonObject pregen(JsonObject body) throws EditorError {
        EditorReplies.fields(body, Set.of("job", "action"));
        String job;
        PregeneratorJob.Control action;
        try {
            job = body.get("job").getAsString();
            action = PregeneratorJob.Control.valueOf(body.get("action").getAsString().toUpperCase(Locale.ROOT));
        } catch (RuntimeException malformed) {
            throw new EditorError(EditorError.Code.INVALID_REQUEST, "Choose pause, resume or cancel for a pregeneration job.");
        }
        if (!PregeneratorJob.control(job, action)) {
            throw new EditorError(FINISHED, "That pregeneration job is no longer running.");
        }
        context.host().log("Pregeneration " + switch (action) {
            case PAUSE -> "paused";
            case RESUME -> "resumed";
            case CANCEL -> "cancelled";
        } + " from Iris Studio.");
        JsonObject answer = new JsonObject();
        answer.add("pregen", EditorMonitor.pregen());
        return answer;
    }

    @Override
    public EditorStreams.Feed stream(EditorRequest request, EditorTokens.Token<IrisEditorScope> token, JsonObject open) throws EditorError {
        String named = EditorReplies.query(request).get("pack");
        try {
            if (named != null) {
                pack(token, named);
            }
            if (!token.folders().isEmpty()) {
                open.add("folders", EditorReplies.strings(token.folders()));
            }
            JsonArray reached = EditorMonitor.reached(monitor.packs(workspace()), token);
            open.add("packs", reached);
            JsonObject now = token.has(IrisEditorScope.MONITOR) ? EditorMonitor.shown(monitor.now(), token) : null;
            if (now != null) {
                open.add("monitor", now);
            }
            Optional<String> revision = named == null ? Optional.empty() : watch.enter(named);
            revision.ifPresent(known -> open.addProperty("revision", known));
            return new EditorFeed(token, named, revision.orElse(null), reached, now, () -> watch.leave(named));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    @Override
    public void tick() {
        work.sweep();
        parts.sweep();
        changes.sweep();
        context.files("Editor uploads could not be deleted", uploads::sweep);
        if (context.streams().open() > 0 && System.nanoTime() - nextLook >= 0 && looking.compareAndSet(false, true)) {
            Thread.ofVirtual().name("Iris-editor-watch").start(this::look);
        }
    }

    /** Tells the open streams what changed since. */
    void look() {
        long started = System.nanoTime();
        try {
            JsonObject packs = new JsonObject();
            packs.addProperty("type", "packs");
            packs.add("packs", monitor.packs(workspace()));
            context.streams().publish(packs);
            JsonObject now = new JsonObject();
            now.addProperty("type", "monitor");
            monitor.now().entrySet().forEach(field -> now.add(field.getKey(), field.getValue()));
            context.streams().publish(now);
            watch.look(workspace());
        } catch (IOException | RuntimeException failure) {
            context.warnings().once("watch " + failure.getMessage(), Duration.ofHours(1), "Editor could not look for changes: " + failure.getMessage());
        } finally {
            long ended = System.nanoTime();
            nextLook = ended + Math.max(LOOK.toNanos(), REST * (ended - started));
            looking.set(false);
        }
    }

    @Override
    public void ended(String tokenId) {
        context.files("Editor uploads could not be deleted", () -> uploads.ended(tokenId));
    }

    @Override
    public void idle() {
        packs.forget();
        parts.clear();
    }

    @Override
    public void close() {
        changes.close();
        context.files("Editor uploads could not be deleted", uploads::clear);
    }
}
