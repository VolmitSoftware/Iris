package art.arcane.iris.pack.datapack;

import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;
import org.junit.Assume;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DatapackReapplyBlockingTest extends DatapackIngestSupport {
    @Test
    public void reapplyRecoveryFailurePreservesEvidenceAndBlocksCompilation() throws Exception {
        File root = temporaryFolder.newFolder("blocked-reapply-root");
        File scratch = new File(root, ".iris-datapack-install");
        assertTrue(scratch.mkdirs());
        File backup = new File(scratch, "managed-backup-" + UUID.randomUUID());
        assertTrue(backup.mkdirs());
        File evidence = new File(backup, "prior.dat");
        Files.writeString(evidence.toPath(), "prior", StandardCharsets.UTF_8);

        assertFalse(DatapackStagingReapply.recoverBeforeReapply(root, List.of()));

        assertEquals("prior", Files.readString(evidence.toPath(), StandardCharsets.UTF_8));
        assertTrue(backup.isDirectory());
    }

    @Test
    public void reapplyInstallFailurePreservesTheTargetAndBlocksCompilation() throws Exception {
        File root = temporaryFolder.newFolder("blocked-reapply-install-root");
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        writeManifest(root, entry);
        File stagingRoot = new File(root, "staging");
        File staging = new File(stagingRoot, entry.id);
        writeManagedDatapack(staging, entry, "staged");
        File world = temporaryFolder.newFolder("blocked-reapply-install-world");
        File target = new File(world, entry.id);
        assertTrue(target.mkdirs());
        Files.writeString(new File(target, "pack.mcmeta").toPath(), """
                {"pack":{"description":"test","pack_format":88}}
                """, StandardCharsets.UTF_8);
        File userFile = new File(target, "user-edit.txt");
        Files.writeString(userFile.toPath(), "preserve", StandardCharsets.UTF_8);
        KList<File> worlds = new KList<>();
        worlds.add(world);

        assertFalse(DatapackStagingReapply.reapplyStagedDirectories(
                root, stagingRoot, worlds, false));

        assertEquals("preserve", Files.readString(userFile.toPath(), StandardCharsets.UTF_8));
        assertTrue(staging.isDirectory());
    }

    @Test
    public void unusableCommittedStagingBlocksCompilation() throws Exception {
        File root = temporaryFolder.newFolder("blocked-corrupt-staging-root");
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        writeManifest(root, entry);
        File stagingRoot = new File(root, "staging");
        File staging = new File(stagingRoot, entry.id);
        writeManagedDatapack(staging, entry, "staged");
        Files.writeString(
                new File(staging, "corrupt.txt").toPath(),
                "corrupt",
                StandardCharsets.UTF_8
        );
        File world = temporaryFolder.newFolder("blocked-corrupt-staging-world");
        KList<File> worlds = new KList<>();
        worlds.add(world);

        assertFalse(DatapackStagingReapply.reapplyStagedDirectories(
                root, stagingRoot, worlds, false));

        assertFalse(new File(world, entry.id).exists());
        assertEquals("corrupt", Files.readString(
                new File(staging, "corrupt.txt").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void missingCommittedStagingBlocksAbsentAndStaleWorldInstalls() throws Exception {
        File root = temporaryFolder.newFolder("blocked-missing-staging-root");
        DatapackIngestService.Entry entry = entry("managed", "v2", "2", "new-sha");
        writeManifest(root, entry);
        File stagingRoot = new File(root, "staging");
        assertTrue(stagingRoot.mkdirs());
        File absentWorld = temporaryFolder.newFolder("blocked-missing-staging-absent-world");
        File staleWorld = temporaryFolder.newFolder("blocked-missing-staging-stale-world");
        DatapackIngestService.Entry stale = entry("managed", "v1", "1", "old-sha");
        File staleTarget = new File(staleWorld, entry.id);
        writeManagedDatapack(staleTarget, stale, "old");
        KList<File> worlds = new KList<>();
        worlds.add(absentWorld);
        worlds.add(staleWorld);

        assertFalse(DatapackStagingReapply.reapplyStagedDirectories(
                root, stagingRoot, worlds, false));

        assertFalse(new File(absentWorld, entry.id).exists());
        assertEquals("old", Files.readString(
                new File(staleTarget, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertFalse(new File(stagingRoot, entry.id).exists());
    }

    @Test
    public void absentStagingRootBlocksACommittedManifest() throws Exception {
        File root = temporaryFolder.newFolder("absent-staging-committed-root");
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        writeManifest(root, entry);
        File stagingRoot = new File(root, "staging");

        DatapackIngestService.ReapplyOutcome outcome =
                DatapackStagingReapply.reapplyStagingRootOutcome(
                        root,
                        stagingRoot,
                        new KList<>(),
                        false);

        assertEquals(DatapackIngestService.ReapplyStatus.FAILED, outcome.status());
        assertFalse(outcome.succeeded());
        assertTrue(outcome.failure().orElseThrow().getMessage().contains(stagingRoot.getPath()));
    }

    @Test
    public void absentStagingRootIsAllowedForAnEmptyManifest() throws Exception {
        File root = temporaryFolder.newFolder("absent-staging-empty-root");
        writeManifest(root, null);
        File stagingRoot = new File(root, "staging");

        assertTrue(DatapackStagingReapply.reapplyStagingRoot(
                root, stagingRoot, new KList<>(), false));
    }

    @Test
    public void unsafeStagingRootsBlockReapply() throws Exception {
        File root = temporaryFolder.newFolder("unsafe-staging-root");
        writeManifest(root, null);
        File regularFile = new File(root, "staging-file");
        Files.writeString(regularFile.toPath(), "unsafe", StandardCharsets.UTF_8);
        assertFalse(DatapackStagingReapply.reapplyStagingRoot(
                root, regularFile, new KList<>(), false));

        File linkTarget = temporaryFolder.newFolder("unsafe-staging-link-target");
        Path symbolicLink = new File(root, "staging-link").toPath();
        try {
            Files.createSymbolicLink(symbolicLink, linkTarget.toPath());
        } catch (IOException | UnsupportedOperationException unavailable) {
            Assume.assumeNoException(unavailable);
        }
        assertFalse(DatapackStagingReapply.reapplyStagingRoot(
                root, symbolicLink.toFile(), new KList<>(), false));
    }
}
