package art.arcane.iris.studio.editor;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.PlatformLand;
import art.arcane.iris.studio.land.LandCapture;
import art.arcane.iris.studio.land.LandDimensions;
import art.arcane.iris.studio.land.LandMeta;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;
import art.arcane.volmlib.nativelib.terrain.land.LandFormat;
import art.arcane.volmlib.nativelib.terrain.land.LandLoss;
import art.arcane.volmlib.util.editor.transport.EditorRequest;
import art.arcane.volmlib.util.editor.transport.EditorResponse;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** The land of the dimensions that Iris does not generate, for Iris Studio. Nothing is read before Studio asks for it. */
final class StudioLand {
    private static final String ROUTE = "/v1/land";
    private final Supplier<IrisPlatform> platform;
    private final Map<String, Kept> kept = new HashMap<>();
    private WeakReference<Object> datapacks = new WeakReference<>(null);
    private CompletableFuture<Answer> answer;

    /** {@code archive} is null when it would be too large. */
    private record Land(byte[] archive, String sha256, SortedSet<String> biomes, List<LandLoss> missing, List<LandLoss> ground) {
    }

    /** The source may be a whole world, so it is held weakly. */
    private record Kept(WeakReference<Object> source, Land land) {
    }

    private record Answer(LandFormat format, Map<String, Land> dimensions) {
    }

    private record Open(PlatformLand land, Object datapacks, LandDimensions dimensions) {
    }

    StudioLand(Supplier<IrisPlatform> platform) {
        this.platform = platform;
    }

    static boolean serves(EditorRequest request) {
        return request.method().equals("GET") && (request.route().equals(ROUTE) || request.route().startsWith(ROUTE + '/'));
    }

    CompletableFuture<EditorResponse> answer(EditorRequest request, BooleanSupplier paired) {
        if (!paired.getAsBoolean()) {
            return CompletableFuture.completedFuture(EditorResponse.error(401, "unauthorized", "Pair with Iris again."));
        }
        return current().handle((current, failure) -> {
            if (failure != null) {
                IrisLogging.reportError("Iris Studio could not read the land of this server.", failure);
                return EditorResponse.error(503, "unavailable", "The land of this server cannot be read.");
            }
            if (!paired.getAsBoolean()) {
                return EditorResponse.error(401, "expired", "Pair with Iris again.");
            }
            return request.route().equals(ROUTE) ? EditorResponse.json(200, list(current))
                    : dimension(current, request.route().substring(ROUTE.length() + 1));
        });
    }

    /** One capture runs at a time and serves everyone who asks meanwhile. */
    private synchronized CompletableFuture<Answer> current() {
        if (answer == null || answer.isDone()) {
            answer = open().thenApplyAsync(this::capture,
                    task -> Thread.ofPlatform().daemon().name("Iris-Studio-land").start(task));
        }
        return answer;
    }

    private CompletableFuture<Open> open() {
        CompletableFuture<Open> open = new CompletableFuture<>();
        try {
            IrisPlatform server = platform.get();
            server.scheduler().global(() -> {
                try {
                    PlatformLand land = server.land()
                            .orElseThrow(() -> new IllegalStateException("Iris cannot read the land of this Minecraft version."));
                    open.complete(new Open(land, land.game().datapacks(), new LandDimensions(land)));
                } catch (Throwable failure) {
                    open.completeExceptionally(failure);
                }
            });
        } catch (RuntimeException stopping) {
            open.completeExceptionally(stopping);
        }
        return open;
    }

    // Runs in one thread at a time: the next request starts another only when this one is done.
    private Answer capture(Open open) {
        if (datapacks.get() != open.datapacks()) {
            kept.clear();
            datapacks = new WeakReference<>(open.datapacks());
        }
        LandFormat format = open.land().game().format();
        Map<String, Land> dimensions = new LinkedHashMap<>();
        for (NativeLandDimension dimension : open.dimensions().all()) {
            Kept known = kept.get(dimension.id());
            if (known == null || known.source().get() != dimension.source()) {
                known = new Kept(new WeakReference<>(dimension.source()), read(open.land(), dimension));
                kept.put(dimension.id(), known);
            }
            dimensions.put(dimension.id(), known.land());
        }
        kept.keySet().retainAll(dimensions.keySet());
        return new Answer(format, dimensions);
    }

    private static Land read(PlatformLand land, NativeLandDimension dimension) {
        LandCapture capture = LandCapture.of(land, dimension);
        List<LandLoss> missing = new ArrayList<>(capture.missing());
        try {
            byte[] archive = archive(capture.files());
            return new Land(archive, EditorSnapshot.digest(archive), capture.biomes(), missing, capture.lostGround());
        } catch (IOException tooLarge) {
            missing.add(new LandLoss("archive", "", "", tooLarge.getMessage()));
            return new Land(null, "", capture.biomes(), missing, capture.lostGround());
        }
    }

    static byte[] archive(SortedMap<String, JsonElement> files) throws IOException {
        try (LinkArchive zip = new LinkArchive()) {
            for (Map.Entry<String, JsonElement> file : files.entrySet()) {
                zip.put(file.getKey(), file.getValue().toString().getBytes(StandardCharsets.UTF_8));
            }
            return zip.finish();
        }
    }

    private static JsonObject list(Answer answer) {
        JsonArray dimensions = new JsonArray();
        StringBuilder digest = new StringBuilder();
        answer.dimensions().forEach((id, land) -> {
            JsonArray missing = new JsonArray();
            land.missing().forEach(loss -> missing.add(json(loss, land.ground().contains(loss))));
            JsonArray biomes = new JsonArray(land.biomes().size());
            land.biomes().forEach(biomes::add);
            JsonObject dimension = new JsonObject();
            dimension.addProperty("id", id);
            dimension.add("biomes", biomes);
            dimension.add("missing", missing);
            dimensions.add(dimension);
            digest.append(id).append(' ').append(land.sha256()).append(' ').append(missing).append('\n');
        });
        JsonObject body = new JsonObject();
        body.addProperty("digest", EditorSnapshot.digest(digest.toString().getBytes(StandardCharsets.UTF_8)));
        body.add("format", LandMeta.format(answer.format()));
        body.add("dimensions", dimensions);
        return body;
    }

    /** @param ground whether Iris refuses the land without this part */
    private static JsonObject json(LandLoss loss, boolean ground) {
        JsonObject json = new JsonObject();
        json.addProperty("part", loss.part());
        json.addProperty("class", loss.type());
        json.addProperty("mod", loss.owner());
        json.addProperty("reason", loss.reason());
        json.addProperty("ground", ground);
        return json;
    }

    private static EditorResponse dimension(Answer answer, String path) {
        Optional<String> id = decode(path);
        Land land = id.map(answer.dimensions()::get).orElse(null);
        if (land == null) {
            return EditorResponse.error(404, "dimension", "This server has no such dimension.");
        }
        if (land.archive() == null) {
            return EditorResponse.error(409, "size", "The land of this dimension is too large.");
        }
        return EditorResponse.json(200, LinkArchive.answer(id.get(), land.archive()));
    }

    private static Optional<String> decode(String path) {
        try {
            return Optional.of(URLDecoder.decode(path, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }
}
