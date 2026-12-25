package art.arcane.iris.studio.editor;

import art.arcane.iris.BuildConstants;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.world.pregen.PregeneratorJob;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.volmlib.util.editor.EditorIdentity;
import art.arcane.volmlib.util.editor.EditorListener;
import art.arcane.volmlib.util.editor.EditorProduct;
import art.arcane.volmlib.util.editor.EditorRefusal;
import art.arcane.volmlib.util.editor.PairingCode;
import art.arcane.volmlib.util.editor.PairingRate;
import art.arcane.volmlib.util.editor.transport.*;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** One short-lived, direct editor session. The server selects the pack root and grant. */
public final class StudioLink implements EditorRequestHandler, AutoCloseable {
    private static final EditorProduct PRODUCT = new EditorProduct("Iris", "irs_", "IRS1.", "/iris studio editor", true);
    private static final Set<String> ORIGINS = Set.of("null", "https://iris.volmitsoftware.com",
            "https://iris-dimension-studio.web.app", "https://iris-dimension-studio.firebaseapp.com");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String MODS = "/v1/mods";

    /** What a pairing may do beyond reading the pack and the server status. */
    public record Access(boolean apply, boolean pregen) {
        public static final Access READ = new Access(false, false);

        List<String> scopes() {
            var scopes = new ArrayList<>(List.of("read"));
            if (apply) scopes.add("apply");
            if (pregen) scopes.add("pregen");
            return List.copyOf(scopes);
        }

        public String describe() {
            if (apply) return pregen ? "Apply and pregeneration control" : "Apply enabled";
            return pregen ? "pregeneration control" : "read only";
        }
    }

    private final EditorSnapshot snapshot;
    private final Access access;
    private final StudioAddress address;
    private final StudioCatalog catalog;
    private final StudioMods mods;
    private final OpenStudios studios;
    private final StudioLand land = new StudioLand(IrisPlatforms::get);
    private final EditorIdentity identity = EditorIdentity.generate();
    private final Clock clock;
    private final PairingRate attempts;
    private final String id = "tok_" + random(12);
    private final AtomicBoolean reading = new AtomicBoolean();
    private String secret = random(32);
    private String bearerHash;
    private Instant expires;
    private boolean closed;
    private EditorListener listener;
    private Path codeFile;
    private Thread timer;

    StudioLink(EditorSnapshot snapshot, Clock clock, Access access, StudioAddress address, StudioCatalog catalog,
               StudioMods mods, OpenStudios studios) {
        this.access = access;
        this.address = address;
        this.catalog = catalog;
        this.mods = mods;
        this.studios = studios;
        this.snapshot = snapshot;
        this.clock = clock;
        this.attempts = new PairingRate(clock, () -> 12);
        expires = clock.instant().plus(Duration.ofMinutes(10));
    }

    private static String random(int bytes) {
        byte[] data = new byte[bytes];
        RANDOM.nextBytes(data);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }

    /** {@code data} is the Iris folder. {@code settings} that cannot be reached throw IllegalArgumentException. */
    static StudioLink start(Path data, Path packs, String pack, Access access,
                            IrisSettings.IrisSettingsStudioEditor settings, OpenStudios studios,
                            ServerContent content, Consumer<String> log) throws IOException {
        var address = StudioAddress.from(settings);
        StudioLink link = new StudioLink(EditorSnapshot.select(packs, pack), Clock.systemUTC(), access, address,
                new StudioCatalog(IrisPlatforms::get, Clock.systemUTC()),
                new StudioMods(content, IrisPlatforms::get, Clock.systemUTC()), studios);
        link.listener = new EditorListener(PRODUCT, address.listener(), data, link, log);
        try {
            link.listener.start();
            link.timer = Thread.ofVirtual().name("Iris-Studio-expiry").start(() -> {
                try {
                    while (true) {
                        Thread.sleep(Duration.ofSeconds(10));
                        synchronized (link) {
                            if (link.expired()) {
                                link.close();
                                return;
                            }
                        }
                    }
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                }
            });
            return link;
        } catch (IOException | RuntimeException e) {
            link.close();
            throw e;
        }
    }

    public String url() { return address.url(listener.port()); }

    public boolean remote() { return address.remote(); }

    public synchronized String code() { return pairing(listener.port()).encode(); }

