package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.catalog.CatalogBiome;
import art.arcane.iris.pack.catalog.WorldgenCatalog;
import art.arcane.iris.pack.datapack.DataVersion;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class StudioModsTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private Instant now = Instant.EPOCH;
    private final Clock clock = new Clock() {
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        public Instant instant() { return now; }
    };
    private final CatalogPlatform server = new CatalogPlatform();
    private final List<ServerContent.Source> sources = new ArrayList<>();
    private WorldgenCatalog catalog;
    private RuntimeException uncaptured;
    private int asked;
    private final StudioMods mods = new StudioMods(new ServerContent() {
        @Override public List<Source> sources() {
            asked++;
            return List.copyOf(sources);
        }

        @Override public CompletableFuture<Optional<WorldgenCatalog>> worldgen() {
            return uncaptured == null ? CompletableFuture.completedFuture(Optional.ofNullable(catalog)) : CompletableFuture.failedFuture(uncaptured);
        }
    }, () -> server.platform, clock);

    @Test public void aServerWithoutModsStillListsItsDatapacks() throws IOException {
        Path pack = zip("Highlands v2.zip", "high");
        sources.addAll(ServerContent.datapacks(temporary.getRoot().toPath(), List.of("vanilla", "file/Highlands v2.zip", "file/iris", "file/../out.zip")));

        JsonObject body = list();

        assertEquals(List.of("format", "digest", "mods", "worldgen"), List.copyOf(body.keySet()));
        assertEquals(DataVersion.getRuntime().getPackFormat(), body.get("format").getAsInt());
        assertTrue(body.get("digest").getAsString().matches("[0-9a-f]{64}"));
        assertEquals("[{\"id\":\"highlands_v2\",\"name\":\"Highlands v2\",\"version\":\"\",\"namespaces\":[\"high\"],\"size\":" + Files.size(pack)
                + ",\"sha256\":\"" + EditorSnapshot.digest(Files.readAllBytes(pack)) + "\",\"kind\":\"datapack\"}]", body.get("mods").toString());
        assertEquals("{}", body.get("worldgen").toString());
    }

    @Test public void modsWithoutBlocksItemsOrLandAndUnreadableOnesAreLeftOut() throws IOException {
        mod("zebra", zip("zebra.jar", "zebra"));
        mod("apple", zip("apple.jar", "apple"));
        mod("library", Files.write(temporary.getRoot().toPath().resolve("library.jar"), ZipFiles.zip(Map.of("Library.class", "x"))));
        mod("broken", Files.writeString(temporary.getRoot().toPath().resolve("broken.jar"), "no archive"));
        mod("gone", temporary.getRoot().toPath().resolve("gone.jar"));

        assertEquals(List.of("apple", "zebra"), ids(list()));
    }

    @Test public void idsAreUniqueAndFitIntoAPath() throws IOException {
        mod("Same", zip("a.jar", "a"));
        mod("same", zip("b.jar", "b"));
        mod("../é/x", zip("c.jar", "c"));

        List<String> ids = ids(list());

        assertEquals(3, ids.stream().distinct().count());
        assertTrue(ids.toString(), ids.stream().allMatch(id -> id.matches("[a-z0-9_-][a-z0-9_.-]*")));
    }

    @Test public void anArchiveIsReadOnRequest() throws IOException {
        mod("craft", zip("craft.jar", "craft"));

        JsonObject answer = mods.archive("craft").join();

        byte[] archive = java.util.Base64.getDecoder().decode(answer.get("archive").getAsString());
        assertEquals("craft", answer.get("id").getAsString());
        assertEquals(EditorSnapshot.digest(archive), answer.get("sha256").getAsString());
        assertEquals(java.util.Set.of("data/craft/worldgen/biome/marsh.json"), ZipFiles.read(archive).keySet());
        CompletionException missing = assertThrows(CompletionException.class, () -> mods.archive("../craft").join());
        assertTrue(missing.getCause() instanceof NoSuchElementException);
    }

    @Test public void theListIsReusedForTenSeconds() throws IOException {
        mod("craft", zip("craft.jar", "craft"));
        list();
        mod("later", zip("later.jar", "later"));
        assertEquals(List.of("craft"), ids(list()));
        assertEquals(1, asked);

        now = now.plusSeconds(10);

        assertEquals(List.of("craft", "later"), ids(list()));
    }

    @Test public void theDigestFollowsTheFilesAndTheCapturedLand() throws IOException {
        Path jar = zip("craft.jar", "craft");
        mod("craft", jar);
        String first = digest();
        assertEquals(first, digest());

        catalog = catalog(1, "craft:marsh");
        String captured = digest();
        assertNotEquals(first, captured);
        catalog = catalog(2, "craft:marsh");
        assertEquals("the time of a capture is no change", captured, digest());
        catalog = catalog(3, "craft:marsh", "craft:fen");
        String refreshed = digest();
        assertNotEquals(captured, refreshed);

        Files.write(jar, ZipFiles.zip(Map.of("data/craft/worldgen/biome/other.json", "{\"new\":1}")));
        Files.setLastModifiedTime(jar, FileTime.fromMillis(5));
        assertNotEquals(refreshed, digest());
    }

    @Test public void aCaptureThatFailedLeavesTheLandEmpty() throws IOException {
        mod("craft", zip("craft.jar", "craft"));
        uncaptured = new IllegalStateException("no registries");

        assertEquals("{}", list().get("worldgen").toString());
        assertEquals(List.of("craft"), ids(list()));
    }

    private void mod(String id, Path file) {
        sources.add(new ServerContent.Source(ServerContent.Kind.MOD, id, id, "1.0", List.of(file)));
    }

    private Path zip(String name, String namespace) throws IOException {
        return Files.write(temporary.getRoot().toPath().resolve(name),
                ZipFiles.zip(Map.of("data/" + namespace + "/worldgen/biome/marsh.json", "{}")));
    }

    private static WorldgenCatalog catalog(long capturedAt, String... biomes) {
        List<CatalogBiome> entries = java.util.Arrays.stream(biomes)
                .map(key -> new CatalogBiome(key, 0.5F, 0.5F, true, List.of(), List.of(), List.of(), new JsonObject())).toList();
        return new WorldgenCatalog(WorldgenCatalog.FORMAT, "26.4.1", "fabric", capturedAt, "", List.of(), entries,
                List.of(), List.of(), List.of(), List.of(), Map.of());
    }

    private JsonObject list() {
        return mods.list().join();
    }

    private String digest() {
        now = now.plusSeconds(10);
        return list().get("digest").getAsString();
    }

    private static List<String> ids(JsonObject body) {
        List<String> ids = new ArrayList<>();
        for (JsonElement mod : body.getAsJsonArray("mods")) {
            ids.add(mod.getAsJsonObject().get("id").getAsString());
        }
        return ids;
    }
}
