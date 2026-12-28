package art.arcane.iris.studio.editor;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.editor.service.EditorError;
import com.google.gson.JsonArray;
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
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class EditorApplyTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final List<OpenStudios.Studio> open = new ArrayList<>();
    private final AtomicInteger reloads = new AtomicInteger();
    private final Map<String, Path> uploads = new HashMap<>();
    private final List<EditorChanges.State> steps = new ArrayList<>();
    private boolean commands;
    private Path packs;
    private Path root;
    private PlainPack pack;

    @Before public void prepare() throws IOException {
        packs = temporary.newFolder("packs").toPath().toRealPath();
        pack = new PlainPack(packs);
        root = pack.root;
    }

    @After public void release() {
        pack.close();
    }

    private void openStudio(Path pack, CompletableFuture<Void> result) {
        open.add(new OpenStudios.Studio(pack, () -> {
            reloads.incrementAndGet();
            return result;
        }));
    }

    private EditorApply.Change request() throws IOException {
        Map<String, Optional<String>> files = new TreeMap<>();
        files.put("biomes/starter.json", upload(PlainPack.plains("Highlands")));
        files.put("biomes/ridge/cold.json", upload(PlainPack.plains("Cold Ridge")));
        files.put("biomes/unused.json", Optional.empty());
        return new EditorApply.Change(pack.source, revision(), files);
    }

    private EditorApply.Change request(String file, String text) throws IOException {
        EditorApply.Change request = request();
        request.files().put(file, upload(text));
        return request;
    }

    private Optional<String> upload(String text) throws IOException {
        String sha256 = EditorSnapshot.digest(text.getBytes(StandardCharsets.UTF_8));
        uploads.put(sha256, Files.writeString(temporary.getRoot().toPath().resolve(sha256), text));
        return Optional.of(sha256);
    }

    private String revision() throws IOException {
        return PackReader.fresh(pack.source).revision();
    }

    private EditorApply.Applied apply(EditorApply.Change request) throws EditorError, IOException {
        return apply(request, () -> true);
    }

    private EditorApply.Applied apply(EditorApply.Change request, BooleanSupplier paired) throws EditorError, IOException {
        steps.clear();
        return EditorApply.apply(request, hash -> Optional.ofNullable(uploads.get(hash)), () -> open, new EditorApply.Authority() {
            @Override public void check() throws EditorError {
                if (!paired.getAsBoolean()) {
                    throw new EditorError(EditorError.Code.UNAUTHORIZED, "The pairing ended.");
                }
            }

            @Override public boolean commands() {
                return commands;
            }
        }, steps::add);
    }

    private EditorError refused(EditorError.Code code, EditorApply.Change request) {
        EditorError refused = assertThrows(EditorError.class, () -> apply(request));
        assertEquals(refused.getMessage(), code, refused.code());
        return refused;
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

    private Path backup(EditorApply.Applied answer) {
        return packs.resolve(".backups").resolve(answer.backup());
    }

    private void assertUntouched() throws IOException {
        assertTrue(Files.readString(root.resolve("biomes/starter.json")).contains("Starter"));
        assertTrue(Files.exists(root.resolve("biomes/unused.json")));
        assertFalse(Files.exists(root.resolve("biomes/ridge")));
        assertEquals("mine", Files.readString(root.resolve("notes.txt")));
    }

    @Test public void theNewestBackupsOfAPackStay() throws Exception {
        Path folder = Files.createDirectory(packs.resolve(".backups"));
        Path other = Files.createDirectory(folder.resolve("demo-two-0f6c1f0e-3c5a-4b1e-9a51-2f6f0f3f7a10"));
        Files.setLastModifiedTime(other, FileTime.fromMillis(0));
        Path old = Files.createDirectory(folder.resolve("demo-0f6c1f0e-3c5a-4b1e-9a51-2f6f0f3f7a10"));
        Files.setLastModifiedTime(old, FileTime.fromMillis(1));
        // The folder of a pack that nobody touched for years becomes the newest backup.
        Files.setLastModifiedTime(root, FileTime.fromMillis(0));
        List<Path> made = new ArrayList<>();
        for (int round = 0; round < PackBackups.KEEP + 2; round++) {
            if (round == PackBackups.KEEP) {
                openStudio(root, CompletableFuture.completedFuture(null));
            }
            made.add(backup(apply(new EditorApply.Change(pack.source, revision(), Map.of("biomes/starter.json", upload(PlainPack.plains("Round " + round)))))));
            assertTrue(Files.isDirectory(made.getLast()));
            Thread.sleep(5);
        }

        assertFalse(Files.exists(old));
        assertFalse(Files.exists(made.get(0)));
        assertFalse(Files.exists(made.get(1)));
        assertTrue(made.stream().skip(2).allMatch(Files::isDirectory));
        assertTrue("another pack keeps its own", Files.exists(other));
        assertEquals(List.of(".backups"), besidePack());
    }

    @Test public void aRefusedChangeDeletesNoBackup() throws Exception {
        Path folder = Files.createDirectory(packs.resolve(".backups"));
        for (int index = 0; index < PackBackups.KEEP + 2; index++) {
            Files.createDirectory(folder.resolve("demo-" + UUID.randomUUID()));
        }
        refused(EditorApply.INVALID_PACK, request("biomes/starter.json", "[]"));
        assertEquals(PackBackups.KEEP + 2, backups());
    }

    @Test public void anIdlePackIsReplacedAsAWhole() throws Exception {
        EditorApply.Applied answer = apply(request());

        assertTrue(Files.readString(root.resolve("biomes/starter.json")).contains("Highlands"));
        assertFalse(Files.exists(root.resolve("biomes/unused.json")));
        assertTrue(Files.readString(backup(answer).resolve("biomes/starter.json")).contains("Starter"));
        assertEquals(PackReader.fresh(pack.source), answer.pack());
        assertNull(answer.hotload());
        assertEquals(List.of(EditorChanges.State.CHECKING, EditorChanges.State.WRITING), steps);
    }

    @Test public void filesAreReplacedInPlaceWhileAStudioWorldReadsThePack() throws Exception {
        Object folder = identity("");
        Object unchanged = identity("regions/starter.json");
        AtomicInteger seen = new AtomicInteger();
        open.add(new OpenStudios.Studio(root, () -> {
            boolean ready = Files.exists(root.resolve("biomes/ridge/cold.json"))
                    && !Files.exists(root.resolve("biomes/unused.json"));
            seen.addAndGet(ready ? 1 : 100);
            return CompletableFuture.completedFuture(null);
        }));

        EditorApply.Applied answer = apply(request());

        assertEquals("the reload follows the last file", 1, seen.get());
        assertEquals(new JsonArray(), answer.hotload());
        assertEquals(PackReader.fresh(pack.source), answer.pack());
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
        assertEquals(List.of(EditorChanges.State.CHECKING, EditorChanges.State.WRITING, EditorChanges.State.RELOADING), steps);
    }

    @Test public void aFailingWriteRestoresTheBackup() throws IOException {
        openStudio(root, CompletableFuture.completedFuture(null));
        EditorApply.Change request = request();
        AtomicInteger checks = new AtomicInteger();

        // The staged copy of the second file is gone when the files are written.
        assertThrows(IOException.class, () -> apply(request, () -> {
            checks.incrementAndGet();
            removeStaged("biomes/ridge/cold.json");
            return true;
        }));

        assertTrue(checks.get() > 1);
        assertUntouched();
        assertEquals(request.revision(), revision());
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

    @Test public void aFailedReloadIsReturnedAndTheFilesStay() throws Exception {
        openStudio(root, CompletableFuture.failedFuture(new IllegalStateException("Studio pack update is invalid: no biome")));

        EditorApply.Applied answer = apply(request());

        assertEquals("[\"Studio pack update is invalid: no biome\"]", answer.hotload().toString());
        assertTrue(Files.readString(root.resolve("biomes/starter.json")).contains("Highlands"));
        assertTrue(Files.exists(backup(answer)));
    }

    @Test public void aStaleRevisionIsRefusedWhileAStudioIsOpen() throws IOException {
        openStudio(root, CompletableFuture.completedFuture(null));
        EditorApply.Change request = request();
        PlainPack.write(root, "generators/flat.json", "{ \"seed\": 311 }");

        assertEquals(revision(), refused(EditorApply.CONFLICT, request).extra().get("revision").getAsString());

        assertUntouched();
        assertEquals(0, reloads.get());
        assertEquals(List.of(), besidePack());
    }

    @Test public void anInvalidPackNeverReachesTheOpenStudio() throws IOException {
        openStudio(root, CompletableFuture.completedFuture(null));

        EditorError refused = refused(EditorApply.INVALID_PACK, request("regions/starter.json", "{ \"name\": \"Starter\", \"landBiomes\": [\"missing\"] }"));

        assertFalse(refused.extra().getAsJsonArray("problems").isEmpty());

        assertUntouched();
        assertEquals(0, reloads.get());
    }

    @Test public void aStudioOnAnotherPackDoesNotReload() throws Exception {
        Path other = packs.resolve("other");
        PlainPack.write(other);
        openStudio(other, CompletableFuture.completedFuture(null));

        EditorApply.Applied answer = apply(request());

        assertNull(answer.hotload());
        assertEquals(0, reloads.get());
        assertTrue(Files.readString(root.resolve("biomes/starter.json")).contains("Highlands"));
    }

    @Test public void aRunningWorldBlocksApplyWithAndWithoutAStudio() throws IOException {
        IrisData world = IrisData.get(root.toFile());
        Engine engine = mock(Engine.class);
        world.registerEngine(engine);
        try {
            refused(EditorApply.PACK_ACTIVE, request());
            openStudio(root, CompletableFuture.completedFuture(null));
            refused(EditorApply.PACK_ACTIVE, request());
        } finally {
            world.unregisterEngine(engine);
        }

        assertUntouched();
        assertEquals(0, reloads.get());
    }

    @Test public void anEndedPairingWritesNothing() throws IOException {
        openStudio(root, CompletableFuture.completedFuture(null));
        AtomicInteger checks = new AtomicInteger();

        assertThrows(EditorError.class, () -> apply(request(), () -> checks.getAndIncrement() == 0));

        assertEquals(2, checks.get());
        assertUntouched();
        assertEquals(0, backups());
    }

    @Test public void aFileMovesWithoutAnUpload() throws Exception {
        Map<String, Optional<String>> files = new TreeMap<>(Map.of("biomes/unused.json", Optional.empty(),
                "biomes/ridge/moved.json", Optional.of(PackReader.fresh(pack.source).files().get("biomes/unused.json").sha256())));

        apply(new EditorApply.Change(pack.source, revision(), files));

        assertEquals(PlainPack.plains("Unused"), Files.readString(root.resolve("biomes/ridge/moved.json")));
        assertFalse(Files.exists(root.resolve("biomes/unused.json")));
    }

    @Test public void contentsNobodyUploadedAreNamed() throws IOException {
        EditorApply.Change request = request();
        uploads.clear();

        JsonArray missing = refused(EditorError.Code.INVALID_REQUEST, request).extra().getAsJsonArray("missing");

        assertEquals(2, missing.size());
        assertUntouched();
    }

    @Test public void aChangeThatChangesNothingIsRefused() throws IOException {
        Map<String, Optional<String>> same = Map.of("biomes/starter.json", upload(PlainPack.plains("Starter")));
        refused(EditorError.Code.INVALID_REQUEST, new EditorApply.Change(pack.source, revision(), same));
        refused(EditorError.Code.INVALID_REQUEST, new EditorApply.Change(pack.source, revision(), Map.of("biomes/missing.json", Optional.empty())));
        assertEquals(0, backups());
    }

    @Test public void jsonThatIsNoneIsNamedWithItsFile() throws IOException {
        for (String text : List.of("[]", "{'name':1,}", "{\"name\":1,\"name\":2}", "")) {
            String problem = refused(EditorApply.INVALID_PACK, request("biomes/starter.json", text)).extra().getAsJsonArray("problems").get(0).getAsString();
            assertTrue(problem, problem.startsWith("biomes/starter.json: "));
        }
        assertUntouched();
    }

    @Test public void aFileInUpperCaseIsCheckedLikeTheOthers() throws Exception {
        PlainPack.write(root, "entities/Zombie.JSON", "{}");
        PlainPack.write(root, "objects/House.IOB", "");
        String problem = refused(EditorApply.INVALID_PACK, request("entities/Zombie.JSON", "{\"name\":1,\"name\":2}")).extra().getAsJsonArray("problems").get(0).getAsString();
        assertTrue(problem, problem.startsWith("entities/Zombie.JSON: "));
        problem = refused(EditorApply.INVALID_PACK, request("objects/House.IOB", "no object")).extra().toString();
        assertTrue(problem, problem.contains("objects/House.IOB"));
        EditorError scope = refused(EditorError.Code.SCOPE_MISSING, request("entities/Zombie.JSON", "{\"rawCommands\":[{\"commands\":[\"op Eve\"]}]}"));
        assertEquals("[\"entities/Zombie.JSON\"]", scope.extra().get("files").toString());
        assertUntouched();
    }

    @Test public void anOldFolderOfAPackUpdateIsNoReasonToPutThePackBack() throws IOException {
        PlainPack.write(packs, ".demo.backup-0f6c1f0e-3c5a-4b1e-9a51-2f6f0f3f7a10/biomes/starter.json", PlainPack.plains("Ancient"));
        AtomicInteger checks = new AtomicInteger();

        // The pairing ends once the new pack is in its place, so the change is taken back.
        assertThrows(EditorError.class, () -> apply(request(), () -> checks.incrementAndGet() < 3));

        assertEquals("the check after the change", 3, checks.get());
        assertUntouched();
        assertEquals(List.of(".backups", ".demo.backup-0f6c1f0e-3c5a-4b1e-9a51-2f6f0f3f7a10"), besidePack());
    }

    @Test public void filesThatRunCommandsNeedTheirScope() throws Exception {
        EditorApply.Change request = request("biomes/starter.json", PlainPack.speaking("Highlands"));

        EditorError refused = refused(EditorError.Code.SCOPE_MISSING, request);

        assertEquals("{\"scope\":\"apply:commands\",\"files\":[\"biomes/starter.json\"]}", refused.extra().toString());
        assertUntouched();
        commands = true;
        apply(request);
        assertTrue(Files.readString(root.resolve("biomes/starter.json")).contains("say hi"));
        commands = false;
        apply(new EditorApply.Change(pack.source, revision(), Map.of("biomes/ridge/cold.json", Optional.empty())));
        assertTrue("a file that was there stays", Files.readString(root.resolve("biomes/starter.json")).contains("say hi"));
    }
}