    synchronized PairingCode pairing(int port) {
        if (expired() || secret == null) throw new IllegalStateException("This code is no longer available.");
        return new PairingCode(PRODUCT, Optional.of(address.url(port)), Optional.empty(),
                identity.fingerprint(), identity.serverKey(), id, secret, expires, Optional.of(snapshot.key()),
                Optional.of("Iris Studio"), access.scopes(), List.of(snapshot.key()));
    }

    /** Console sessions never echo a bearer or pairing code into a log. */
    public synchronized String saveCode(Path directory) throws IOException {
        var mode = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"));
        codeFile = Files.getFileStore(directory).supportsFileAttributeView("posix")
                ? Files.createTempFile(directory, "studio-", ".pair", mode)
                : Files.createTempFile(directory, "studio-", ".pair");
        Files.writeString(codeFile, code(), java.nio.file.LinkOption.NOFOLLOW_LINKS);
        return codeFile.getFileName().toString();
    }

    private void discardCode() {
        secret = null;
        if (codeFile != null) {
            try {
                Files.deleteIfExists(codeFile);
                codeFile = null;
            } catch (IOException ignored) {
                // Already invalid. Retry file cleanup on close.
            }
        }
    }

    private boolean expired() { return closed || !clock.instant().isBefore(expires); }

    @Override public synchronized void close() {
        closed = true;
        if (timer != null) timer.interrupt();
        discardCode();
        bearerHash = null;
        if (listener != null) listener.close();
    }

