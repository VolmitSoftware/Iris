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

import art.arcane.iris.studio.bridge.StudioBridges;
import art.arcane.volmlib.util.editor.EditorIdentity;
import art.arcane.volmlib.util.editor.EditorRefusal;
import art.arcane.volmlib.util.editor.EditorTokens;
import art.arcane.volmlib.util.editor.PairingRate;
import art.arcane.volmlib.util.editor.transport.EditorEventSink;
import art.arcane.volmlib.util.editor.transport.EditorEventStream;
import art.arcane.volmlib.util.editor.transport.EditorRequest;
import art.arcane.volmlib.util.editor.transport.EditorRequestHandler;
import art.arcane.volmlib.util.editor.transport.EditorResponse;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.regex.Pattern;

/**
 * The studio's API for paired apps, the same over the listener and the relay. {@code GET /v1/hello} and
 * {@code POST /v1/pair} are open; everything else needs a token. {@code /v1/worlds} lists the worlds with a studio open,
 * {@code /v1/worlds/<world>/<endpoint>} goes on to that world's bridge, and {@code /v1/events?world=<world>} streams its
 * events. Without a world the event stream stays quiet: the relay only keeps an app that holds an accepted stream.
 */
final class RemoteGateway implements EditorRequestHandler {
    private static final String HELLO_ROUTE = "/v1/hello";
    private static final String PAIR_ROUTE = "/v1/pair";
    private static final String WORLDS_ROUTE = "/v1/worlds";
    private static final String WORLD_ROUTE_PREFIX = WORLDS_ROUTE + "/";
    private static final String WORLD_QUERY = "world=";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String PEER_HEADER = StudioLink.PRODUCT.peerHeader();
    private static final Pattern CHALLENGE = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final Pattern TOKEN_ID = Pattern.compile("tok_[A-Za-z0-9_-]{8,60}");
    private static final Pattern SECRET = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final int PAIR_ATTEMPTS_PER_MINUTE = 10;
    private static final int CLIENT_NAME_CHARACTERS = 128;
    private static final int ADDRESS_CHARACTERS = 64;

    private final EditorIdentity identity;
    private final EditorTokens<String> tokens;
    private final BridgeForwarder forwarder = new BridgeForwarder();
    private final PairingRate pairingRate = new PairingRate(Clock.systemUTC(), () -> PAIR_ATTEMPTS_PER_MINUTE);

    RemoteGateway(EditorIdentity identity, EditorTokens<String> tokens) {
        this.identity = identity;
        this.tokens = tokens;
    }

    @Override
    public Admission admit(EditorRequest head) {
        if (isOpen(head)) {
            return Admission.OPEN;
        }
        try {
            authenticate(head);
            return Admission.AUTHENTICATED;
        } catch (EditorRefusal refused) {
            return Admission.refused(refused.response());
        }
    }

    @Override
    public CompletionStage<EditorResponse> handle(EditorRequest request) {
        try {
            return route(request);
        } catch (EditorRefusal refused) {
            return CompletableFuture.completedFuture(refused.response());
        } catch (IOException unwritten) {
            return CompletableFuture.completedFuture(EditorResponse.error(500, "internal", "The server could not save the pairing."));
        }
    }

    @Override
    public CompletionStage<EditorEventStream> openEvents(EditorRequest request, EditorEventSink sink) {
        String address = address(request);
        EditorTokens.Token<String> paired;
        try {
            pairingRate.guard(address);
            paired = authenticate(request);
        } catch (EditorRefusal refused) {
            if (refused.code() == EditorRefusal.Code.UNAUTHORIZED) {
                pairingRate.failed(address);
            }
            return CompletableFuture.completedFuture(EditorEventStream.refused(refused.response()));
        }
        Optional<String> world = queryWorld(request.path());
        if (world.isEmpty()) {
            return CompletableFuture.completedFuture(new EditorEventStream(new EditorResponse(200, Map.of(), Optional.empty()), () -> {
            }));
        }
        return forwarder.streamEvents(world.get(), pairedPlayer(paired), sink);
    }

    private CompletionStage<EditorResponse> route(EditorRequest request) throws EditorRefusal, IOException {
        String route = request.route();
        String method = request.method();
        if (method.equals("GET") && route.equals(HELLO_ROUTE)) {
            return CompletableFuture.completedFuture(hello(request));
        }
        if (method.equals("POST") && route.equals(PAIR_ROUTE)) {
            return CompletableFuture.completedFuture(pair(request));
        }
        EditorTokens.Token<String> paired = authenticate(request);
        if (method.equals("GET") && route.equals(WORLDS_ROUTE)) {
            return CompletableFuture.completedFuture(EditorResponse.json(200, worlds()));
        }
        if (route.startsWith(WORLD_ROUTE_PREFIX)) {
            return forwarder.forward(bridgeCall(request), pairedPlayer(paired));
        }
        return CompletableFuture.completedFuture(EditorResponse.error(404, "not-found", "The studio has no " + method + " " + route + "."));
    }

    private static boolean isOpen(EditorRequest head) {
        return head.route().equals(HELLO_ROUTE) || head.route().equals(PAIR_ROUTE);
    }

