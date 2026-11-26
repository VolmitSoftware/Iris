/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.studio.remote;

import art.arcane.volmlib.util.editor.EditorIdentity;
import art.arcane.volmlib.util.editor.EditorTokens;
import art.arcane.volmlib.util.editor.transport.EditorRequest;
import art.arcane.volmlib.util.editor.transport.EditorResponse;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RemoteGatewayTest {
    private static final String CHALLENGE = "Q2hhbGxlbmdlQ2hhbGxlbmdlQ2hhbGxlbmdlQ2hhbGw";
    private static final byte[] ED25519_KEY_PREFIX = HexFormat.of().parseHex("302a300506032b6570032100");

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private EditorIdentity identity;
    private Path tokenFile;
    private EditorTokens<String> tokens;
    private RemoteGateway gateway;

    @Before
    public void createGateway() throws Exception {
        identity = EditorIdentity.generate();
        tokenFile = folder.getRoot().toPath().resolve(StudioLink.TOKENS_FILE);
        tokens = tokenStore();
        gateway = new RemoteGateway(identity, tokens);
    }

    @Test
    public void helloOnTheListenerSignsTheChallengeWithTheServerKey() throws Exception {
        EditorResponse hello = answer(request("GET", "/v1/hello", Map.of("X-Iris-Challenge", CHALLENGE), Optional.empty()));

        assertEquals(200, hello.status());
        assertEquals(identity.serverKey(), hello.headers().get("X-Iris-Server-Key"));
        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(serverKey());
        verifier.update(("iris-editor-proof/1 " + CHALLENGE).getBytes(StandardCharsets.UTF_8));
        assertTrue(verifier.verify(Base64.getUrlDecoder().decode(hello.headers().get("X-Iris-Proof"))));
    }

    @Test
    public void aPairedTokenOpensTheStudioAndSurvivesARestart() throws Exception {
        String token = pairedToken();

        assertEquals(200, answer(request("GET", "/v1/worlds", bearer(token), Optional.empty())).status());
        RemoteGateway restarted = new RemoteGateway(identity, tokenStore());
        assertEquals(200, restarted.handle(request("GET", "/v1/worlds", bearer(token), Optional.empty())).toCompletableFuture().get().status());
    }

    @Test
    public void aPairingCodeWorksOnce() throws Exception {
        EditorTokens.Pairing<String> pairing = tokens.pair(grant());
        JsonObject body = pairBody(pairing);

        assertEquals(200, answer(request("POST", "/v1/pair", Map.of(), Optional.of(body))).status());
        assertEquals(401, answer(request("POST", "/v1/pair", Map.of(), Optional.of(body))).status());
    }

    @Test
    public void studioRoutesNeedAToken() throws Exception {
        assertEquals(401, answer(request("GET", "/v1/worlds", Map.of(), Optional.empty())).status());
        assertEquals(401, answer(request("GET", "/v1/worlds/world/tile?x=0", bearer("iris_tok_unknown0.secret"), Optional.empty())).status());
        assertTrue(gateway.admit(request("GET", "/v1/worlds", Map.of(), Optional.empty())).refusal().isPresent());
    }

    @Test
    public void aWorldWithoutAnOpenStudioIsNotFound() throws Exception {
        EditorResponse missing = answer(request("GET", "/v1/worlds/nowhere/world", bearer(pairedToken()), Optional.empty()));

        assertEquals(404, missing.status());
    }

    private String pairedToken() throws Exception {
        EditorResponse paired = answer(request("POST", "/v1/pair", Map.of(), Optional.of(pairBody(tokens.pair(grant())))));
        assertEquals(200, paired.status());
        JsonObject body = paired.body().orElseThrow().getAsJsonObject();
        assertEquals(identity.fingerprint(), body.get("fingerprint").getAsString());
        return body.get("token").getAsString();
    }

    private EditorTokens<String> tokenStore() throws Exception {
        return new EditorTokens<>(StudioLink.PRODUCT, tokenFile, StudioLink.TOKENS_FILE, new StudioTokenFormat(), StudioLink.DURABLE_WRITE,
                Clock.systemUTC(), line -> {
        });
    }

    private static EditorTokens.Grant<String> grant() {
        return new EditorTokens.Grant<>("tester", Optional.empty(), List.of(StudioLink.STUDIO_SCOPE), List.of(), Duration.ofDays(1));
    }

    private static JsonObject pairBody(EditorTokens.Pairing<String> pairing) {
        JsonObject body = new JsonObject();
        body.addProperty("tokenId", pairing.tokenId());
        body.addProperty("secret", pairing.secret());
        return body;
    }

    private static Map<String, String> bearer(String token) {
        return Map.of("Authorization", "Bearer " + token, "X-Iris-Peer", "127.0.0.1");
    }

    private static EditorRequest request(String method, String path, Map<String, String> headers, Optional<JsonObject> body) {
        return new EditorRequest(EditorRequest.Transport.DIRECT, method, path, headers, body.map(JsonElement.class::cast));
    }

    private EditorResponse answer(EditorRequest request) throws Exception {
        return gateway.handle(request).toCompletableFuture().get();
    }

    private PublicKey serverKey() throws Exception {
        byte[] raw = Base64.getUrlDecoder().decode(identity.serverKey());
        byte[] encoded = new byte[ED25519_KEY_PREFIX.length + raw.length];
        System.arraycopy(ED25519_KEY_PREFIX, 0, encoded, 0, ED25519_KEY_PREFIX.length);
        System.arraycopy(raw, 0, encoded, ED25519_KEY_PREFIX.length, raw.length);
        return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(encoded));
    }
}