    private static boolean equal(String a, String b) {
        return a != null && b != null && MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static EditorResponse cors(EditorRequest request, EditorResponse response) {
        String origin = request.header("Origin").orElse("");
        if (!ORIGINS.contains(origin)) return response;
        Map<String, String> headers = new HashMap<>(response.headers());
        headers.putAll(Map.of(
                "Access-Control-Allow-Origin", origin, "Vary", "Origin",
                "Access-Control-Allow-Methods", "GET, POST, OPTIONS",
                "Access-Control-Allow-Headers", "Authorization, Content-Type",
                "Access-Control-Allow-Private-Network", "true"));
        return new EditorResponse(response.status(), headers, response.body());
    }

    private static boolean acceptsGzip(EditorRequest request) {
        for (String coding : request.header("Accept-Encoding").orElse("").toLowerCase(Locale.ROOT).split(",")) {
            if (coding.strip().matches("gzip(\\s*;\\s*q=(1(\\.0*)?|0\\.0*[1-9]\\d*))?")) return true;
        }
        return false;
    }

    private CompletionStage<EditorResponse> mods(EditorRequest request) {
        if (!valid(request)) {
            return CompletableFuture.completedFuture(cors(request, EditorResponse.error(401, "unauthorized", "Pair with Iris again.")));
        }
        if (request.path().equals(MODS)) {
            return mods.list().handle((body, failure) -> cors(request, catalog(request, body, failure)));
        }
        return mods.archive(request.path().substring(MODS.length() + 1)).handle((body, failure) -> cors(request, archive(request, body, failure)));
    }

    private EditorResponse archive(EditorRequest request, JsonObject body, Throwable failure) {
        if (!valid(request)) return EditorResponse.error(401, "expired", "Pair with Iris again.");
        if (failure == null) return EditorResponse.json(200, body);
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
        if (cause instanceof NoSuchElementException) return EditorResponse.error(404, "missing", "The server no longer has this mod.");
        if (cause instanceof LinkArchive.TooLarge) return EditorResponse.error(409, "size", "Too large for the link. Add the file in Studio.");
        IrisLogging.reportError("Iris Studio could not read a mod.", cause);
        return EditorResponse.error(409, "unreadable", "The file of this mod cannot be read.");
    }

    private EditorResponse catalog(EditorRequest request, JsonObject body, Throwable failure) {
        if (failure != null) {
            IrisLogging.reportError("Iris Studio could not read the server registries.", failure);
            return EditorResponse.error(503, "unavailable", "The server registries cannot be read.");
        }
        if (!valid(request)) return EditorResponse.error(401, "expired", "Pair with Iris again.");
        return new EditorResponse(200, acceptsGzip(request) ? Map.of("Content-Encoding", "gzip") : Map.of(), Optional.of(body));
    }

    private synchronized EditorResponse exchange(EditorRequest request) {
        try {
            attempts.pairing(request.header(PRODUCT.peerHeader()).orElse("127.0.0.1"));
        } catch (EditorRefusal refusal) {
            return refusal.response();
        }
        if (expired() || secret == null) return EditorResponse.error(410, "expired", "Issue a new Studio code.");
        var body = request.body().orElse(null);
        if (!(body instanceof JsonObject doc) || !doc.keySet().equals(Set.of("tokenId", "secret"))
                || !new com.google.gson.JsonPrimitive(id).equals(doc.get("tokenId"))
                || !(doc.get("secret") instanceof com.google.gson.JsonPrimitive value) || !value.isString()
                || !equal(secret, value.getAsString())) {
            return EditorResponse.error(401, "invalid", "The Studio code does not match.");
        }
        discardCode();
        String token = PRODUCT.tokenPrefix() + id + "." + random(32);
        bearerHash = EditorSnapshot.digest(("Bearer " + token).getBytes(StandardCharsets.UTF_8));
        expires = clock.instant().plus(Duration.ofHours(1));
        var response = new JsonObject();
        response.addProperty("apply", access.apply());
        response.addProperty("pregen", access.pregen());
        response.addProperty("token", token);
        response.addProperty("expiresAt", expires.toString());
        response.addProperty("fingerprint", identity.fingerprint());
        response.addProperty("pack", snapshot.key());
        response.addProperty("version", BuildConstants.VERSION);
        return EditorResponse.json(200, response);
    }

    private synchronized boolean valid(EditorRequest request) {
        String authorization = request.header("Authorization").orElse("");
        return !expired() && equal(bearerHash, EditorSnapshot.digest(authorization.getBytes(StandardCharsets.UTF_8)));
    }

    // A read grant sees aggregate progress only. The world name needs pregeneration control.
    private JsonObject status() {
        var result = new JsonObject();
        result.addProperty("pack", snapshot.key());
        result.addProperty("version", BuildConstants.VERSION);
        result.addProperty("busy", !LifecycleOperationCoordinator.get().isIdle());
        result.addProperty("studio", !studios.list().isEmpty());
        result.addProperty("active", IrisData.hasActiveEngines(snapshot.root().toFile()));
        var validation = PackValidationRegistry.get(snapshot.root());
        if (validation != null) {
            result.addProperty("validated", validation.getValidatedAtMillis());
            result.addProperty("errors", validation.getBlockingErrors().size());
            result.addProperty("warnings", validation.getWarnings().size());
        }
        var running = PregeneratorJob.getInstance();
        if (running != null) {
            var job = running.snapshot();
            var progress = new JsonObject();
            progress.addProperty("generated", job.generated());
            progress.addProperty("total", job.totalChunks());
            progress.addProperty("pending", job.chunksInFlight());
            progress.addProperty("rate", Double.isFinite(job.chunksPerSecond()) ? job.chunksPerSecond() : 0);
            progress.addProperty("eta", job.eta());
            progress.addProperty("paused", job.paused());
            progress.addProperty("failed", job.failed());
            progress.addProperty("stopping", running.stopping());
            if (access.pregen()) {
                progress.addProperty("job", running.id());
                progress.addProperty("world", job.worldName());
            }
            result.add("pregen", progress);
        }
        return result;
    }

    private EditorResponse pregen(EditorRequest request) {
        if (!valid(request)) return EditorResponse.error(401, "unauthorized", "Pair with Iris again.");
        if (!access.pregen()) {
            return EditorResponse.error(403, "permission", "Request a code with pregen=true.");
        }
        PregeneratorJob.Control action;
        String job;
        try {
            var doc = request.body().orElseThrow().getAsJsonObject();
            if (!doc.keySet().equals(Set.of("job", "action"))) throw new IllegalArgumentException("fields");
            job = doc.get("job").getAsString();
            action = PregeneratorJob.Control.valueOf(doc.get("action").getAsString().toUpperCase(Locale.ROOT));
        } catch (RuntimeException malformed) {
            return EditorResponse.error(422, "invalid", "Choose pause, resume or cancel for a pregeneration job.");
        }
        if (!PregeneratorJob.control(job, action)) {
            return EditorResponse.error(409, "finished", "That pregeneration job is no longer running.");
        }
        IrisLogging.info("Pregeneration " + switch (action) {
            case PAUSE -> "paused";
            case RESUME -> "resumed";
            case CANCEL -> "cancelled";
        } + " from Iris Studio.");
        return EditorResponse.json(200, status());
    }

    private boolean canApply(EditorRequest request) {
        return access.apply() && request.method().equals("POST") && request.path().equals("/v1/apply")
                && request.transport() == EditorRequest.Transport.DIRECT
                && request.header("Origin").map(ORIGINS::contains).orElse(true) && valid(request);
    }

    @Override public Admission admit(EditorRequest head) {
        return canApply(head) ? Admission.AUTHENTICATED : Admission.OPEN;
    }

    @Override public CompletionStage<EditorResponse> handle(EditorRequest request) {
        if (request.transport() != EditorRequest.Transport.DIRECT ||
                request.header("Origin").filter(o -> !ORIGINS.contains(o)).isPresent()) {
            return CompletableFuture.completedFuture(EditorResponse.error(403, "origin", "Direct Studio connections only."));
        }
        EditorResponse response;
        if (request.method().equals("OPTIONS")) {
            response = new EditorResponse(204, Map.of(), Optional.empty());
        } else if (request.method().equals("POST") && request.path().equals("/v1/pair")) {
            response = exchange(request);
        } else if (request.method().equals("GET") && request.path().equals("/v1/status")) {
            response = valid(request) ? EditorResponse.json(200, status())
                    : EditorResponse.error(401, "unauthorized", "Pair with Iris again.");
        } else if (request.method().equals("GET") && request.path().equals("/v1/catalog")) {
            if (valid(request)) {
                return catalog.current().handle((body, failure) -> cors(request, catalog(request, body, failure)));
            }
            response = EditorResponse.error(401, "unauthorized", "Pair with Iris again.");
        } else if (StudioLand.serves(request)) {
            return land.answer(request, () -> valid(request)).thenApply(answer -> cors(request, answer));
        } else if (request.method().equals("GET") && (request.path().equals(MODS) || request.path().startsWith(MODS + "/"))) {
            return mods(request);
        } else if (request.method().equals("POST") && request.path().equals("/v1/pregen")) {
            response = pregen(request);
        } else if (request.method().equals("POST") && request.path().equals("/v1/apply")) {
            if (!canApply(request)) {
                response = EditorResponse.error(403, "permission", "Request an Apply grant from the server console.");
            } else if (!(request.body().orElse(null) instanceof JsonObject doc)) {
                response = EditorResponse.error(422, "invalid", "Missing change set.");
            } else if (!reading.compareAndSet(false, true)) {
                response = EditorResponse.error(409, "busy", "A transfer is in progress.");
            } else {
                return CompletableFuture.supplyAsync(() -> {
                    try {
                        return cors(request, EditorResponse.json(200,
                                EditorApply.apply(snapshot, doc, studios, () -> valid(request))));
                    } catch (EditorApply.Invalid invalid) {
                        return cors(request, EditorResponse.error(422, "invalid", "Pack validation failed."));
                    } catch (EditorApply.Active active) {
                        return cors(request, EditorResponse.error(423, "active", "Close the active Studio first."));
                    } catch (IOException | RuntimeException failure) {
                        return cors(request, EditorResponse.error(409, "conflict", "Review the server revision again."));
                    } finally {
                        reading.set(false);
                    }
                }, task -> Thread.ofVirtual().name("Iris-Studio-apply").start(task));
            }
        } else if (request.method().equals("GET") && request.path().equals("/v1/project")) {
            if (!valid(request)) {
                response = EditorResponse.error(401, "unauthorized", "Pair with Iris again.");
            } else if (!reading.compareAndSet(false, true)) {
                response = EditorResponse.error(409, "busy", "A snapshot is already being prepared.");
            } else {
                return CompletableFuture.supplyAsync(() -> {
                    try {
                        var project = snapshot.read();
                        return cors(request, valid(request) ? EditorResponse.json(200, project)
                                : EditorResponse.error(401, "expired", "Pair with Iris again."));
                    } catch (IOException | RuntimeException failure) {
                        return cors(request, EditorResponse.error(409, "snapshot",
                                "Check the pack for changes, links or excessive size and try again."));
                    } finally {
                        reading.set(false);
                    }
                }, task -> Thread.ofVirtual().name("Iris-Studio-snapshot").start(task));
            }
        } else {
            response = EditorResponse.error(404, "route", "Unknown Studio operation.");
        }
        return CompletableFuture.completedFuture(cors(request, response));
    }

    @Override public CompletionStage<EditorEventStream> openEvents(EditorRequest request, EditorEventSink sink) {
        return CompletableFuture.completedFuture(EditorEventStream.refused(EditorResponse.error(404, "route", "No event stream.")));
    }
}
