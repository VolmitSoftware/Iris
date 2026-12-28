package art.arcane.iris.studio.editor;

import art.arcane.volmlib.util.editor.EditorTokens;
import art.arcane.volmlib.util.editor.service.EditorError;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class EditorChangesTest {
    private static final String CHANGE = "Qm9hdHNBbmRDb2FzdHM";

    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final List<OpenStudios.Studio> open = new CopyOnWriteArrayList<>();
    private final List<PackManifest> written = new CopyOnWriteArrayList<>();
    private EditorBench.Desk desk;
    private EditorUploads uploads;
    private EditorChanges changes;
    private PlainPack pack;
    private EditorTokens.Token<IrisEditorScope> token;

    @Before
    public void prepare() throws IOException {
        Path folder = temporary.getRoot().toPath().toRealPath();
        pack = new PlainPack(Files.createDirectory(folder.resolve("packs")));
        desk = new EditorBench.Desk(folder);
        uploads = new EditorUploads(folder.resolve("uploads"), desk.clock);
        changes = new EditorChanges(desk.context, uploads, () -> open, written::add);
        token = desk.pair(List.of(), IrisEditorScope.READ, IrisEditorScope.APPLY);
    }

    @After
    public void release() {
        pack.close();
    }

    private String upload(String text) throws Exception {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        JsonObject piece = new JsonObject();
        piece.addProperty("sha256", EditorSnapshot.digest(bytes));
        piece.addProperty("bytes", bytes.length);
        piece.addProperty("at", 0);
        piece.addProperty("data", Base64.getEncoder().encodeToString(bytes));
        return uploads.take(token.id(), piece).getAsJsonArray("held").get(0).getAsString();
    }

    private JsonObject request(String change, String biome) throws Exception {
        JsonObject files = new JsonObject();
        files.addProperty("biomes/starter.json", upload(biome));
        JsonObject body = new JsonObject();
        body.addProperty("change", change);
        body.addProperty("revision", PackReader.fresh(pack.source).revision());
        body.add("files", files);
        return body;
    }

    private JsonObject ended(String change) throws Exception {
        EditorBench.until(change + " ends", () -> List.of("done", "refused").contains(state(change).get("state").getAsString()));
        return state(change);
    }

    private JsonObject state(String change) {
        try {
            return changes.state(token, change);
        } catch (EditorError refused) {
            throw new AssertionError(refused);
        }
    }

    private static JsonObject fixture(String name) throws IOException {
        JsonObject expected = EditorBench.fixture("change-" + name);
        expected.addProperty("pack", "demo");
        return expected;
    }

    private EditorError refused(JsonObject body) {
        return assertThrows(body.toString(), EditorError.class, () -> changes.submit(token, pack.source, body));
    }

    @Test
    public void aChangeSaysHowFarItIs() throws Exception {
        CompletableFuture<Void> reload = new CompletableFuture<>();
        open.add(new OpenStudios.Studio(pack.root, () -> reload));
        changes.submit(token, pack.source, request(CHANGE, PlainPack.plains("Highlands")));
        EditorBench.until("the studio reloads", () -> state(CHANGE).get("state").getAsString().equals("reloading"));
        assertEquals(fixture("reloading"), state(CHANGE));

        JsonObject second = request("SecondChange0001", PlainPack.plains("Lowlands"));
        JsonObject waiting = fixture("waiting");
        waiting.addProperty("change", "SecondChange0001");
        assertEquals(waiting, changes.submit(token, pack.source, second));

        reload.complete(null);
        JsonObject done = ended(CHANGE);
        assertTrue(Files.isDirectory(pack.root.resolveSibling(".backups").resolve(done.get("backup").getAsString())));
        JsonObject expected = fixture("done-reloaded");
        expected.add("backup", done.get("backup"));
        expected.addProperty("revision", written.getFirst().revision());
        assertEquals(expected, done);

        assertEquals("done", ended("SecondChange0001").get("state").getAsString());
        assertTrue(Files.readString(pack.root.resolve("biomes/starter.json")).contains("Lowlands"));
        assertEquals(PackReader.fresh(pack.source), written.getLast());
        assertEquals("Cooper's editor applied 1 file to demo (backup " + done.get("backup").getAsString() + ")", desk.host.notices.getFirst());
        assertEquals(desk.host.notices, desk.host.logs);
    }

    @Test
    public void theSameChangeIsAppliedOnce() throws Exception {
        JsonObject body = request(CHANGE, PlainPack.plains("Highlands"));
        changes.submit(token, pack.source, body);
        JsonObject done = ended(CHANGE);
        assertFalse(done.has("hotload"));
        assertEquals(done, changes.submit(token, pack.source, body));
        assertEquals(1, written.size());
        EditorSnapshot other = new EditorSnapshot(pack.root.resolveSibling("other"), "other");
        assertEquals(EditorError.Code.INVALID_REQUEST, assertThrows(EditorError.class, () -> changes.submit(token, other, body)).code());
    }

    @Test
    public void aRefusedChangeSaysWhy() throws Exception {
        JsonObject stale = request(CHANGE, PlainPack.plains("Highlands"));
        PlainPack.write(pack.root, "generators/flat.json", "{ \"seed\": 311 }");
        changes.submit(token, pack.source, stale);
        JsonObject conflict = fixture("refused-conflict");
        conflict.getAsJsonObject("error").addProperty("revision", PackReader.fresh(pack.source).revision());
        assertEquals(conflict, ended(CHANGE));

        JsonObject speaking = request("SpeakingChange01", PlainPack.speaking("Highlands"));
        changes.submit(token, pack.source, speaking);
        JsonObject commands = fixture("refused-commands");
        commands.addProperty("change", "SpeakingChange01");
        commands.getAsJsonObject("error").getAsJsonArray("files").set(0, new JsonPrimitive("biomes/starter.json"));
        assertEquals(commands, ended("SpeakingChange01"));

        JsonObject missing = request("MissingUpload001", PlainPack.plains("Highlands"));
        String hash = missing.getAsJsonObject("files").get("biomes/starter.json").getAsString();
        uploads.ended(token.id());
        changes.submit(token, pack.source, missing);
        JsonObject expected = fixture("refused-missing");
        expected.addProperty("change", "MissingUpload001");
        expected.getAsJsonObject("error").getAsJsonArray("missing").set(0, new JsonPrimitive(hash));
        assertEquals(expected, ended("MissingUpload001"));
        assertEquals(List.of(), written);
        assertEquals(List.of(), desk.host.notices);
    }

    @Test
    public void aPairingThatEndsWhileItsChangeWaitsWritesNothing() throws Exception {
        CompletableFuture<Void> reload = new CompletableFuture<>();
        open.add(new OpenStudios.Studio(pack.root, () -> reload));
        changes.submit(token, pack.source, request(CHANGE, PlainPack.plains("Highlands")));
        EditorBench.until("the studio reloads", () -> state(CHANGE).get("state").getAsString().equals("reloading"));
        changes.submit(token, pack.source, request("SecondChange0001", PlainPack.plains("Lowlands")));
        desk.context.tokens().revoke(token.id());
        reload.complete(null);
        assertEquals("token-revoked", ended("SecondChange0001").getAsJsonObject("error").get("code").getAsString());
        assertTrue(Files.readString(pack.root.resolve("biomes/starter.json")).contains("Highlands"));
    }

    @Test
    public void changesThatWaitWhenTheEditorClosesAreRefused() throws Exception {
        CompletableFuture<Void> reload = new CompletableFuture<>();
        open.add(new OpenStudios.Studio(pack.root, () -> reload));
        changes.submit(token, pack.source, request(CHANGE, PlainPack.plains("Highlands")));
        EditorBench.until("the studio reloads", () -> state(CHANGE).get("state").getAsString().equals("reloading"));
        changes.submit(token, pack.source, request("SecondChange0001", PlainPack.plains("Lowlands")));
        changes.close();
        reload.complete(null);
        assertEquals("done", ended(CHANGE).get("state").getAsString());
        assertEquals("busy", ended("SecondChange0001").getAsJsonObject("error").get("code").getAsString());
        assertEquals(EditorError.Code.BUSY, refused(request("LaterChange00001", PlainPack.plains("Later"))).code());
    }

    @Test
    public void closingWaitsForAChangeThatIsWritten() throws Exception {
        CountDownLatch writing = new CountDownLatch(1);
        CountDownLatch goOn = new CountDownLatch(1);
        changes = new EditorChanges(desk.context, uploads, () -> {
            writing.countDown();
            try {
                goOn.await();
            } catch (InterruptedException interrupted) {
                throw new AssertionError(interrupted);
            }
            return List.of();
        }, written::add);
        changes.submit(token, pack.source, request(CHANGE, PlainPack.plains("Highlands")));
        assertTrue(writing.await(20, TimeUnit.SECONDS));
        Thread closing = Thread.ofPlatform().start(changes::close);
        EditorBench.until("closing waits", () -> closing.getState() == Thread.State.TIMED_WAITING || !closing.isAlive());
        assertTrue(closing.isAlive());
        assertEquals("writing", state(CHANGE).get("state").getAsString());
        goOn.countDown();
        closing.join(20_000);
        assertEquals("a change that has not ended by then is taken back", "busy", state(CHANGE).getAsJsonObject("error").get("code").getAsString());
        assertTrue(Files.readString(pack.root.resolve("biomes/starter.json")).contains("Starter"));
        assertEquals(List.of(), written);
    }

    @Test
    public void aStateIsForThosePairedWithThePack() throws Exception {
        changes.submit(token, pack.source, request(CHANGE, PlainPack.plains("Highlands")));
        ended(CHANGE);
        assertEquals("done", changes.state(desk.pair(List.of("demo"), IrisEditorScope.APPLY), CHANGE).get("state").getAsString());
        EditorTokens.Token<IrisEditorScope> elsewhere = desk.pair(List.of("overworld"), IrisEditorScope.APPLY);
        EditorError denied = assertThrows(EditorError.class, () -> changes.state(elsewhere, CHANGE));
        assertEquals(EditorError.Code.FOLDER_DENIED, denied.code());
        assertEquals("{\"folders\":[\"overworld\"]}", denied.extra().toString());
        assertEquals(EditorError.Code.NOT_FOUND, assertThrows(EditorError.class, () -> changes.state(token, "UnknownChange0001")).code());
    }

    @Test
    public void anEndIsKnownForAnHour() throws Exception {
        changes.submit(token, pack.source, request(CHANGE, PlainPack.plains("Highlands")));
        ended(CHANGE);
        desk.clock.pass(EditorChanges.KEEP);
        changes.sweep();
        assertEquals("done", state(CHANGE).get("state").getAsString());
        desk.clock.pass(Duration.ofSeconds(1));
        changes.sweep();
        assertEquals(EditorError.Code.NOT_FOUND, assertThrows(EditorError.class, () -> changes.state(token, CHANGE)).code());
    }

    @Test
    public void onlySoManyChangesWait() throws Exception {
        CompletableFuture<Void> reload = new CompletableFuture<>();
        open.add(new OpenStudios.Studio(pack.root, () -> reload));
        changes.submit(token, pack.source, request(CHANGE, PlainPack.plains("Highlands")));
        EditorBench.until("the studio reloads", () -> state(CHANGE).get("state").getAsString().equals("reloading"));
        List<String> waiting = new ArrayList<>();
        for (int index = 1; index < EditorChanges.LIMIT; index++) {
            JsonObject body = EditorBench.json("{'revision':'" + "a".repeat(64) + "','files':{'biomes/unused.json':null}}");
            body.addProperty("change", "WaitingChange%04d".formatted(index));
            waiting.add(changes.submit(token, pack.source, body).get("change").getAsString());
        }
        JsonObject body = EditorBench.json("{'change':'TooManyChanges01','revision':'" + "a".repeat(64) + "','files':{'biomes/unused.json':null}}");
        assertEquals(EditorError.Code.BUSY, refused(body).code());
        reload.complete(null);
        for (String change : waiting) {
            assertEquals("conflict", ended(change).getAsJsonObject("error").get("code").getAsString());
        }
        assertEquals("the oldest end gives way", "waiting", changes.submit(token, pack.source, body).get("state").getAsString());
        assertEquals(EditorError.Code.NOT_FOUND, assertThrows(EditorError.class, () -> changes.state(token, CHANGE)).code());
    }

    @Test
    public void aFileOfThePackCanChangeWhateverItsName() throws Exception {
        Path odd = pack.root.resolve("biomes/Cute Cliffs+.json");
        Files.writeString(odd, PlainPack.plains("Cliffs"));
        JsonObject body = request(CHANGE, PlainPack.plains("Highlands"));
        body.getAsJsonObject("files").addProperty("biomes/Cute Cliffs+.json", upload(PlainPack.plains("Cute")));
        changes.submit(token, pack.source, body);
        assertEquals("done", ended(CHANGE).get("state").getAsString());
        assertEquals(PlainPack.plains("Cute"), Files.readString(odd));

        JsonObject gone = request("RemovedChange001", PlainPack.plains("Highlands"));
        gone.getAsJsonObject("files").add("biomes/Cute Cliffs+.json", JsonNull.INSTANCE);
        changes.submit(token, pack.source, gone);
        assertEquals("done", ended("RemovedChange001").get("state").getAsString());
        assertFalse(Files.exists(odd));

        gone.addProperty("change", "CreatedChange001");
        assertEquals("a new file has a plain name", EditorError.Code.INVALID_REQUEST, refused(gone).code());
    }

    @Test
    public void malformedChangesAreRefused() throws Exception {
        JsonObject good = request(CHANGE, PlainPack.plains("Highlands"));
        String hash = "a".repeat(64);
        for (Map.Entry<String, String> wrong : Map.of("change", "'short'", "revision", "'abc'", "files", "{}", "more", "1").entrySet()) {
            JsonObject body = good.deepCopy();
            body.add(wrong.getKey(), EditorBench.json("{'x':" + wrong.getValue() + "}").get("x"));
            assertEquals(EditorError.Code.INVALID_REQUEST, refused(body).code());
        }
        for (String path : List.of("../other/biomes/a.json", "biomes/../../a.json", "/biomes/a.json", "biomes//a.json", "notes.txt", "a.json", "biomes/A.json", "biomes/a.JSON", "biomes/.a.json",
                "biomes/service-account.json", "plugins/a.json", "objects/a.json", "images/a.iob", "dimensions/other.json", "biomes\\a.json", "a/".repeat(260) + "a.json")) {
            JsonObject body = good.deepCopy();
            JsonObject files = new JsonObject();
            files.addProperty(path, hash);
            body.add("files", files);
            assertEquals(path, EditorError.Code.INVALID_REQUEST, refused(body).code());
        }
        JsonObject body = good.deepCopy();
        body.getAsJsonObject("files").add("dimensions/demo.json", JsonNull.INSTANCE);
        assertEquals("a pack keeps its dimension", EditorError.Code.INVALID_REQUEST, refused(body).code());
        JsonObject number = good.deepCopy();
        number.getAsJsonObject("files").addProperty("biomes/starter.json", 4);
        assertEquals(EditorError.Code.INVALID_REQUEST, refused(number).code());
    }
}
