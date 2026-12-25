package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.catalog.WorldgenCatalog;
import art.arcane.iris.pack.catalog.WorldgenCatalogCut;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatform;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** The mods and datapacks of this server and the land they make, for Pack > Mods in Iris Studio. */
final class StudioMods {
    private static final Duration REUSE = Duration.ofSeconds(10);
    private static final Executor READER = task -> Thread.ofVirtual().name("Iris-Studio-mods").start(task);

    /** What the list tells about a file, kept until the file changes. */
    private record Known(long size, FileTime changed, Entry entry) {
    }

    private record Entry(Set<String> namespaces, long size, String digest) {
    }

    private record Listing(Map<String, ServerContent.Source> sources, JsonObject body) {
    }

    private final ServerContent content;
    private final Supplier<IrisPlatform> platform;
    private final Clock clock;
    private final Map<Path, Known> known = new HashMap<>();
    private final Object archives = new Object();
    private CompletableFuture<Listing> answer;
    private Instant requested;
    private WorldgenCatalog captured;
    private JsonObject worldgen = new JsonObject();

    StudioMods(ServerContent content, Supplier<IrisPlatform> platform, Clock clock) {
        this.content = content;
        this.platform = platform;
        this.clock = clock;
    }

    CompletableFuture<JsonObject> list() {
        return current().thenApply(Listing::body);
    }

    /** Fails with a {@link NoSuchElementException} for an id that is not in the list, and with {@link LinkArchive.TooLarge}. */
    CompletableFuture<JsonObject> archive(String id) {
        return current().thenApplyAsync(listing -> {
            ServerContent.Source source = listing.sources().get(id);
            if (source == null) {
                throw new NoSuchElementException(id);
            }
            // One at a time, each can take 48 MiB.
            synchronized (archives) {
                try (ContentFiles files = ContentFiles.open(source.roots(), format())) {
                    return LinkArchive.answer(id, files.archive());
                } catch (IOException failure) {
                    throw new CompletionException(failure);
                }
            }
        }, READER);
    }

    private static int format() {
        return DataVersion.getRuntime().getPackFormat();
    }

    private synchronized CompletableFuture<Listing> current() {
        if (answer != null && !answer.isCompletedExceptionally()
                && (!answer.isDone() || clock.instant().isBefore(requested.plus(REUSE)))) {
            return answer;
        }
        requested = clock.instant();
        CompletableFuture<List<ServerContent.Source>> sources = new CompletableFuture<>();
        CompletableFuture<Optional<WorldgenCatalog>> land = new CompletableFuture<>();
        try {
            platform.get().scheduler().global(() -> {
                try {
                    sources.complete(content.sources());
                    content.worldgen().whenComplete((catalog, failure) -> land.complete(failure == null ? catalog : Optional.empty()));
                } catch (Throwable failure) {
                    sources.completeExceptionally(failure);
                    land.complete(Optional.empty());
                }
            });
        } catch (RuntimeException stopping) {
            sources.completeExceptionally(stopping);
            land.complete(Optional.empty());
        }
        answer = sources.thenCombineAsync(land, this::listing, READER);
        return answer;
    }

    private Listing listing(List<ServerContent.Source> installed, Optional<WorldgenCatalog> catalog) {
        Map<String, ServerContent.Source> sources = new LinkedHashMap<>();
        JsonArray mods = new JsonArray();
        for (ServerContent.Source source : installed.stream().sorted(Comparator.comparing(ServerContent.Source::kind)
                .thenComparing(ServerContent.Source::name, String.CASE_INSENSITIVE_ORDER).thenComparing(ServerContent.Source::id)).toList()) {
            Entry entry;
            try {
                entry = entry(source);
            } catch (IOException | RuntimeException unreadable) {
                IrisLogging.debug("Iris Studio could not read " + source.name() + ": " + unreadable);
                continue;
            }
            if (entry.namespaces().isEmpty()) {
                continue;
            }
            String id = id(source.id(), sources.keySet());
            sources.put(id, source);
            JsonObject mod = new JsonObject();
            mod.addProperty("id", id);
            mod.addProperty("name", source.name());
            mod.addProperty("version", source.version());
            JsonArray namespaces = new JsonArray();
            entry.namespaces().forEach(namespaces::add);
            mod.add("namespaces", namespaces);
            mod.addProperty("size", entry.size());
            mod.addProperty("sha256", entry.digest());
            mod.addProperty("kind", source.kind().name().toLowerCase(Locale.ROOT));
            mods.add(mod);
        }
        if (captured != catalog.orElse(null)) {
            captured = catalog.orElse(null);
            worldgen = catalog.map(WorldgenCatalogCut::of).orElseGet(JsonObject::new);
        }
        JsonObject body = new JsonObject();
        body.addProperty("format", format());
        body.addProperty("digest", EditorSnapshot.digest((format() + "\n" + mods + "\n" + worldgen).getBytes(StandardCharsets.UTF_8)));
        body.add("mods", mods);
        body.add("worldgen", worldgen);
        return new Listing(Map.copyOf(sources), body);
    }

    private static String id(String wanted, Set<String> taken) {
        String base = wanted.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_").replaceFirst("^\\.+", "");
        base = base.isEmpty() ? "pack" : base.substring(0, Math.min(120, base.length()));
        String id = base;
        for (int copy = 2; taken.contains(id); copy++) {
            id = base + "-" + copy;
        }
        return id;
    }

    private Entry entry(ServerContent.Source source) throws IOException {
        Path only = source.roots().size() == 1 && Files.isRegularFile(source.roots().getFirst()) ? source.roots().getFirst() : null;
        BasicFileAttributes file = only == null ? null : Files.readAttributes(only, BasicFileAttributes.class);
        Known before = only == null ? null : known.get(only);
        if (before != null && before.size() == file.size() && before.changed().equals(file.lastModifiedTime())) {
            return before.entry();
        }
        try (ContentFiles files = ContentFiles.open(source.roots(), format())) {
            Set<String> namespaces = files.namespaces();
            if (only == null) {
                return new Entry(namespaces, files.size(), namespaces.isEmpty() ? "" : EditorSnapshot.digest(files.archive()));
            }
            Entry entry = new Entry(namespaces, file.size(), namespaces.isEmpty() ? "" : digest(only));
            known.put(only, new Known(file.size(), file.lastModifiedTime(), entry));
            return entry;
        }
    }

    private static String digest(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            new DigestInputStream(in, digest).transferTo(OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
