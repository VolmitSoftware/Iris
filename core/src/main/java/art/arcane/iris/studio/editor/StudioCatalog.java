package art.arcane.iris.studio.editor;

import art.arcane.iris.generation.terrain.transform.TerrainTransformRegistry;
import art.arcane.iris.pack.schema.RegistryCatalog;
import art.arcane.iris.spi.IrisPlatform;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** The ids this server knows, for the pickers in Iris Studio. It carries ids and versions only. */
final class StudioCatalog {
    private static final Gson GSON = new Gson();
    private static final Duration REUSE = Duration.ofSeconds(10);
    private final Supplier<IrisPlatform> platform;
    private final Clock clock;
    private CompletableFuture<JsonObject> answer;
    private Instant requested;
    private JsonObject latest;

    StudioCatalog(Supplier<IrisPlatform> platform, Clock clock) {
        this.platform = platform;
        this.clock = clock;
    }

    /** One read runs at a time, and its answer serves every request of the next seconds. */
    synchronized CompletableFuture<JsonObject> current() {
        if (answer != null && !answer.isCompletedExceptionally()
                && (!answer.isDone() || clock.instant().isBefore(requested.plus(REUSE)))) {
            return answer;
        }
        requested = clock.instant();
        answer = read(platform.get()).thenApplyAsync(this::publish,
                task -> Thread.ofVirtual().name("Iris-Studio-catalog").start(task));
        return answer;
    }

    private record Contents(String version, String minecraft, RegistryCatalog registries, List<String> specialEntities,
                            List<String> incompleteBlocks) {
    }

    // Custom content providers are other plugins, which expect the server thread.
    private static CompletableFuture<Contents> read(IrisPlatform platform) {
        CompletableFuture<Contents> contents = new CompletableFuture<>();
        Runnable copy = () -> {
            try {
                RegistryCatalog registries = RegistryCatalog.read(platform);
                contents.complete(new Contents(platform.irisVersion(), platform.minecraftVersion(), registries,
                        List.copyOf(platform.registries().specialEntityKeys()),
                        List.copyOf(platform.registries().incompleteBlockProviders())));
            } catch (Throwable failure) {
                contents.completeExceptionally(failure);
            }
        };
        try {
            platform.scheduler().global(copy);
        } catch (RuntimeException stopping) {
            contents.completeExceptionally(stopping);
        }
        return contents;
    }

    private synchronized JsonObject publish(Contents contents) {
        JsonObject next = json(contents);
        if (!next.equals(latest)) {
            latest = next;
        }
        return latest;
    }

    private static JsonObject json(Contents contents) {
        JsonElement registries = GSON.toJsonTree(contents.registries().contents());
        JsonObject providers = new JsonObject();
        providers.add("special-entity", GSON.toJsonTree(new TreeSet<>(contents.specialEntities())));
        providers.add("terrain-transform", GSON.toJsonTree(TerrainTransformRegistry.discover().versions()));
        JsonElement incompleteBlocks = GSON.toJsonTree(contents.incompleteBlocks());
        JsonObject body = new JsonObject();
        body.addProperty("version", contents.version());
        body.addProperty("minecraft", contents.minecraft());
        body.addProperty("digest", EditorSnapshot.digest((registries + "\n" + providers + "\n" + incompleteBlocks).getBytes(StandardCharsets.UTF_8)));
        body.add("registries", registries);
        body.add("providers", providers);
        body.add("incompleteBlocks", incompleteBlocks);
        return body;
    }
}
