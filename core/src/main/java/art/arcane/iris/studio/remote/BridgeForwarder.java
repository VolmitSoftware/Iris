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

import art.arcane.iris.studio.bridge.StudioBridge;
import art.arcane.iris.studio.bridge.StudioBridges;
import art.arcane.volmlib.util.editor.transport.EditorEventSink;
import art.arcane.volmlib.util.editor.transport.EditorEventStream;
import art.arcane.volmlib.util.editor.transport.EditorResponse;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

/**
 * Hands a paired app's request to the world's bridge on the loopback interface, as an app on the server's own machine
 * would send it. The editor link carries JSON only, so each answer goes back as its content type and its bytes, gzipped
 * and in base64.
 */
final class BridgeForwarder {
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    /** A tile with blocks can take about a minute to generate. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(2);
    private static final String DEFAULT_CONTENT_TYPE = "application/octet-stream";
    private static final String EVENTS_ENDPOINT = "events";

    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(CONNECT_TIMEOUT)
            .build();

    /** @param openerId the player the call works as, or null for the console */
    CompletionStage<EditorResponse> forward(BridgeCall call, UUID openerId) {
        Optional<StudioBridge> bridge = StudioBridges.find(call.world());
        if (bridge.isEmpty()) {
            return CompletableFuture.completedFuture(worldNotOpen(call.world()));
        }
        HttpRequest request;
        try {
            request = bridgeRequest(bridge.get(), call.endpoint(), openerId)
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .method(call.method(), body(call.body()))
                    .build();
        } catch (IllegalArgumentException invalid) {
            return CompletableFuture.completedFuture(EditorResponse.error(400, "invalid-request", "The studio endpoint is not a valid path."));
        }
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray())
                .thenApply(BridgeForwarder::envelope)
                .exceptionally(failure -> bridgeUnavailable());
    }

    CompletionStage<EditorEventStream> streamEvents(String world, UUID openerId, EditorEventSink sink) {
        Optional<StudioBridge> bridge = StudioBridges.find(world);
        if (bridge.isEmpty()) {
            return CompletableFuture.completedFuture(EditorEventStream.refused(worldNotOpen(world)));
        }
        HttpRequest request = bridgeRequest(bridge.get(), EVENTS_ENDPOINT, openerId).GET().build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofLines())
                .thenApply(response -> opened(response, sink))
                .exceptionally(failure -> EditorEventStream.refused(bridgeUnavailable()));
    }

    private static EditorEventStream opened(HttpResponse<Stream<String>> response, EditorEventSink sink) {
        Stream<String> lines = response.body();
        if (response.statusCode() != 200) {
            lines.close();
            return EditorEventStream.refused(bridgeUnavailable());
        }
        Thread.ofVirtual().name("Iris Studio remote events").start(() -> relayEvents(lines, sink));
        return new EditorEventStream(new EditorResponse(200, Map.of(), Optional.empty()), lines::close);
    }

    private static void relayEvents(Stream<String> lines, EditorEventSink sink) {
        BridgeEventReader reader = new BridgeEventReader(sink);
        try (lines) {
            lines.forEach(reader::line);
        } catch (RuntimeException ended) {
            // The app closed the stream, which closes the lines under this loop, or the bridge went away.
        } finally {
            sink.close();
        }
    }

    private static HttpRequest.Builder bridgeRequest(StudioBridge bridge, String endpoint, UUID openerId) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + bridge.port() + "/v1/" + endpoint))
                .header("Authorization", "Bearer " + bridge.token(openerId));
    }

    private static HttpRequest.BodyPublisher body(Optional<JsonElement> body) {
        return body.map(json -> HttpRequest.BodyPublishers.ofString(json.toString(), StandardCharsets.UTF_8))
                .orElse(HttpRequest.BodyPublishers.noBody());
    }

    private static EditorResponse envelope(HttpResponse<byte[]> response) {
        JsonObject body = new JsonObject();
        body.addProperty("type", response.headers().firstValue("Content-Type").orElse(DEFAULT_CONTENT_TYPE));
        body.addProperty("gzip", Base64.getEncoder().encodeToString(gzip(response.body())));
        return EditorResponse.json(response.statusCode(), body);
    }

    private static byte[] gzip(byte[] bytes) {
        ByteArrayOutputStream packed = new ByteArrayOutputStream(Math.max(64, bytes.length / 4));
        try (GZIPOutputStream output = new GZIPOutputStream(packed)) {
            output.write(bytes);
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
        return packed.toByteArray();
    }

    private static EditorResponse worldNotOpen(String world) {
        return EditorResponse.error(404, "world-not-open", "No studio is open on " + world + ".");
    }

    private static EditorResponse bridgeUnavailable() {
        return EditorResponse.error(503, "world-unavailable", "The world's studio did not answer.");
    }

    /** One request for a world's bridge: {@code endpoint} is the bridge path after {@code /v1/}, with its query. */
    record BridgeCall(String world, String method, String endpoint, Optional<JsonElement> body) {
    }
}
