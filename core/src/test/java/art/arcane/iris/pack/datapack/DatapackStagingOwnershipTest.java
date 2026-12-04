package art.arcane.iris.pack.datapack;

import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class DatapackStagingOwnershipTest extends DatapackIngestSupport {
    @Test
    public void manifestEntryDoesNotAdoptUnmarkedStaging() throws Exception {
        File staging = datapackDirectory("legacy-staging");
        DatapackIngestService.Entry entry = new DatapackIngestService.Entry();
        entry.id = "legacy-staging";
        entry.url = "https://example.test/legacy.zip";

        assertFalse(DatapackStagingGuard.isUsableStaging(staging, entry));
        assertFalse(new File(staging, ".iris-managed.json").exists());
    }

    @Test
    public void committedEmptyManifestDoesNotAdoptAnUncommittedStagingCandidate() throws Exception {
        File root = temporaryFolder.newFolder("uncommitted-staging-root");
        writeManifest(root, null);
        DatapackIngestService.Entry candidate = entry("candidate", "v1", "1", "sha");
        File staging = new File(new File(root, "staging"), candidate.id);
        writeManagedDatapack(staging, candidate);

        assertFalse(DatapackRemoval.removeLocked(null, candidate.id, root, List.of()));

        assertTrue(staging.isDirectory());
        assertFalse(Files.readString(new File(root, "manifest.json").toPath(), StandardCharsets.UTF_8)
                .contains(candidate.id));
    }

    @Test
    public void quarantinedCorruptManifestCanRecoverVerifiedManagedStaging() throws Exception {
        File root = temporaryFolder.newFolder("corrupt-manifest-recovery-root");
        Files.writeString(new File(root, "manifest.json").toPath(), "{broken", StandardCharsets.UTF_8);
        DatapackIngestService.Entry candidate = entry("candidate", "v1", "1", "sha");
        File staging = new File(new File(root, "staging"), candidate.id);
        writeManagedDatapack(staging, candidate);

        assertTrue(DatapackRemoval.removeLocked(null, candidate.id, root, List.of()));

        assertFalse(staging.exists());
        assertFalse(Files.readString(new File(root, "manifest.json").toPath(), StandardCharsets.UTF_8)
                .contains(candidate.id));
    }

    @Test
    public void stagingOwnershipHashDetectsPostInstallMutation() throws Exception {
        File staging = datapackDirectory("mutated-staging");
        DatapackIngestService.Entry entry = new DatapackIngestService.Entry();
        entry.id = "mutated-staging";
        entry.url = "https://example.test/mutated.zip";
        entry.structureKeys = List.of("original:structure");
        entry.templateKeys = List.of("original:template");
        DatapackOwnership.writeOwnership(staging, entry);
        Files.writeString(new File(staging, "unexpected.txt").toPath(), "changed", StandardCharsets.UTF_8);

        assertFalse(DatapackStagingGuard.isUsableStaging(staging, entry));
        assertEquals(List.of("original:structure"), entry.structureKeys);
        assertEquals(List.of("original:template"), entry.templateKeys);
    }

    @Test
    public void finderMetadataDoesNotInvalidateManagedStaging() throws Exception {
        File staging = datapackDirectory("finder-metadata-staging");
        File nested = new File(staging, "data/example");
        assertTrue(nested.mkdirs());
        DatapackIngestService.Entry entry = entry("finder-metadata-staging", "v1", "1", "sha");
        DatapackOwnership.writeOwnership(staging, entry);
        File rootMetadata = new File(staging, ".DS_Store");
        File nestedMetadata = new File(nested, ".DS_Store");
        Files.writeString(rootMetadata.toPath(), "finder", StandardCharsets.UTF_8);
        Files.writeString(nestedMetadata.toPath(), "finder", StandardCharsets.UTF_8);

        assertTrue(DatapackStagingGuard.isUsableStaging(staging, entry));
        assertFalse(rootMetadata.exists());
        assertFalse(nestedMetadata.exists());
    }

    @Test
    public void finderMetadataDirectoryCannotBypassManagedHashing() throws Exception {
        File staging = datapackDirectory("finder-metadata-directory");
        assertTrue(new File(staging, ".DS_Store").mkdir());
        DatapackIngestService.Entry entry = entry("finder-metadata-directory", "v1", "1", "sha");

        try {
            DatapackOwnership.writeOwnership(staging, entry);
            fail("Expected suspicious Finder metadata to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Suspicious Finder metadata"));
        }

        assertFalse(new File(staging, ".iris-managed.json").exists());
    }

    @Test
    public void nestedOwnershipNamedResourceRemainsInsideTheManagedHash() throws Exception {
        File staging = datapackDirectory("nested-ownership-resource");
        File nestedMarker = new File(
                staging, "data/test/worldgen/structure/.iris-managed.json");
        assertTrue(nestedMarker.getParentFile().mkdirs());
        Files.writeString(nestedMarker.toPath(), "original", StandardCharsets.UTF_8);
        DatapackIngestService.Entry entry = entry("nested-ownership-resource", "v1", "1", "sha");
        DatapackOwnership.writeOwnership(staging, entry);

        assertTrue(DatapackStagingGuard.isUsableStaging(staging, entry));
        Files.writeString(nestedMarker.toPath(), "changed", StandardCharsets.UTF_8);

        assertFalse(DatapackStagingGuard.isUsableStaging(staging, entry));
        try {
            DatapackOwnership.deleteOwnedDirectory(staging, entry.id);
            fail("Expected nested managed resource mutation to block deletion");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("modified or corrupt"));
        }
        assertEquals("changed", Files.readString(nestedMarker.toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void ownershipHashFramesFileBoundaries() throws Exception {
        File compact = datapackDirectory("hash-boundary-compact");
        File expanded = datapackDirectory("hash-boundary-expanded");
        Files.write(new File(compact, "a").toPath(), new byte[]{'x', (byte) 0xff, 'b', 0, 'y'});
        Files.write(new File(expanded, "a").toPath(), new byte[]{'x'});
        Files.write(new File(expanded, "b").toPath(), new byte[]{'y'});
        DatapackIngestService.Entry compactEntry = entry("compact", "v1", "1", "sha");
        DatapackIngestService.Entry expandedEntry = entry("expanded", "v1", "1", "sha");

        DatapackOwnership.writeOwnership(compact, compactEntry);
        DatapackOwnership.writeOwnership(expanded, expandedEntry);

        assertFalse(ownershipHash(compact).equals(ownershipHash(expanded)));
    }

    @Test
    public void ownershipHashIncludesEmptyDirectories() throws Exception {
        File managed = datapackDirectory("hash-empty-directory");
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        DatapackOwnership.writeOwnership(managed, entry);
        assertTrue(new File(managed, "user-directory").mkdir());

        try {
            DatapackOwnership.deleteOwnedDirectory(managed, entry.id);
            fail("Expected an added empty directory to invalidate ownership");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("modified or corrupt"));
        }
        assertTrue(managed.isDirectory());
    }

    @Test
    public void ownershipDirectoryHashRetainsGoldenFramingAndExclusions() throws Exception {
        File managed = temporaryFolder.newFolder("directory-hash-golden");
        Path data = managed.toPath().resolve("data");
        Path example = data.resolve("example");
        Files.createDirectories(example);
        Files.createDirectory(managed.toPath().resolve("empty"));
        Files.write(example.resolve("value.bin"), new byte[]{0, 1, 2, 3, (byte) 0xff});
        Files.writeString(
                managed.toPath().resolve("pack.mcmeta"),
                "{\"pack\":{\"description\":\"golden\",\"pack_format\":88}}",
                StandardCharsets.UTF_8);
        Files.writeString(managed.toPath().resolve("z.txt"), "Iris\n", StandardCharsets.UTF_8);
        Files.writeString(
                managed.toPath().resolve(".iris-managed.json"),
                "ignored ownership marker",
                StandardCharsets.UTF_8);
        Files.writeString(managed.toPath().resolve(".DS_Store"), "ignored root metadata");
        Files.writeString(data.resolve(".DS_Store"), "ignored nested metadata");
        DatapackIngestService.Entry entry = entry("golden", "v1", "1", "sha");

        DatapackOwnership.writeOwnership(managed, entry);

        String expected = "aa62ee4ed00f0393e637411686082f253ec65ff788839b12c30fc175e5b501fb";
        assertEquals(expected, ownershipHash(managed));

        Files.writeString(
                managed.toPath().resolve(".iris-managed.json"),
                "different ignored ownership marker",
                StandardCharsets.UTF_8);
        Files.writeString(managed.toPath().resolve(".DS_Store"), "different root metadata");
        Files.writeString(data.resolve(".DS_Store"), "different nested metadata");
        DatapackOwnership.writeOwnership(managed, entry);

        assertEquals(expected, ownershipHash(managed));
    }

    @Test
    public void failedUpdateStagingCannotBeAdoptedByTheCommittedManifest() throws Exception {
        File staging = datapackDirectory("candidate-staging");
        DatapackIngestService.Entry candidate = new DatapackIngestService.Entry();
        candidate.id = "candidate-staging";
        candidate.url = "https://example.test/candidate.zip";
        candidate.versionId = "v2";
        candidate.versionNumber = "2";
        candidate.sha1 = "new";
        candidate.structureKeys = List.of("candidate:new");
        DatapackOwnership.writeOwnership(staging, candidate);

        DatapackIngestService.Entry committed = new DatapackIngestService.Entry();
        committed.id = candidate.id;
        committed.url = candidate.url;
        committed.versionId = "v1";
        committed.versionNumber = "1";
        committed.sha1 = "old";
        committed.structureKeys = new ArrayList<>(List.of("committed:old"));

        assertFalse(DatapackStagingGuard.isUsableStaging(staging, committed));
        assertEquals(List.of("committed:old"), committed.structureKeys);
        assertTrue(Files.readString(new File(staging, ".iris-managed.json").toPath()).contains("v2"));
    }

    @Test
    public void installRefusesStagingChangedAfterOwnershipWasWritten() throws Exception {
        DatapackIngestService.Entry entry = new DatapackIngestService.Entry();
        entry.id = "changed-source";
        entry.url = "https://example.test/changed.zip";
        File staging = datapackDirectory("changed-source");
        DatapackOwnership.writeOwnership(staging, entry);
        Files.writeString(new File(staging, "late-change.txt").toPath(), "changed", StandardCharsets.UTF_8);
        KList<File> worlds = new KList<>();
        worlds.add(temporaryFolder.newFolder("changed-source-world"));

        try {
            DatapackInstall.install(staging, worlds, entry, false);
            fail("Expected modified staging to be rejected");
        } catch (Exception expected) {
            assertTrue(expected.getMessage().contains("committed manifest entry"));
        }
        assertFalse(new File(worlds.get(0), entry.id).exists());
    }

    @Test
    public void overrideStrippingFailsWhenAForbiddenTreeRemains() throws Exception {
        File datapack = datapackDirectory("failed-override-strip");
        File override = new File(datapack, "data/minecraft/worldgen/structure/test.json");
        assertTrue(override.getParentFile().mkdirs());
        Files.writeString(override.toPath(), "{}", StandardCharsets.UTF_8);

        try {
            DatapackPackMetadata.stripVanillaStructureOverrides(datapack, ignored -> {
            });
            fail("Expected a retained vanilla structure override to block installation");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("vanilla structure override tree"));
        }

        assertTrue(override.isFile());
        assertFalse(new File(datapack, ".iris-overrides-stripped").exists());
    }

    @Test
    public void failedUpdateCandidateCannotMutateCommittedManifestEntry() {
        DatapackIngestService.Entry committed = new DatapackIngestService.Entry();
        committed.versionId = "v1";
        committed.structureKeys = new ArrayList<>(List.of("test:old"));
        committed.importedTargets.put("pack", "old");
        committed.importAttempts.put("pack", "old-attempt");
        committed.importedBundles.put("pack", new HashMap<>(Map.of("iris:old", "test:old")));

        DatapackIngestService.Entry candidate = DatapackManifestStore.copyEntry(committed);
        candidate.versionId = "v2";
        candidate.structureKeys.add("test:new");
        candidate.importedTargets.put("pack", "new");
        candidate.importAttempts.put("pack", "new-attempt");
        candidate.importedBundles.get("pack").put("iris:new", "test:new");

        assertEquals("v1", committed.versionId);
        assertEquals(List.of("test:old"), committed.structureKeys);
        assertEquals("old", committed.importedTargets.get("pack"));
        assertEquals("old-attempt", committed.importAttempts.get("pack"));
        assertEquals(Map.of("iris:old", "test:old"), committed.importedBundles.get("pack"));
    }
}
