package art.arcane.iris.studio.editor;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.volmlib.util.editor.EditorTokens;
import art.arcane.volmlib.util.editor.PairingCode;
import art.arcane.volmlib.util.editor.transport.EditorEventSink;
import art.arcane.volmlib.util.editor.transport.EditorEventStream;
import art.arcane.volmlib.util.editor.transport.EditorRequest;
import art.arcane.volmlib.util.editor.transport.EditorResponse;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

/** The editor from the pairing link to the answers, without a socket. */
public class IrisEditorTest {
    private static final String ORIGIN = "https://iris.volmitsoftware.com";

    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final EditorBench.Time clock = new EditorBench.Time();
    private final EditorBench.Host host = new EditorBench.Host();
    private final CatalogPlatform server = new CatalogPlatform();
    private final List<OpenStudios.Studio> open = new CopyOnWriteArrayList<>();
    private final List<ServerContent.Source> content = new CopyOnWriteArrayList<>();
    private final AtomicInteger asked = new AtomicInteger();
    private final EditorBench.Ways ways = new EditorBench.Ways();
    private Path packs;
    private EditorSnapshot coast;
    private PlainPack demo;
    private IrisEditor editor;
    private int counter;

    @Before
    public void prepare() throws IOException {
        Path folder = temporary.getRoot().toPath().toRealPath();
        packs = Files.createDirectory(folder.resolve("packs"));
        demo = new PlainPack(packs);
        coast = EditorBench.pineCoast(packs);
        IrisSettings.settings.getEditor().relayEnabled = false;
        when(server.platform.packsFolderNoCreate()).thenReturn(packs.toFile());
        editor = new IrisEditor(host, folder, () -> server.platform, () -> open, () -> {
            asked.incrementAndGet();
            return List.copyOf(content);
        }, clock, ways);
        editor.start();
    }

    @After
    public void release() {
        editor.close();
        demo.close();
    }

    private PairingCode link(List<String> folders, IrisEditorScope... scopes) throws IOException {
        String url = editor.service().pair(new EditorTokens.Grant<>("laptop", Optional.of(EditorBench.COOPER), List.of(scopes), folders, Duration.ofDays(7)), true).url();
        assertTrue(url, url.startsWith(ORIGIN + "/#/pair/IRS1."));
        return PairingCode.decode(IrisEditor.SPEC.product(), url.substring(url.indexOf("IRS1.")));
    }

    private String pair(List<String> folders, IrisEditorScope... scopes) throws Exception {
        PairingCode code = link(folders, scopes);
        JsonObject body = new JsonObject();
        body.addProperty("tokenId", code.tokenId());
        body.addProperty("secret", code.secret());
        body.addProperty("client", "Chrome on macOS");
        return ask(200, "POST", "/v1/pair", null, body).get("token").getAsString();
    }

    private Map<String, String> headers(String token) {
        Map<String, String> headers = new HashMap<>(Map.of("Origin", ORIGIN, "X-Iris-Peer", "10.0.0.7", "X-Iris-Counter", Integer.toString(++counter)));
        if (token != null) {
            headers.put("Authorization", "Bearer " + token);
        }
        return headers;
    }

    private JsonObject ask(int status, String method, String path, String token, JsonObject body) throws Exception {
        clock.pass(Duration.ofSeconds(1));
        EditorResponse response = ways.handler.handle(new EditorRequest(EditorRequest.Transport.DIRECT, method, path, headers(token), Optional.ofNullable(body)))
                .toCompletableFuture().get(20, TimeUnit.SECONDS);
        JsonObject answer = response.body().orElseThrow().getAsJsonObject();
        assertEquals(answer.toString(), status, response.status());
        return answer;
    }

    private JsonObject get(int status, String path, String token) throws Exception {
        return ask(status, "GET", path, token, null);
    }

    private static String code(JsonObject answer) {
        return answer.getAsJsonObject("error").get("code").getAsString();
    }

