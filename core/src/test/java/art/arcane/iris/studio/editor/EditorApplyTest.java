package art.arcane.iris.studio.editor;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.spi.PlatformStructureHooks;
import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class EditorApplyTest {
    private static final String PLAINS = """
            {
              "name": "%s",
              "layers": [{"palette": [{"block": "minecraft:grass_block"}]}],
              "generators": [{"generator": "flat", "min": 96, "max": 96}],
              "derivative": "minecraft:plains",
              "vanillaDerivative": "minecraft:plains"
            }
            """;

    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final List<OpenStudios.Studio> open = new ArrayList<>();
    private final AtomicInteger reloads = new AtomicInteger();
    private IrisSettings previousSettings;
    private Path packs;
    private Path root;
    private EditorSnapshot source;

    @Before public void prepare() throws IOException {
        bindServer();
        packs = temporary.newFolder("packs").toPath().toRealPath();
        root = packs.resolve("demo");
        writePack(root);
        source = EditorSnapshot.select(packs, "demo");
    }

    @After public void release() {
        IrisData.closeLoadedUnder(packs.toFile());
        PackValidationRegistry.remove(root);
        PackValidationRegistry.remove("demo");
        IrisPlatforms.unbind();
        IrisServices.remove(PreservationRegistry.class);
        IrisSettings.settings = previousSettings;
    }

    private void bindServer() {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        new GameLikeBlocks().bind();
        IrisPlatform platform = IrisPlatforms.get();
        PlatformStructureHooks structures = mock(PlatformStructureHooks.class);
        when(structures.structureKeys()).thenReturn(List.of("minecraft:igloo"));
        when(structures.jigsawStructureKeys()).thenReturn(List.of("minecraft:trail_ruins"));
        when(structures.templatePoolKeys()).thenReturn(List.of("minecraft:empty"));
        when(platform.structureHooks()).thenReturn(structures);
        when(platform.minecraftVersion()).thenReturn("26.4.1");
        when(platform.registries().blockKeys()).thenReturn(List.of("minecraft:grass_block"));
        IrisServices.register(PreservationRegistry.class, mock(PreservationRegistry.class));
    }

    private static void writePack(Path pack) throws IOException {
        write(pack, "dimensions/demo.json", """
                {
                  "name": "Demo",
                  "version": 1,
                  "regions": ["starter"],
                  "logicalHeight": 384,
                  "dimensionHeight": {"min": -64, "max": 320}
                }
                """);
        write(pack, "regions/starter.json", """
                {
                  "name": "Starter",
                  "landBiomes": ["starter"],
                  "seaBiomes": ["starter"],
                  "shoreBiomes": ["starter"]
                }
                """);
        write(pack, "biomes/starter.json", PLAINS.formatted("Starter"));
        write(pack, "biomes/unused.json", PLAINS.formatted("Unused"));
        write(pack, "generators/flat.json", """
                {
                  "interpolator": {"function": "NONE", "horizontalScale": 1},
                  "seed": 310,
                  "composite": [{"seed": 310, "style": {"style": "FLAT"}}]
                }
                """);
        write(pack, "notes.txt", "mine");
    }

    private static void write(Path pack, String name, String text) throws IOException {
        Path file = pack.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private void openStudio(Path pack, CompletableFuture<Void> result) {
        open.add(new OpenStudios.Studio(pack, () -> {
            reloads.incrementAndGet();
            return result;
        }));
    }

    private JsonObject request() throws IOException {
        JsonObject files = new JsonObject();
        add(files, "biomes/starter.json", PLAINS.formatted("Highlands"));
        add(files, "biomes/ridge/cold.json", PLAINS.formatted("Cold Ridge"));
        files.add("biomes/unused.json", JsonNull.INSTANCE);
        JsonObject request = new JsonObject();
        request.addProperty("revision", EditorApply.revision(source));
        request.add("files", files);
        return request;
    }

    private static void add(JsonObject files, String name, String text) {
        files.addProperty(name, Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)));
    }

    private JsonObject apply(JsonObject request) throws IOException {
        return EditorApply.apply(source, request, () -> open, () -> true);
    }

    private Object identity(String name) throws IOException {
        return Files.readAttributes(root.resolve(name), BasicFileAttributes.class).fileKey();
    }

    private List<String> besidePack() throws IOException {
        try (Stream<Path> entries = Files.list(packs)) {
            return entries.map(entry -> entry.getFileName().toString()).filter(name -> name.startsWith(".")).sorted().toList();
        }
    }

    private long backups() throws IOException {
        Path folder = packs.resolve(".backups");
        if (!Files.exists(folder)) {
            return 0;
        }
        try (Stream<Path> entries = Files.list(folder)) {
            return entries.count();
        }
    }

    private Path backup(JsonObject answer) {
        return packs.resolve(".backups").resolve(answer.get("backup").getAsString());
    }

    private void assertUntouched() throws IOException {
        assertTrue(Files.readString(root.resolve("biomes/starter.json")).contains("Starter"));
        assertTrue(Files.exists(root.resolve("biomes/unused.json")));
        assertFalse(Files.exists(root.resolve("biomes/ridge")));
        assertEquals("mine", Files.readString(root.resolve("notes.txt")));
    }

    @Test public void anIdlePackIsReplacedAsAWhole() throws IOException {
        JsonObject answer = apply(request());

        assertTrue(Files.readString(root.resolve("biomes/starter.json")).contains("Highlands"));
        assertFalse(Files.exists(root.resolve("biomes/unused.json")));
        assertTrue(Files.readString(backup(answer).resolve("biomes/starter.json")).contains("Starter"));
        assertEquals(EditorApply.revision(source), answer.get("revision").getAsString());
        assertFalse(answer.has("hotload"));
    }

    @Test public void filesAreReplacedInPlaceWhileAStudioWorldReadsThePack() throws IOException {
        Object folder = identity("");
        Object unchanged = identity("regions/starter.json");
        AtomicInteger seen = new AtomicInteger();
        open.add(new OpenStudios.Studio(root, () -> {
            boolean ready = Files.exists(root.resolve("biomes/ridge/cold.json"))
                    && !Files.exists(root.resolve("biomes/unused.json"));
            seen.addAndGet(ready ? 1 : 100);
            return CompletableFuture.completedFuture(null);
        }));

        JsonObject answer = apply(request());

        assertEquals("the reload follows the last file", 1, seen.get());
        assertEquals(new JsonArray(), answer.get("hotload"));
        assertEquals(EditorApply.revision(source), answer.get("revision").getAsString());
        assertTrue(Files.readString(root.resolve("biomes/starter.json")).contains("Highlands"));
        assertEquals("mine", Files.readString(root.resolve("notes.txt")));
        assertEquals(folder, identity(""));
        assertEquals(unchanged, identity("regions/starter.json"));
        Path kept = backup(answer);
        assertTrue(Files.readString(kept.resolve("biomes/starter.json")).contains("Starter"));
        assertTrue(Files.exists(kept.resolve("biomes/unused.json")));
        assertEquals("mine", Files.readString(kept.resolve("notes.txt")));
        assertEquals(List.of(".backups"), besidePack());
        assertNotNull(PackValidationRegistry.get(root));
    }

    @Test public void aFailingWriteRestoresTheBackup() throws IOException {
        openStudio(root, CompletableFuture.completedFuture(null));
        JsonObject request = request();
        AtomicInteger checks = new AtomicInteger();

        // The staged copy of the second file is gone when the files are written.
        assertThrows(IOException.class, () -> EditorApply.apply(source, request, () -> open, () -> {
            checks.incrementAndGet();
            removeStaged("biomes/ridge/cold.json");
            return true;
        }));

        assertTrue(checks.get() > 1);
        assertUntouched();
        assertEquals(request.get("revision").getAsString(), EditorApply.revision(source));
        assertEquals(0, reloads.get());
        assertEquals(0, backups());
    }

    private void removeStaged(String name) {
        try (Stream<Path> entries = Files.list(packs)) {
            for (Path entry : entries.filter(path -> path.getFileName().toString().startsWith(".studio-ready-")).toList()) {
                Files.deleteIfExists(entry.resolve(name));
            }
        } catch (IOException failure) {
            throw new AssertionError(failure);
        }
    }

    @Test public void aFailedReloadIsReturnedAndTheFilesStay() throws IOException {
        openStudio(root, CompletableFuture.failedFuture(new IllegalStateException("Studio pack update is invalid: no biome")));

        JsonObject answer = apply(request());

        assertEquals("[\"Studio pack update is invalid: no biome\"]", answer.get("hotload").toString());
        assertTrue(Files.readString(root.resolve("biomes/starter.json")).contains("Highlands"));
        assertTrue(Files.exists(backup(answer)));
    }

    @Test public void aStaleRevisionIsRefusedWhileAStudioIsOpen() throws IOException {
        openStudio(root, CompletableFuture.completedFuture(null));
        JsonObject request = request();
        write(root, "generators/flat.json", "{ \"seed\": 311 }");

        IOException refused = assertThrows(IOException.class, () -> apply(request));

        assertFalse(refused instanceof EditorApply.Invalid || refused instanceof EditorApply.Active);
        assertUntouched();
        assertEquals(0, reloads.get());
        assertEquals(List.of(), besidePack());
    }

    @Test public void anInvalidPackNeverReachesTheOpenStudio() throws IOException {
        openStudio(root, CompletableFuture.completedFuture(null));
        JsonObject request = request();
        add(request.getAsJsonObject("files"), "regions/starter.json", "{ \"name\": \"Starter\", \"landBiomes\": [\"missing\"] }");

        assertThrows(EditorApply.Invalid.class, () -> apply(request));

        assertUntouched();
        assertEquals(0, reloads.get());
    }

    @Test public void aStudioOnAnotherPackDoesNotReload() throws IOException {
        Path other = packs.resolve("other");
        writePack(other);
        openStudio(other, CompletableFuture.completedFuture(null));

        JsonObject answer = apply(request());

        assertFalse(answer.has("hotload"));
        assertEquals(0, reloads.get());
        assertTrue(Files.readString(root.resolve("biomes/starter.json")).contains("Highlands"));
    }

    @Test public void aRunningWorldBlocksApplyWithAndWithoutAStudio() throws IOException {
        IrisData world = IrisData.get(root.toFile());
        Engine engine = mock(Engine.class);
        world.registerEngine(engine);
        try {
            assertThrows(EditorApply.Active.class, () -> apply(request()));
            openStudio(root, CompletableFuture.completedFuture(null));
            assertThrows(EditorApply.Active.class, () -> apply(request()));
        } finally {
            world.unregisterEngine(engine);
        }

        assertUntouched();
        assertEquals(0, reloads.get());
    }

    @Test public void anEndedPairingWritesNothing() throws IOException {
        openStudio(root, CompletableFuture.completedFuture(null));
        AtomicInteger checks = new AtomicInteger();

        assertThrows(EditorApply.Active.class, () -> EditorApply.apply(source, request(), () -> open,
                () -> checks.getAndIncrement() == 0));

        assertEquals(2, checks.get());
        assertUntouched();
        assertEquals(0, backups());
    }
}