    /** The player who paired the app, whose studio the app works as, or null for a pairing made from the console. */
    private static UUID pairedPlayer(EditorTokens.Token<String> paired) {
        return paired.admin().orElse(null);
    }

    private EditorTokens.Token<String> authenticate(EditorRequest request) throws EditorRefusal {
        String bearer = request.header("Authorization")
                .filter(value -> value.startsWith(BEARER_PREFIX))
                .map(value -> value.substring(BEARER_PREFIX.length()).strip())
                .orElse(null);
        return tokens.authenticate(bearer);
    }

    /**
     * Over the relay the relay client signs the challenge; on the listener this does, so the app can check that the
     * server holds the key it paired with before it sends a token.
     */
    private EditorResponse hello(EditorRequest request) {
        JsonObject body = new JsonObject();
        body.addProperty("protocol", StudioLink.PROTOCOL);
        body.addProperty("fingerprint", identity.fingerprint());
        if (request.transport() == EditorRequest.Transport.RELAY) {
            return EditorResponse.json(200, body);
        }
        Optional<String> challenge = request.header(StudioLink.PRODUCT.header("Challenge")).filter(text -> CHALLENGE.matcher(text).matches());
        if (challenge.isEmpty()) {
            return EditorResponse.json(200, body);
        }
        Map<String, String> proof = Map.of(
                StudioLink.PRODUCT.header("Server-Key"), identity.serverKey(),
                StudioLink.PRODUCT.header("Proof"), identity.sign(StudioLink.PRODUCT.proofPrefix() + challenge.get()));
        return new EditorResponse(200, proof, Optional.of(body));
    }

    private EditorResponse pair(EditorRequest request) throws EditorRefusal, IOException {
        pairingRate.pairing(address(request));
        JsonObject body = request.body().filter(JsonElement::isJsonObject).map(JsonElement::getAsJsonObject)
                .orElseThrow(() -> invalid("Send the tokenId and secret from the pairing code."));
        String tokenId = field(body, "tokenId", TOKEN_ID);
        String secret = field(body, "secret", SECRET);
        Optional<String> client = Optional.ofNullable(body.get("client")).filter(JsonElement::isJsonPrimitive).map(JsonElement::getAsString)
                .map(name -> name.length() > CLIENT_NAME_CHARACTERS ? name.substring(0, CLIENT_NAME_CHARACTERS) : name);
        Map.Entry<String, EditorTokens.Token<String>> issued = tokens.exchange(tokenId, secret, client);
        JsonObject answer = new JsonObject();
        answer.addProperty("token", issued.getKey());
        answer.addProperty("tokenId", issued.getValue().id());
        answer.addProperty("expiresAt", issued.getValue().expires().toString());
        answer.addProperty("fingerprint", identity.fingerprint());
        return EditorResponse.json(200, answer);
    }

    private static JsonArray worlds() {
        JsonArray worlds = new JsonArray();
        StudioBridges.worldNames().forEach(worlds::add);
        return worlds;
    }

    private static BridgeForwarder.BridgeCall bridgeCall(EditorRequest request) throws EditorRefusal {
        String rest = request.path().substring(WORLD_ROUTE_PREFIX.length());
        int slash = rest.indexOf('/');
        if (slash <= 0 || slash == rest.length() - 1) {
            throw invalid("Name the world and the studio endpoint: /v1/worlds/<world>/<endpoint>.");
        }
        String world = URLDecoder.decode(rest.substring(0, slash), StandardCharsets.UTF_8);
        return new BridgeForwarder.BridgeCall(world, request.method(), rest.substring(slash + 1), request.body());
    }

    private static Optional<String> queryWorld(String path) {
        int query = path.indexOf('?');
        if (query < 0) {
            return Optional.empty();
        }
        for (String pair : path.substring(query + 1).split("&")) {
            if (pair.startsWith(WORLD_QUERY) && pair.length() > WORLD_QUERY.length()) {
                return Optional.of(URLDecoder.decode(pair.substring(WORLD_QUERY.length()), StandardCharsets.UTF_8));
            }
        }
        return Optional.empty();
    }

    /** The app's address: the socket's on the listener, the relay's X-Forwarded-For over the relay. */
    private static String address(EditorRequest request) {
        String address = request.transport() == EditorRequest.Transport.DIRECT
                ? request.header(PEER_HEADER).orElse("unknown")
                : request.header("X-Forwarded-For").map(list -> list.split(",")[0].strip()).orElse("relay");
        return address.length() > ADDRESS_CHARACTERS ? address.substring(0, ADDRESS_CHARACTERS) : address;
    }

    private static String field(JsonObject body, String name, Pattern format) throws EditorRefusal {
        JsonElement value = body.get(name);
        if (value == null || !value.isJsonPrimitive() || !format.matcher(value.getAsString()).matches()) {
            throw invalid("$." + name + " is missing or malformed.");
        }
        return value.getAsString();
    }

    private static EditorRefusal invalid(String message) {
        return new EditorRefusal(EditorRefusal.Code.INVALID_REQUEST, message);
    }
}
