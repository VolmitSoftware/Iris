package art.arcane.iris.studio.editor;

import art.arcane.iris.BuildConstants;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.volmlib.util.editor.transport.EditorRequest;
import art.arcane.volmlib.util.editor.transport.EditorResponse;
import com.google.gson.JsonObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipInputStream;

import static org.junit.Assert.*;

public class StudioLinkTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private static final StudioAddress LOOPBACK = StudioAddress.from(new IrisSettings.IrisSettingsStudioEditor());
    private Path workspace;
    private EditorSnapshot snapshot;
    private StudioLink link;
    private Instant now = Instant.EPOCH;
    private final Clock clock = new Clock() {
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        public Instant instant() { return now; }
    };
    private final CatalogPlatform server = new CatalogPlatform();
    private final StudioCatalog catalog = new StudioCatalog(() -> server.platform, clock);
    private final List<OpenStudios.Studio> open = new ArrayList<>();
    private final List<ServerContent.Source> installed = new ArrayList<>();
    private final StudioMods mods = new StudioMods(() -> installed, () -> server.platform, clock);

    @Before public void prepare() throws IOException {
        workspace = temporary.getRoot().toPath();
        write("dimensions/demo.json", "{}");
        snapshot = EditorSnapshot.select(workspace, "demo");
        link = new StudioLink(snapshot, clock, StudioLink.Access.READ, LOOPBACK, catalog, mods, () -> open);
    }

    private void write(String name, String text) throws IOException {
        var file = workspace.resolve("demo").resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private EditorResponse call(String method, String path, Map<String,String> headers, JsonObject body) {
        return link.handle(new EditorRequest(EditorRequest.Transport.DIRECT, method, path, headers,
                Optional.ofNullable(body))).toCompletableFuture().join();
    }

    private JsonObject code() {
        var code = link.pairing(1234);
        assertEquals("http://127.0.0.1:1234", code.directUrl().orElseThrow());
        assertTrue(code.relayUrl().isEmpty());
        var json = new JsonObject();
        json.addProperty("tokenId", code.tokenId());
        json.addProperty("secret", code.secret());
        return json;
    }

    @Test public void grantIsSingleUseAndExpires() {
        var body = code();
        var origin = Map.of("Origin", "null");
        assertEquals(204, call("OPTIONS","/v1/project",origin,null).status());
        assertEquals(401, call("GET","/v1/project",origin,null).status());
        assertEquals(401, call("POST","/v1/pair",origin,new JsonObject()).status());
        var response = call("POST","/v1/pair",origin,body);
        assertEquals(200, response.status());
        assertEquals("null",response.headers().get("Access-Control-Allow-Origin"));
        assertEquals(BuildConstants.VERSION, response.body().orElseThrow().getAsJsonObject().get("version").getAsString());
        assertEquals(410, call("POST","/v1/pair",origin,body).status());
        var token = response.body().orElseThrow().getAsJsonObject().get("token").getAsString();
        var auth = Map.of("authorization", "Bearer " + token);
        assertEquals(200, call("GET","/v1/project",auth,null).status());
        assertEquals(404, call("POST","/v1/project",auth,body).status());
        now = now.plusSeconds(3600);
        assertEquals(401, call("GET","/v1/project",auth,null).status());
    }

    @Test public void refusesOtherOriginsRelaysAndStaleCodes() {
        var body = code();
        assertEquals(403, call("POST","/v1/pair", Map.of("Origin","https://other.invalid"),body).status());
        var relay = new EditorRequest(EditorRequest.Transport.RELAY,"POST","/v1/pair",Map.of(),Optional.of(body));
        assertEquals(403,link.handle(relay).toCompletableFuture().join().status());
        now = now.plusSeconds(600);
        assertEquals(410, call("POST","/v1/pair", Map.of(),body).status());
    }

    @Test public void closingRevokesAccess() {
        var body = code();
        link.close();
        assertEquals(410, call("POST","/v1/pair", Map.of(),body).status());
        assertThrows(IllegalStateException.class, () -> link.pairing(1234));
    }

    @Test public void onlyAuthoringFilesEnterRevision() throws IOException {
        write("biomes/ridge.json","{}");
        write("objects/oak.iob","tree");
        var result = snapshot.read();
        write(".git/config","private");
        write("biomes/.tmp/a.json","private");
        write("biomes/service-account.json","private");
        write("objects/secret.json","private");
        write("plugins/other.json","private");
        assertEquals(result,snapshot.read());
        var bytes = Base64.getDecoder().decode(result.get("archive").getAsString());
        assertEquals(EditorSnapshot.digest(bytes),result.get("revision").getAsString());
        var names = new ArrayList<String>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (var item = zip.getNextEntry(); item != null; item = zip.getNextEntry()) names.add(item.getName());
        }
        assertEquals(java.util.List.of("demo/biomes/ridge.json","demo/dimensions/demo.json","demo/objects/oak.iob"),names);
        write("biomes/ridge.json","{ }");
        assertNotEquals(result.get("revision"),snapshot.read().get("revision"));
    }

    @Test public void rejectLinksAndMissingPacks() throws IOException {
        assertThrows(IOException.class, () -> EditorSnapshot.select(workspace, "../demo"));
        assertThrows(IOException.class, () -> EditorSnapshot.select(workspace, "unknown"));
        Files.createSymbolicLink(snapshot.root().resolve("dimensions/other.json"),workspace.resolve("outside"));
        assertThrows(IOException.class, snapshot::read);
    }

    @Test public void readGrantCannotApplyAndAnonymousStatusIsRefused() {
        var response = call("POST","/v1/pair",Map.of(),code());
        var token = response.body().orElseThrow().getAsJsonObject().get("token").getAsString();
        var auth = Map.of("authorization", "Bearer " + token);
        assertEquals(403, call("POST","/v1/apply",auth,new JsonObject()).status());
        assertEquals(401, call("GET","/v1/status",Map.of(),null).status());
        assertFalse(link.admit(new EditorRequest(EditorRequest.Transport.DIRECT, "POST",
                "/v1/apply", auth, Optional.empty())).authenticated());
    }

    @Test public void statusTellsWhetherAStudioWorldIsOpen() {
        Map<String,String> auth = pair(StudioLink.Access.READ);
        assertFalse(call("GET","/v1/status",auth,null).body().orElseThrow().getAsJsonObject().get("studio").getAsBoolean());
        open.add(new OpenStudios.Studio(snapshot.root(), () -> CompletableFuture.completedFuture(null)));
        assertTrue(call("GET","/v1/status",auth,null).body().orElseThrow().getAsJsonObject().get("studio").getAsBoolean());
    }

    @Test public void onlyExplicitGrantAdmitsLargerChangeSets() {
        link = new StudioLink(snapshot, Clock.systemUTC(), new StudioLink.Access(true, false), LOOPBACK, catalog, mods, () -> open);
        assertEquals(java.util.List.of("read","apply"),link.pairing(1234).scopes());
        var doc = call("POST","/v1/pair",Map.of(),code()).body().orElseThrow().getAsJsonObject();
        assertTrue(doc.get("apply").getAsBoolean());
        var auth = Map.of("authorization", "Bearer " + doc.get("token").getAsString());
        var head = new EditorRequest(EditorRequest.Transport.DIRECT, "POST","/v1/apply",auth,Optional.empty());
        assertTrue(link.admit(head).authenticated());
        link.close();
        assertFalse(link.admit(head).authenticated());
    }

    @Test public void draftChangesNeverWriteToSourceDuringStaging() throws IOException {
        write("regions/old.json","{}");
        write(".git/config","keep");
        var staged = temporary.newFolder().toPath();
        var changes = new JsonObject();
        changes.addProperty("biomes/highlands/field.json", "e30=");
        changes.add("regions/old.json", com.google.gson.JsonNull.INSTANCE);
        EditorApply.stage(snapshot,staged,changes);
        assertEquals("keep",Files.readString(staged.resolve(".git/config")));
        assertEquals("{}",Files.readString(staged.resolve("biomes/highlands/field.json")));
        assertFalse(Files.exists(staged.resolve("regions/old.json")));
        assertTrue(Files.exists(snapshot.root().resolve("regions/old.json")));
        assertFalse(Files.exists(snapshot.root().resolve("biomes/highlands/field.json")));
    }

    @Test public void rejectsNonAuthoringTargetsAndInvalidDocuments() throws IOException {
        for (String name : java.util.List.of("../biomes/cold.json", "biomes/../x.json", ".git/config",
                "dimensions/second.json", "biomes/service-account.json", "objects/file.json", "plugins/test.json")) {
            var change = new JsonObject();
            change.addProperty(name, "e30=");
            assertThrows(EditorApply.Invalid.class, () -> EditorApply.stage(snapshot,temporary.newFolder().toPath(),change));
        }
        var edit = new JsonObject();
        edit.add("dimensions/demo.json", com.google.gson.JsonNull.INSTANCE);
        assertThrows(EditorApply.Invalid.class, () -> EditorApply.stage(snapshot,temporary.newFolder().toPath(),edit));
        edit.addProperty("dimensions/demo.json", "W10=");
        assertThrows(EditorApply.Invalid.class, () -> EditorApply.stage(snapshot,temporary.newFolder().toPath(),edit));
    }

    private Map<String,String> pair(StudioLink.Access access) {
        link = new StudioLink(snapshot, Clock.systemUTC(), access, LOOPBACK, catalog, mods, () -> open);
        var doc = call("POST","/v1/pair",Map.of(),code()).body().orElseThrow().getAsJsonObject();
        assertEquals(access.pregen(),doc.get("pregen").getAsBoolean());
        return Map.of("authorization", "Bearer " + doc.get("token").getAsString());
    }

    private static JsonObject control(String job, String action) {
        var doc = new JsonObject();
        doc.addProperty("job",job);
        doc.addProperty("action",action);
        return doc;
    }

    @Test public void pregenControlNeedsItsOwnGrantAndTheRunningJob() {
        assertEquals(401,call("POST","/v1/pregen",Map.of(),control("a","pause")).status());
        assertEquals(403,call("POST","/v1/pregen",pair(StudioLink.Access.READ),control("a","pause")).status());
        assertEquals(403,call("POST","/v1/pregen",pair(new StudioLink.Access(true,false)),control("a","cancel")).status());
        var auth = pair(new StudioLink.Access(false,true));
        assertEquals(java.util.List.of("read","pregen"),new StudioLink.Access(false,true).scopes());
        assertEquals(403,call("POST","/v1/apply",auth,new JsonObject()).status());
        assertEquals(422,call("POST","/v1/pregen",auth,new JsonObject()).status());
        assertEquals(422,call("POST","/v1/pregen",auth,control("a","restart")).status());
        assertEquals(409,call("POST","/v1/pregen",auth,control("a","pause")).status());
        link.close();
        assertEquals(401,call("POST","/v1/pregen",auth,control("a","pause")).status());
    }

    @Test public void remoteCodesCarryTheAdvertisedAddress() {
        var settings = new IrisSettings.IrisSettingsStudioEditor();
        settings.advertisedUrl = "https://studio.example.net/";
        settings.port = 9797;
        link = new StudioLink(snapshot, Clock.systemUTC(), StudioLink.Access.READ, StudioAddress.from(settings), catalog, mods, () -> open);
        assertEquals("https://studio.example.net",link.pairing(9797).directUrl().orElseThrow());
    }

    private Map<String,String> with(Map<String,String> auth, String name, String value) {
        Map<String,String> headers = new HashMap<>(auth);
        headers.put(name, value);
        return headers;
    }

    @Test public void catalogNeedsTheBearerOfThisPairing() {
        assertEquals(401, call("GET","/v1/catalog",Map.of(),null).status());
        assertEquals(401, call("GET","/v1/catalog",Map.of("Authorization","Bearer irs_other"),null).status());
        assertEquals(0, server.reads.get());
        Map<String,String> auth = pair(StudioLink.Access.READ);
        assertEquals(200, call("GET","/v1/catalog",auth,null).status());
        assertEquals(404, call("POST","/v1/catalog",auth,new JsonObject()).status());
        link.close();
        assertEquals(401, call("GET","/v1/catalog",auth,null).status());
    }

    @Test public void catalogIsWithheldWhenThePairingEndsDuringTheRead() {
        Map<String,String> auth = pair(StudioLink.Access.READ);
        server.hold = true;
        CompletableFuture<EditorResponse> answer = link.handle(new EditorRequest(EditorRequest.Transport.DIRECT,"GET","/v1/catalog",
                auth,Optional.empty())).toCompletableFuture();
        assertFalse(answer.isDone());
        link.close();
        server.run(server.held);
        EditorResponse refused = answer.join();
        assertEquals(401, refused.status());
        assertFalse(refused.body().orElseThrow().toString().contains("minecraft:stick"));
    }

    @Test public void readGrantReceivesTheIdsOfTheServerAndNothingElse() {
        EditorResponse response = call("GET","/v1/catalog",pair(StudioLink.Access.READ),null);
        JsonObject catalog = response.body().orElseThrow().getAsJsonObject();
        assertEquals(java.util.List.of("version","minecraft","digest","registries","providers","incompleteBlocks"),java.util.List.copyOf(catalog.keySet()));
        assertEquals(BuildConstants.VERSION,catalog.get("version").getAsString());
        assertEquals("26.4.1",catalog.get("minecraft").getAsString());
        assertEquals(java.util.List.of("block","item","entity_type","mob_effect","attribute","particle_type","sound_event",
                "enchantment","loot_table","dimension_type","worldgen/biome","worldgen/structure","worldgen/structure_set",
                "worldgen/template_pool","worldgen/placed_feature","tags/block","tags/worldgen/biome"),
                java.util.List.copyOf(catalog.getAsJsonObject("registries").keySet()));
        assertEquals("[\"craft:ruby\",\"minecraft:stick\"]",catalog.getAsJsonObject("registries").get("item").toString());
        assertEquals("{\"special-entity\":[\"mobs:king\",\"mobs:queen\"],\"terrain-transform\":{\"test:ridge\":[\"1\",\"2\"]}}",catalog.get("providers").toString());
    }

    @Test public void catalogAnswersAllowedOriginsOnly() {
        Map<String,String> auth = pair(StudioLink.Access.READ);
        EditorResponse response = call("GET","/v1/catalog",with(auth,"Origin","https://iris.volmitsoftware.com"),null);
        assertEquals(200, response.status());
        assertEquals("https://iris.volmitsoftware.com",response.headers().get("Access-Control-Allow-Origin"));
        assertEquals("true",call("OPTIONS","/v1/catalog",Map.of("Origin","null"),null).headers().get("Access-Control-Allow-Private-Network"));
        assertEquals("null",call("GET","/v1/catalog",Map.of("Origin","null"),null).headers().get("Access-Control-Allow-Origin"));
        assertEquals(403, call("GET","/v1/catalog",with(auth,"Origin","https://other.invalid"),null).status());
    }

    @Test public void catalogIsCompressedOnlyForClientsThatAcceptIt() {
        Map<String,String> auth = pair(StudioLink.Access.READ);
        Map<String,String> browser = with(with(auth,"Origin","null"),"Accept-Encoding","br;q=1.0, gzip, deflate");
        assertEquals("gzip",call("GET","/v1/catalog",browser,null).headers().get("Content-Encoding"));
        assertEquals("null",call("GET","/v1/catalog",browser,null).headers().get("Access-Control-Allow-Origin"));
        assertFalse(call("GET","/v1/catalog",auth,null).headers().containsKey("Content-Encoding"));
        assertFalse(call("GET","/v1/catalog",with(auth,"Accept-Encoding","gzip;q=0, br"),null).headers().containsKey("Content-Encoding"));
        assertFalse(call("GET","/v1/status",Map.of("Accept-Encoding","gzip"),null).headers().containsKey("Content-Encoding"));
    }

    @Test public void unreadableRegistriesAnswerUnavailableAndRecover() {
        Map<String,String> auth = pair(StudioLink.Access.READ);
        server.failure = new IllegalStateException("registries are not loaded");
        EditorResponse refused = call("GET","/v1/catalog",auth,null);
        assertEquals(503, refused.status());
        assertFalse(refused.body().orElseThrow().toString().contains("not loaded"));
        server.failure = null;
        assertEquals(200, call("GET","/v1/catalog",auth,null).status());
    }

    private void install(String id, byte[] jar) throws IOException {
        Path file = Files.write(temporary.newFolder().toPath().resolve(id + ".jar"), jar);
        installed.add(new ServerContent.Source(ServerContent.Kind.MOD, id, id, "1.0", List.of(file)));
    }

    @Test public void aReadGrantReceivesTheModsAndTheirFiles() throws IOException {
        install("craft", ZipFiles.zip(Map.of("data/craft/worldgen/biome/marsh.json", "{}")));
        Map<String,String> auth = pair(StudioLink.Access.READ);

        EditorResponse list = call("GET","/v1/mods",with(auth,"Accept-Encoding","gzip"),null);
        assertEquals(200, list.status());
        assertEquals("gzip", list.headers().get("Content-Encoding"));
        JsonObject body = list.body().orElseThrow().getAsJsonObject();
        assertEquals("craft", body.getAsJsonArray("mods").get(0).getAsJsonObject().get("id").getAsString());

        EditorResponse files = call("GET","/v1/mods/craft",with(auth,"Origin","null"),null);
        assertEquals(200, files.status());
        assertEquals("null", files.headers().get("Access-Control-Allow-Origin"));
        assertEquals("craft", files.body().orElseThrow().getAsJsonObject().get("id").getAsString());
    }

    @Test public void modsNeedAPairingAndAnIdOfTheList() throws IOException {
        install("craft", ZipFiles.zip(Map.of("data/craft/worldgen/biome/marsh.json", "{}")));
        assertEquals(401, call("GET","/v1/mods",Map.of(),null).status());
        assertEquals(401, call("GET","/v1/mods/craft",Map.of("Authorization","Bearer irs_other"),null).status());
        Map<String,String> auth = pair(StudioLink.Access.READ);
        for (String path : List.of("/v1/mods/", "/v1/mods/other", "/v1/mods/../project", "/v1/mods/craft/files")) {
            assertEquals(path, 404, call("GET",path,auth,null).status());
        }
        assertEquals(404, call("POST","/v1/mods",auth,new JsonObject()).status());
        assertEquals(403, call("GET","/v1/mods",with(auth,"Origin","https://other.invalid"),null).status());
        link.close();
        assertEquals(401, call("GET","/v1/mods/craft",auth,null).status());
    }

    @Test public void aModBeyondTheLimitsNamesTheOtherWay() throws IOException {
        byte[] noise = new byte[LinkArchive.MAX_ARCHIVE + 1024];
        new java.util.Random(4).nextBytes(noise);
        install("huge", ZipFiles.zip(Map.of("data/huge/worldgen/biome/marsh.json", "{}", "data/huge/structure/city.nbt", noise)));

        EditorResponse refused = call("GET","/v1/mods/huge",pair(StudioLink.Access.READ),null);

        assertEquals(409, refused.status());
        assertTrue(refused.body().orElseThrow().toString().contains("Add the file in Studio."));
    }
}
