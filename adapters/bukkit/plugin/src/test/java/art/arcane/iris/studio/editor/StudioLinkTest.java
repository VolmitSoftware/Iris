package art.arcane.iris.studio.editor;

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
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipInputStream;

import static org.junit.Assert.*;

public class StudioLinkTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private Path workspace;
    private EditorSnapshot snapshot;
    private StudioLink link;
    private Instant now = Instant.EPOCH;

    @Before public void prepare() throws IOException {
        workspace = temporary.getRoot().toPath();
        write("dimensions/demo.json", "{}");
        snapshot = EditorSnapshot.select(workspace, "demo");
        link = new StudioLink(snapshot, new Clock() {
            public ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
            public Instant instant() { return now; }
        });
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
}
