package art.arcane.iris.pack.datapack;

import art.arcane.iris.structure.authoring.StructureKey;
import art.arcane.iris.structure.authoring.StructureTransactionWriter;
import art.arcane.iris.structure.authoring.StructureWriteMode;
import art.arcane.iris.structure.authoring.StructureWriteResult;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.collection.KList;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class DatapackRemovalTest extends DatapackIngestSupport {
    @Test
    public void removalRequiresMatchingIrisOwnership() throws Exception {
        File unmanaged = datapackDirectory("unmanaged");
        try {
            DatapackOwnership.deleteOwnedDirectory(unmanaged, "unmanaged");
            fail("Expected unmanaged datapack removal to be rejected");
        } catch (Exception expected) {
            assertTrue(expected.getMessage().contains("ownership marker"));
        }
        assertTrue(unmanaged.isDirectory());

        File managed = datapackDirectory("managed");
        DatapackIngestService.Entry entry = new DatapackIngestService.Entry();
        entry.id = "managed";
        entry.url = "https://example.test/managed.zip";
        entry.versionId = "version";
        entry.versionNumber = "1";
        entry.sha1 = "hash";
        DatapackOwnership.writeOwnership(managed, entry);

        assertTrue(DatapackOwnership.deleteOwnedDirectory(managed, "managed"));
        assertFalse(managed.exists());
    }

    @Test
    public void removalRefusesSymbolicLinkTargets() throws Exception {
        File outside = datapackDirectory("outside");
        File link = new File(temporaryFolder.getRoot(), "linked-pack");
        Files.createSymbolicLink(link.toPath(), outside.toPath());

        try {
            DatapackOwnership.deleteOwnedDirectory(link, "outside");
            fail("Expected symbolic-link removal to be rejected");
        } catch (Exception expected) {
            assertTrue(expected.getMessage().contains("symbolic-link"));
        }
        assertTrue(new File(outside, "pack.mcmeta").isFile());
    }

    @Test
    public void removalRefusesModifiedManagedDirectories() throws Exception {
        File managed = datapackDirectory("modified-managed");
        DatapackIngestService.Entry entry = new DatapackIngestService.Entry();
        entry.id = "modified-managed";
        entry.url = "https://example.test/modified.zip";
        DatapackOwnership.writeOwnership(managed, entry);
        Files.writeString(new File(managed, "user-edit.txt").toPath(), "preserve", StandardCharsets.UTF_8);

        try {
            DatapackOwnership.deleteOwnedDirectory(managed, entry.id);
            fail("Expected modified managed datapack removal to be rejected");
        } catch (Exception expected) {
            assertTrue(expected.getMessage().contains("modified or corrupt"));
        }
        assertEquals("preserve", Files.readString(new File(managed, "user-edit.txt").toPath()));
    }

    @Test
    public void malformedRemovalIdCannotAliasARealManagedId() throws Exception {
        File root = temporaryFolder.newFolder("removal-invalid-id-root");
        Files.writeString(new File(root, "manifest.json").toPath(), """
                {"entries":[{"url":"https://example.test/pack.zip","id":"datapack"}]}
                """, StandardCharsets.UTF_8);
        DatapackIngestService.Entry entry = new DatapackIngestService.Entry();
        entry.id = "datapack";
        entry.url = "https://example.test/pack.zip";
        File staging = new File(new File(root, "staging"), entry.id);
        writeManagedDatapack(staging, entry);

        assertFalse(DatapackRemoval.removeLocked(null, "!!!", root, List.of()));
        assertTrue(staging.isDirectory());
        assertTrue(Files.readString(new File(root, "manifest.json").toPath()).contains("datapack"));
    }

    @Test
    public void malformedManifestIdCannotAliasARealManagedDirectory() throws Exception {
        File root = temporaryFolder.newFolder("malformed-manifest-id-root");
        Files.writeString(new File(root, "manifest.json").toPath(), """
                {"entries":[{"url":"https://example.test/managed.zip","id":"../managed"}]}
                """, StandardCharsets.UTF_8);
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        File staging = new File(new File(root, "staging"), entry.id);
        writeManagedDatapack(staging, entry);

        assertFalse(DatapackRemoval.removeLocked(null, entry.id, root, List.of()));

        assertTrue(staging.isDirectory());
    }

    @Test
    public void ownershipMarkersRejectUnsafeManagedIds() throws Exception {
        File managed = datapackDirectory("unsafe-ownership-id");
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        entry.id = "../managed";

        try {
            DatapackOwnership.writeOwnership(managed, entry);
            fail("Expected unsafe ownership id to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("ownership identity"));
        }
        assertFalse(new File(managed, ".iris-managed.json").exists());
    }

    @Test
    public void removalRefusesSymbolicLinkDatapacksContainer() throws Exception {
        File root = temporaryFolder.newFolder("removal-link-container-root");
        Files.writeString(new File(root, "manifest.json").toPath(), """
                {"entries":[{"url":"https://example.test/managed.zip","id":"managed"}]}
                """, StandardCharsets.UTF_8);
        DatapackIngestService.Entry entry = new DatapackIngestService.Entry();
        entry.id = "managed";
        entry.url = "https://example.test/managed.zip";
        File outside = temporaryFolder.newFolder("removal-link-container-outside");
        File outsideTarget = new File(outside, entry.id);
        writeManagedDatapack(outsideTarget, entry);
        File linkedContainer = new File(temporaryFolder.getRoot(), "linked-datapacks-container");
        Files.createSymbolicLink(linkedContainer.toPath(), outside.toPath());

        assertFalse(DatapackRemoval.removeLocked(null, entry.id, root, List.of(linkedContainer)));
        assertTrue(outsideTarget.isDirectory());
    }

    @Test
    public void removalPreflightFailurePreservesEditableImportInventoryAndManifest() throws Exception {
        File root = temporaryFolder.newFolder("removal-preflight-root");
        File manifest = new File(root, "manifest.json");
        String manifestJson = """
                {"entries":[{"url":"https://example.test/managed.zip","id":"managed",
                "importedTargets":{"/missing/editable-pack":"revision"},
                "importedBundles":{"/missing/editable-pack":{"iris:owned":"example:owned"}}}]}
                """;
        Files.writeString(manifest.toPath(), manifestJson, StandardCharsets.UTF_8);

        File worldDatapacks = temporaryFolder.newFolder("removal-preflight-world");
        File unmanagedTarget = new File(worldDatapacks, "managed");
        assertTrue(unmanagedTarget.mkdirs());
        Files.writeString(new File(unmanagedTarget, "pack.mcmeta").toPath(), """
                {"pack":{"description":"test","pack_format":88}}
                """, StandardCharsets.UTF_8);
        KList<File> worlds = new KList<>();
        worlds.add(worldDatapacks);

        assertFalse(DatapackRemoval.removeLocked(null, "managed", root, worlds));
        assertEquals(manifestJson, Files.readString(manifest.toPath(), StandardCharsets.UTF_8));
        assertTrue(unmanagedTarget.isDirectory());
    }

    @Test
    public void laterDirectoryMoveFailureRestoresEveryEditableBundleAndLeavesManifestUntouched() throws Exception {
        File root = temporaryFolder.newFolder("removal-transaction-root");
        File editablePack = temporaryFolder.newFolder("removal-transaction-editable");
        StructureKey alphaKey = StructureKey.parse("iris:alpha");
        StructureKey zetaKey = StructureKey.parse("iris:zeta");
        StructureKey alphaSource = StructureKey.parse("example:alpha");
        StructureKey zetaSource = StructureKey.parse("example:zeta");
        StructureTransactionWriter writer = new StructureTransactionWriter(editablePack.toPath());
        StructureWriteResult alphaWrite = writer.writeManagedDatapack(
                importedBundle(alphaKey, alphaSource, "alpha"),
                StructureWriteMode.ADD_ONLY
        );
        StructureWriteResult zetaWrite = writer.writeManagedDatapack(
                importedBundle(zetaKey, zetaSource, "zeta"),
                StructureWriteMode.ADD_ONLY
        );
        assertEquals(StructureWriteResult.Status.ADDED, alphaWrite.status());
        assertEquals(StructureWriteResult.Status.ADDED, zetaWrite.status());

        String editablePath = editablePack.getAbsolutePath().replace("\\", "\\\\").replace("\"", "\\\"");
        String manifestJson = """
                {"entries":[{"url":"https://example.test/managed.zip","id":"managed",
                "importedTargets":{"%s":"revision"},
                "importedBundles":{"%s":{"iris:alpha":"example:alpha","iris:zeta":"example:zeta"}}}]}
                """.formatted(editablePath, editablePath);
        File manifest = new File(root, "manifest.json");
        Files.writeString(manifest.toPath(), manifestJson, StandardCharsets.UTF_8);

        DatapackIngestService.Entry entry = new DatapackIngestService.Entry();
        entry.id = "managed";
        entry.url = "https://example.test/managed.zip";
        File stagingTarget = new File(new File(root, "staging"), entry.id);
        writeManagedDatapack(stagingTarget, entry);
        File worldDatapacks = temporaryFolder.newFolder("removal-transaction-world");
        File worldTarget = new File(worldDatapacks, entry.id);
        writeManagedDatapack(worldTarget, entry);

        File blockedBackupRoot = new File(temporaryFolder.getRoot(), ".iris-datapack-remove");
        Files.writeString(blockedBackupRoot.toPath(), "block-directory-creation", StandardCharsets.UTF_8);
        KList<File> worlds = new KList<>();
        worlds.add(worldDatapacks);

        assertFalse(DatapackRemoval.removeLocked(null, entry.id, root, worlds));
        assertEquals(manifestJson, Files.readString(manifest.toPath(), StandardCharsets.UTF_8));
        assertEquals("alpha", Files.readString(new File(editablePack, "objects/alpha.iob").toPath()));
        assertEquals("zeta", Files.readString(new File(editablePack, "objects/zeta.iob").toPath()));
        assertTrue(Files.exists(writer.ownershipManifestPath(alphaKey)));
        assertTrue(Files.exists(writer.ownershipManifestPath(zetaKey)));
        assertTrue(stagingTarget.isDirectory());
        assertTrue(worldTarget.isDirectory());
    }

    @Test
    public void successfulRemovalCommitsEditableBundlesDirectoriesAndManifestTogether() throws Exception {
        File root = temporaryFolder.newFolder("removal-commit-root");
        File editablePack = temporaryFolder.newFolder("removal-commit-editable");
        StructureKey targetKey = StructureKey.parse("iris:owned");
        StructureKey sourceKey = StructureKey.parse("example:owned");
        StructureTransactionWriter writer = new StructureTransactionWriter(editablePack.toPath());
        StructureWriteResult write = writer.writeManagedDatapack(
                importedBundle(targetKey, sourceKey, "owned"),
                StructureWriteMode.ADD_ONLY
        );
        assertEquals(StructureWriteResult.Status.ADDED, write.status());

        String editablePath = editablePack.getAbsolutePath().replace("\\", "\\\\").replace("\"", "\\\"");
        File manifest = new File(root, "manifest.json");
        Files.writeString(manifest.toPath(), """
                {"entries":[{"url":"https://example.test/managed.zip","id":"managed",
                "importedTargets":{"%s":"revision"},
                "importedBundles":{"%s":{"iris:owned":"example:owned"}}}]}
                """.formatted(editablePath, editablePath), StandardCharsets.UTF_8);

        DatapackIngestService.Entry entry = new DatapackIngestService.Entry();
        entry.id = "managed";
        entry.url = "https://example.test/managed.zip";
        File stagingTarget = new File(new File(root, "staging"), entry.id);
        writeManagedDatapack(stagingTarget, entry);
        File worldDatapacks = temporaryFolder.newFolder("removal-commit-world");
        File worldTarget = new File(worldDatapacks, entry.id);
        writeManagedDatapack(worldTarget, entry);
        KList<File> worlds = new KList<>();
        worlds.add(worldDatapacks);

        assertTrue(DatapackRemoval.removeLocked(null, entry.id, root, worlds));
        assertFalse(Files.exists(new File(editablePack, "objects/owned.iob").toPath()));
        assertFalse(Files.exists(writer.ownershipManifestPath(targetKey)));
        assertFalse(stagingTarget.exists());
        assertFalse(worldTarget.exists());
        assertFalse(Files.readString(manifest.toPath(), StandardCharsets.UTF_8).contains("managed"));
    }

    @Test
    public void removalPreservesAnOrdinaryEditableBundleWithMatchingInventory() throws Exception {
        File root = temporaryFolder.newFolder("ordinary-editable-removal-root");
        File editablePack = temporaryFolder.newFolder("ordinary-editable-removal-pack");
        StructureKey targetKey = StructureKey.parse("iris:owned");
        StructureKey sourceKey = StructureKey.parse("example:owned");
        StructureTransactionWriter writer = new StructureTransactionWriter(editablePack.toPath());
        assertEquals(StructureWriteResult.Status.ADDED, writer.write(
                importedBundle(targetKey, sourceKey, "ordinary"),
                StructureWriteMode.ADD_ONLY
        ).status());
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        String targetId = editablePack.getAbsolutePath();
        entry.importedTargets.put(targetId, "revision");
        entry.importedBundles.put(targetId, Map.of(targetKey.value(), sourceKey.value()));
        writeManifest(root, entry);

        assertTrue(DatapackRemoval.removeLocked(null, entry.id, root, List.of()));

        assertEquals("ordinary", Files.readString(new File(editablePack, "objects/owned.iob").toPath()));
        assertTrue(Files.exists(writer.ownershipManifestPath(targetKey)));
    }

    @Test
    public void removingOneDatapackPreservesAStillClaimedEditableBundle() throws Exception {
        File root = temporaryFolder.newFolder("shared-removal-root");
        File editablePack = temporaryFolder.newFolder("shared-removal-editable");
        StructureKey targetKey = StructureKey.parse("iris:owned");
        StructureKey sourceKey = StructureKey.parse("example:owned");
        StructureTransactionWriter writer = new StructureTransactionWriter(editablePack.toPath());
        assertEquals(StructureWriteResult.Status.ADDED, writer.writeManagedDatapack(
                importedBundle(targetKey, sourceKey, "owned"),
                StructureWriteMode.ADD_ONLY
        ).status());

        String targetId = editablePack.getAbsolutePath();
        DatapackIngestService.Entry removed = entry("removed", "v1", "1", "sha-one");
        removed.importedTargets.put(targetId, "revision-one");
        removed.importedBundles.put(targetId, Map.of("iris:owned", "example:owned"));
        DatapackIngestService.Entry retained = entry("retained", "v1", "1", "sha-two");
        retained.importedTargets.put(targetId, "revision-two");
        retained.importedBundles.put(targetId, Map.of("iris:owned", "example:owned"));
        retained.structuresImported = true;
        Files.writeString(new File(root, "manifest.json").toPath(),
                new Gson().toJson(Map.of("entries", List.of(removed, retained))),
                StandardCharsets.UTF_8);

        assertTrue(DatapackRemoval.removeLocked(null, removed.id, root, List.of()));

        assertEquals("owned", Files.readString(new File(editablePack, "objects/owned.iob").toPath()));
        assertTrue(Files.exists(writer.ownershipManifestPath(targetKey)));
        JsonObject retainedJson = JsonParser.parseString(Files.readString(
                        new File(root, "manifest.json").toPath(), StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject();
        assertEquals("retained", retainedJson.get("id").getAsString());
        assertFalse(retainedJson.getAsJsonObject("importedTargets").has(targetId));
        assertFalse(retainedJson.get("structuresImported").getAsBoolean());
    }

    @Test
    public void removalPreservesAKeyCollisionAndInvalidatesTheDifferentRetainedSource() throws Exception {
        File root = temporaryFolder.newFolder("collision-removal-root");
        File editablePack = temporaryFolder.newFolder("collision-removal-editable");
        StructureKey targetKey = StructureKey.parse("iris:foo_a_b");
        StructureKey currentSource = StructureKey.parse("foo:a/b");
        StructureTransactionWriter writer = new StructureTransactionWriter(editablePack.toPath());
        assertEquals(StructureWriteResult.Status.ADDED, writer.writeManagedDatapack(
                importedBundle(targetKey, currentSource, "current"),
                StructureWriteMode.ADD_ONLY
        ).status());

        String targetId = editablePack.getAbsolutePath();
        DatapackIngestService.Entry removed = entry("removed", "v1", "1", "sha-one");
        removed.importedTargets.put(targetId, "revision-one");
        removed.importedBundles.put(targetId, Map.of("iris:foo_a_b", "foo:a/b"));
        DatapackIngestService.Entry retained = entry("retained", "v1", "1", "sha-two");
        retained.importedTargets.put(targetId, "revision-two");
        retained.importedBundles.put(targetId, Map.of("iris:foo_a_b", "foo:a_b"));
        retained.structuresImported = true;
        Files.writeString(new File(root, "manifest.json").toPath(),
                new Gson().toJson(Map.of("entries", List.of(removed, retained))),
                StandardCharsets.UTF_8);

        assertTrue(DatapackRemoval.removeLocked(null, removed.id, root, List.of()));

        assertEquals("current", Files.readString(new File(editablePack, "objects/foo_a_b.iob").toPath()));
        JsonObject retainedJson = JsonParser.parseString(Files.readString(
                        new File(root, "manifest.json").toPath(), StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject();
        assertFalse(retainedJson.getAsJsonObject("importedTargets").has(targetId));
        assertFalse(retainedJson.get("structuresImported").getAsBoolean());
    }

    @Test
    public void failedUnrelatedCleanupStillInvalidatesARetainedCollisionOwner() throws Exception {
        File editablePack = temporaryFolder.newFolder("failed-collision-cleanup-editable");
        StructureKey collisionTarget = StructureKey.parse("iris:foo_a_b");
        StructureKey removedCollisionSource = StructureKey.parse("foo:a/b");
        StructureKey staleTarget = StructureKey.parse("iris:stale");
        StructureKey staleSource = StructureKey.parse("old:stale");
        StructureTransactionWriter writer = new StructureTransactionWriter(editablePack.toPath());
        assertEquals(StructureWriteResult.Status.ADDED, writer.writeManagedDatapack(
                importedBundle(collisionTarget, removedCollisionSource, "current"),
                StructureWriteMode.ADD_ONLY
        ).status());
        assertEquals(StructureWriteResult.Status.ADDED, writer.writeManagedDatapack(
                importedBundle(staleTarget, staleSource, "stale"),
                StructureWriteMode.ADD_ONLY
        ).status());
        Files.writeString(
                new File(editablePack, "objects/stale.iob").toPath(),
                "modified",
                StandardCharsets.UTF_8
        );

        String targetId = editablePack.getAbsolutePath();
        DatapackIngestService.Entry removed = entry("removed", "v1", "1", "sha-one");
        removed.importedTargets.put(targetId, "removed-revision");
        removed.importedBundles.put(targetId, Map.of(
                collisionTarget.value(), removedCollisionSource.value(),
                staleTarget.value(), staleSource.value()
        ));
        DatapackIngestService.Entry retained = entry("retained", "v1", "1", "sha-two");
        retained.structureKeys = List.of("foo:a_b");
        retained.importedTargets.put(targetId, "retained-revision");
        retained.importAttempts.put(targetId, "retained-attempt");
        retained.importedBundles.put(targetId, Map.of(collisionTarget.value(), "foo:a_b"));
        retained.structuresImported = true;
        IrisData data = mock(IrisData.class);
        when(data.getDataFolder()).thenReturn(editablePack);

        boolean cleaned = DatapackStructureImports.cleanupRemovedImports(
                data,
                targetId,
                Set.of(retained.url),
                List.of(removed, retained),
                Map.of(retained.url, retained)
        );

        assertFalse(cleaned);
        assertEquals("modified", Files.readString(
                new File(editablePack, "objects/stale.iob").toPath(), StandardCharsets.UTF_8));
        assertFalse(retained.importedTargets.containsKey(targetId));
        assertFalse(retained.importAttempts.containsKey(targetId));
        assertFalse(retained.structuresImported);
    }

    @Test
    public void removalIgnoresAGlobalCollisionNeverImportedIntoThatTarget() throws Exception {
        File root = temporaryFolder.newFolder("nonparticipating-collision-removal-root");
        File editablePack = temporaryFolder.newFolder("nonparticipating-collision-removal-editable");
        StructureKey targetKey = StructureKey.parse("iris:foo_a_b");
        StructureKey currentSource = StructureKey.parse("foo:a/b");
        StructureTransactionWriter writer = new StructureTransactionWriter(editablePack.toPath());
        assertEquals(StructureWriteResult.Status.ADDED, writer.writeManagedDatapack(
                importedBundle(targetKey, currentSource, "current"),
                StructureWriteMode.ADD_ONLY
        ).status());

        String targetId = editablePack.getAbsolutePath();
        DatapackIngestService.Entry removed = entry("removed", "v1", "1", "sha-one");
        removed.importedTargets.put(targetId, "revision-one");
        removed.importedBundles.put(targetId, Map.of("iris:foo_a_b", "foo:a/b"));
        DatapackIngestService.Entry unrelated = entry("unrelated", "v1", "1", "sha-two");
        unrelated.structureKeys = List.of("foo:a_b");
        Files.writeString(new File(root, "manifest.json").toPath(),
                new Gson().toJson(Map.of("entries", List.of(removed, unrelated))),
                StandardCharsets.UTF_8);

        assertTrue(DatapackRemoval.removeLocked(null, removed.id, root, List.of()));

        assertFalse(Files.exists(new File(editablePack, "objects/foo_a_b.iob").toPath()));
        assertFalse(Files.exists(writer.ownershipManifestPath(targetKey)));
        assertTrue(Files.readString(new File(root, "manifest.json").toPath(), StandardCharsets.UTF_8)
                .contains("unrelated"));
    }

    @Test
    public void removalSkipsEditableBundlesNowOwnedByAnotherSource() throws Exception {
        File root = temporaryFolder.newFolder("mismatched-removal-root");
        File editablePack = temporaryFolder.newFolder("mismatched-removal-editable");
        StructureKey targetKey = StructureKey.parse("iris:owned");
        StructureKey actualSource = StructureKey.parse("other:owner");
        StructureTransactionWriter writer = new StructureTransactionWriter(editablePack.toPath());
        assertEquals(StructureWriteResult.Status.ADDED, writer.writeManagedDatapack(
                importedBundle(targetKey, actualSource, "other"),
                StructureWriteMode.ADD_ONLY
        ).status());

        DatapackIngestService.Entry removed = entry("removed", "v1", "1", "sha");
        String targetId = editablePack.getAbsolutePath();
        removed.importedTargets.put(targetId, "revision");
        removed.importedBundles.put(targetId, Map.of("iris:owned", "example:former"));
        DatapackIngestService.Entry retained = entry("retained", "v1", "1", "retained-sha");
        retained.importedTargets.put(targetId, "retained-revision");
        retained.importedBundles.put(targetId, Map.of("iris:owned", "retained:desired"));
        retained.structuresImported = true;
        Files.writeString(new File(root, "manifest.json").toPath(),
                new Gson().toJson(Map.of("entries", List.of(removed, retained))),
                StandardCharsets.UTF_8);

        assertTrue(DatapackRemoval.removeLocked(null, removed.id, root, List.of()));

        assertEquals("other", Files.readString(new File(editablePack, "objects/owned.iob").toPath()));
        assertTrue(Files.exists(writer.ownershipManifestPath(targetKey)));
        JsonObject retainedJson = JsonParser.parseString(Files.readString(
                        new File(root, "manifest.json").toPath(), StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject();
        assertFalse(retainedJson.getAsJsonObject("importedTargets").has(targetId));
        assertFalse(retainedJson.get("structuresImported").getAsBoolean());
    }

    @Test
    public void removalInvalidatesRetainedClaimsWhenTheEditableTargetIsMissing() throws Exception {
        File root = temporaryFolder.newFolder("missing-editable-removal-root");
        File missing = new File(temporaryFolder.getRoot(), "missing-editable-removal-target");
        String targetId = missing.getAbsolutePath();
        DatapackIngestService.Entry removed = entry("removed", "v1", "1", "sha");
        removed.importedTargets.put(targetId, "removed-revision");
        removed.importedBundles.put(targetId, Map.of("iris:owned", "example:former"));
        DatapackIngestService.Entry retained = entry("retained", "v1", "1", "retained-sha");
        retained.importedTargets.put(targetId, "retained-revision");
        retained.importedBundles.put(targetId, Map.of("iris:owned", "retained:desired"));
        retained.structuresImported = true;
        Files.writeString(new File(root, "manifest.json").toPath(),
                new Gson().toJson(Map.of("entries", List.of(removed, retained))),
                StandardCharsets.UTF_8);

        assertTrue(DatapackRemoval.removeLocked(null, removed.id, root, List.of()));

        assertFalse(missing.exists());
        JsonObject retainedJson = JsonParser.parseString(Files.readString(
                        new File(root, "manifest.json").toPath(), StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject();
        assertFalse(retainedJson.getAsJsonObject("importedTargets").has(targetId));
        assertFalse(retainedJson.get("structuresImported").getAsBoolean());
    }
}