    private static JsonObject unpacked(JsonObject part) throws IOException {
        assertEquals("gzip", part.get("encoding").getAsString());
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(part.get("data").getAsString())))) {
            return JsonParser.parseString(new String(gzip.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    public void nothingOpensBeforeTheFirstLink() throws Exception {
        assertEquals(List.of(), ways.calls);
        assertEquals("Editor ready | listener waits for the first pairing | relay off | 0 tokens", editor.service().headline());
        PairingCode code = link(List.of("pine-coast"), IrisEditorScope.READ, IrisEditorScope.APPLY);
        assertEquals(List.of("listen 9798"), ways.calls);
        assertEquals(List.of("read", "apply"), code.scopes());
        assertEquals(Optional.of("Twin Peaks"), code.serverName());
        JsonObject hello = get(200, "/v1/hello", null);
        JsonObject expected = EditorBench.fixture("hello");
        expected.add("fingerprint", hello.get("fingerprint"));
        assertEquals(expected, hello);
    }

    @Test
    public void aStartPutsAPackBackThatACrashLeftHalfWritten() throws Exception {
        editor.close();
        PackManifest before = PackReader.fresh(demo.source);
        Path backup = PackBackups.next(demo.source);
        LivePackUpdate update = new LivePackUpdate(demo.root, packs, backup);
        update.backUp();
        UnfinishedChange.begin(demo.source, backup, Set.of("biomes/unused.json", "biomes/starter.json"));
        update.delete("biomes/unused.json");
        PlainPack.write(packs, ".studio-ready-1/notes.txt", "mine");
        IrisSettings.settings.getEditor().enabled = false;

        editor = new IrisEditor(host, packs.getParent(), () -> server.platform, () -> open, List::of, clock, ways);
        editor.start();

        assertEquals(before, PackReader.fresh(demo.source));
        assertFalse(Files.exists(packs.resolve(".studio-ready-1")));
    }

    @Test
    public void packsAreThoseOfThePairing() throws Exception {
        open.add(new OpenStudios.Studio(coast.root(), () -> null));
        JsonArray all = get(200, "/v1/packs", pair(List.of(), IrisEditorScope.READ)).getAsJsonArray("packs");
        assertEquals("[{\"pack\":\"demo\",\"active\":false,\"studio\":false},{\"pack\":\"pine-coast\",\"active\":false,\"studio\":true}]", all.toString());
        String token = pair(List.of("pine-coast"), IrisEditorScope.READ);
        assertEquals(1, get(200, "/v1/packs", token).getAsJsonArray("packs").size());
        JsonObject denied = get(403, "/v1/packs/overworld", token);
        assertEquals(EditorBench.fixture("error-folder-denied"), denied);
        assertEquals("folder-denied", code(ask(403, "POST", "/v1/packs/demo/files", token, EditorBench.fixture("files-request"))));
        assertEquals("folder-denied", code(get(403, "/v1/packs/demo/file?path=biomes/starter.json", token)));
        assertEquals("not-found", code(get(404, "/v1/packs/missing", pair(List.of(), IrisEditorScope.READ))));
        assertEquals("not-found", code(get(404, "/v1/packs/..%2Fdemo", pair(List.of(), IrisEditorScope.READ))));
    }

    @Test
    public void aPackArrivesWithItsListItsFilesAndItsLargeOnes() throws Exception {
        String token = pair(List.of("pine-coast"), IrisEditorScope.READ);
        assertEquals(EditorBench.fixture("manifest"), get(200, "/v1/packs/pine-coast", token));
        JsonObject files = ask(200, "POST", "/v1/packs/pine-coast/files", token, EditorBench.json("{'files':['biomes/plains.json']}"));
        assertEquals(Set.of("biomes/plains.json"), ZipFiles.read(Base64.getDecoder().decode(files.get("archive").getAsString())).keySet());
        JsonObject part = get(200, "/v1/packs/pine-coast/file?path=biomes%2Fplains.json", token);
        assertEquals("Plains", unpacked(part).get("name").getAsString());
        assertEquals("not-found", code(get(404, "/v1/packs/pine-coast/file?path=biomes%2Fmissing.json", token)));
        assertEquals("invalid-request", code(get(400, "/v1/packs/pine-coast/file?path=..%2Fdemo%2Fnotes.txt", token)));
        assertEquals("invalid-request", code(ask(400, "POST", "/v1/packs/pine-coast/files", token, new JsonObject())));
    }

    @Test
    public void everyRouteNeedsAPairingAndItsScope() throws Exception {
        String reader = pair(List.of(), IrisEditorScope.READ);
        for (String route : List.of("GET /v1/packs", "GET /v1/packs/demo", "POST /v1/packs/demo/files", "GET /v1/packs/demo/file", "POST /v1/packs/demo/apply", "GET /v1/changes/abc",
                "POST /v1/uploads", "GET /v1/catalog", "GET /v1/mods", "GET /v1/mods/craft", "GET /v1/land", "GET /v1/land/moon", "POST /v1/pregen")) {
            String method = route.substring(0, route.indexOf(' '));
            String path = route.substring(route.indexOf(' ') + 1);
            JsonObject body = method.equals("POST") ? new JsonObject() : null;
            assertEquals(route, "unauthorized", code(ask(401, method, path, null, body)));
            Optional<String> scope = path.endsWith("/apply") || path.contains("changes") || path.contains("uploads") ? Optional.of("apply") : path.contains("pregen") ? Optional.of("pregen") : Optional.empty();
            if (scope.isPresent()) {
                assertEquals(route, scope.get(), ask(403, method, path, reader, body).getAsJsonObject("error").get("scope").getAsString());
            }
        }
        assertEquals("not-found", code(get(404, "/v1/server/config", reader)));
        assertEquals("not-found", code(ask(404, "POST", "/v1/packs", reader, new JsonObject())));
        assertEquals(EditorBench.fixture("error-scope-missing"), ask(403, "POST", "/v1/packs/demo/apply", reader, new JsonObject()));
    }

    @Test
    public void contentOfTheServerIsSentOnce() throws Exception {
        Path jar = temporary.getRoot().toPath().resolve("craft.jar");
        Files.write(jar, ZipFiles.zip(Map.of("data/craft/worldgen/biome/marsh.json", "{}")));
        content.add(new ServerContent.Source(ServerContent.Kind.MOD, "craft", "Craft", "1.0", List.of(jar)));
        String token = pair(List.of(), IrisEditorScope.READ);
        JsonObject catalog = get(200, "/v1/catalog", token);
        assertEquals(unpacked(catalog).get("digest"), unpacked(get(200, "/v1/catalog", token)).get("digest"));
        JsonObject held = get(200, "/v1/catalog?have=" + catalog.get("sha256").getAsString(), token);
        assertFalse(held.has("data"));
        assertEquals("craft", unpacked(get(200, "/v1/mods", token)).getAsJsonArray("mods").get(0).getAsJsonObject().get("id").getAsString());
        JsonObject archive = get(200, "/v1/mods/craft", token);
        assertEquals("zip", archive.get("encoding").getAsString());
        assertEquals(Set.of("data/craft/worldgen/biome/marsh.json"), ZipFiles.read(Base64.getDecoder().decode(archive.get("data").getAsString())).keySet());
        assertEquals("not-found", code(get(404, "/v1/mods/other", token)));
        when(server.platform.land()).thenReturn(Optional.empty());
        assertEquals("internal", code(get(500, "/v1/land", token)));
        assertTrue(host.warnings.toString(), host.warnings.getLast().contains("Iris cannot read the land of this Minecraft version."));
    }

    @Test
    public void laterPiecesAskTheServerForNothing() throws Exception {
        String token = pair(List.of(), IrisEditorScope.READ);
        Random random = new Random(3);
        String noise = random.ints(500_000).mapToObj(Integer::toHexString).collect(Collectors.joining());
        Path jar = temporary.getRoot().toPath().resolve("craft.jar");
        Files.write(jar, ZipFiles.zip(Map.of("data/craft/worldgen/biome/marsh.json", "{\"name\":\"" + noise + "\"}")));
        content.add(new ServerContent.Source(ServerContent.Kind.MOD, "craft", "Craft", "1.0", List.of(jar)));
        server.items = random.ints(300_000).mapToObj(each -> "craft:" + Integer.toHexString(each)).toList();
        for (String path : List.of("/v1/mods/craft", "/v1/catalog")) {
            assertTrue(get(200, path, token).get("bytes").getAsInt() > EditorParts.PIECE);
            int before = asked.get() + server.reads.get();
            clock.pass(Duration.ofSeconds(30));
            get(200, path + "?at=" + EditorParts.PIECE, token);
            assertEquals(path, before, asked.get() + server.reads.get());
        }
    }

    @Test
    public void aChangeIsUploadedAppliedAndFollowed() throws Exception {
        String token = pair(List.of("demo"), IrisEditorScope.READ, IrisEditorScope.APPLY);
        byte[] biome = PlainPack.plains("Highlands").getBytes(StandardCharsets.UTF_8);
        String hash = EditorSnapshot.digest(biome);
        JsonObject upload = new JsonObject();
        upload.addProperty("archive", Base64.getEncoder().encodeToString(ZipFiles.zip(Map.of(hash, biome))));
        assertEquals("[\"" + hash + "\"]", ask(200, "POST", "/v1/uploads", token, upload).get("held").toString());
        JsonObject change = EditorBench.json("{'change':'Qm9hdHNBbmRDb2FzdHM','files':{'biomes/starter.json':'" + hash + "'}}");
        change.add("revision", get(200, "/v1/packs/demo", token).get("revision"));
        ask(202, "POST", "/v1/packs/demo/apply", token, change);
        EditorBench.until("the change is applied", () -> {
            try {
                // A pairing may ask 20 times a second.
                Thread.sleep(60);
                return get(200, "/v1/changes/Qm9hdHNBbmRDb2FzdHM", token).get("state").getAsString().equals("done");
            } catch (Exception failure) {
                throw new CompletionException(failure);
            }
        });
        assertEquals(get(200, "/v1/changes/Qm9hdHNBbmRDb2FzdHM", token).get("revision"), get(200, "/v1/packs/demo", token).get("revision"));
        assertTrue(PackValidationRegistry.get(demo.root).isLoadable());
        assertEquals("not-found", code(get(404, "/v1/changes/Unknown00000000001", token)));
    }

    @Test
    public void aPregenerationThatEndedIsNamedSo() throws Exception {
        String token = pair(List.of(), IrisEditorScope.READ, IrisEditorScope.PREGEN);
        assertEquals(EditorBench.fixture("error-finished"), ask(409, "POST", "/v1/pregen", token, EditorBench.fixture("pregen-request")));
        for (String body : List.of("{}", "{'job':'a1b2','action':'explode'}", "{'job':'a1b2','action':'pause','more':1}")) {
            assertEquals("invalid-request", code(ask(400, "POST", "/v1/pregen", token, EditorBench.json(body))));
        }
    }

    private EditorEventStream listen(String token, String query, EditorEventSink sink) {
        clock.pass(Duration.ofSeconds(1));
        return ways.handler.openEvents(new EditorRequest(EditorRequest.Transport.DIRECT, "GET", "/v1/events" + query, headers(token), Optional.empty()), sink).toCompletableFuture().join();
    }

    private static List<String> types(EditorBench.Sink sink) {
        return sink.frames.stream().map(frame -> frame.get("type").getAsString()).toList();
    }

    @Test
    public void aStreamTellsWhatChanges() throws Exception {
        String token = pair(List.of("pine-coast"), IrisEditorScope.READ, IrisEditorScope.MONITOR);
        EditorBench.Sink sink = new EditorBench.Sink();
        listen(token, "?pack=pine-coast", sink);
        EditorBench.until("the pack is read", () -> types(sink).contains("pack"));
        JsonObject first = sink.frames.getFirst();
        assertEquals("[\"pine-coast\"]", first.get("folders").toString());
        assertEquals(1, first.getAsJsonArray("packs").size());
        assertEquals("{\"busy\":false,\"studio\":false,\"pregen\":null}", first.get("monitor").toString());
        assertEquals(EditorBench.fixture("event-pack-first"), sink.frames.get(1));

        EditorBench.write(coast, "biomes/plains.json", "{\"name\":\"Wide Plains\"}");
        Files.delete(coast.root().resolve("biomes/a/b.json"));
        EditorBench.until("the change is told", () -> sink.frames.size() == 3);
        assertEquals(EditorBench.fixture("event-pack"), sink.frames.get(2));

        EditorBench.Sink later = new EditorBench.Sink();
        listen(token, "?pack=pine-coast", later);
        EditorBench.until("the stream opens", () -> !later.frames.isEmpty());
        assertEquals("a known state comes at once", EditorBench.fixture("event-pack").get("revision"), later.frames.getFirst().get("revision"));
        editor.close();
        assertEquals(EditorBench.fixture("event-closing"), sink.frames.getLast());
        assertTrue(sink.closed && later.closed);
    }

    @Test
    public void aStreamOfAPackNobodyReachesIsRefused() throws Exception {
        String token = pair(List.of("pine-coast"), IrisEditorScope.READ);
        EditorBench.Sink sink = new EditorBench.Sink();
        for (String query : List.of("?pack=demo", "?pack=missing")) {
            EditorResponse refused = listen(token, query, sink).response();
            assertEquals(403, refused.status());
            assertEquals("folder-denied", code(refused.body().orElseThrow().getAsJsonObject()));
        }
        EditorResponse missing = listen(pair(List.of(), IrisEditorScope.READ), "?pack=missing", sink).response();
        assertEquals(404, missing.status());
        assertEquals("not-found", code(missing.body().orElseThrow().getAsJsonObject()));
        assertEquals(List.of(), sink.frames);
    }

    @Test
    public void changedSettingsApplyWithoutARestart() throws Exception {
        link(List.of(), IrisEditorScope.READ);
        IrisSettings.settings.getEditor().port = 9900;
        IrisSettings.settings.getEditor().tokenDays = 3;
        followed();
        EditorBench.until("the listener moves", () -> ways.calls.contains("listen 9900"));
        assertEquals(3, editor.service().settings().tokenDays());
        IrisSettings.settings.getEditor().enabled = false;
        followed();
        EditorBench.until("the listener closes", () -> ways.calls.getLast().equals("closed") && ways.calls.stream().filter("closed"::equals).count() == 2);
        assertNotEquals("", editor.service().headline());
        editor.close();
        ways.calls.clear();
        IrisSettings.settings.getEditor().enabled = true;
        followed();
        Thread.sleep(50);
        assertEquals(List.of(), ways.calls);
    }

    private static void followed() {
        IrisSettings.installHotloadSnapshot(new Gson().toJson(IrisSettings.settings));
    }
}
