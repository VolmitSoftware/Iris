package art.arcane.iris.pack.datapack;

import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;
import org.junit.Assume;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class DatapackInstallPublicationTest extends DatapackIngestSupport {
    @Test
    public void multiWorldInstallPreflightsEveryTargetBeforePublishing() throws Exception {
        DatapackIngestService.Entry entry = new DatapackIngestService.Entry();
        entry.id = "managed";
        entry.url = "https://example.test/managed.zip";

        File staging = datapackDirectory("source");
        Files.writeString(new File(staging, "value.txt").toPath(), "new", StandardCharsets.UTF_8);
        DatapackOwnership.writeOwnership(staging, entry);

        File firstWorld = temporaryFolder.newFolder("first-world-datapacks");
        File firstTarget = new File(firstWorld, entry.id);
        assertTrue(firstTarget.mkdirs());
        Files.copy(new File(staging, "pack.mcmeta").toPath(), new File(firstTarget, "pack.mcmeta").toPath());
        Files.writeString(new File(firstTarget, "value.txt").toPath(), "old", StandardCharsets.UTF_8);
        DatapackOwnership.writeOwnership(firstTarget, entry);

        File secondWorld = temporaryFolder.newFolder("second-world-datapacks");
        File unmanagedTarget = new File(secondWorld, entry.id);
        assertTrue(unmanagedTarget.mkdirs());
        Files.copy(new File(staging, "pack.mcmeta").toPath(), new File(unmanagedTarget, "pack.mcmeta").toPath());
        Files.writeString(new File(unmanagedTarget, "value.txt").toPath(), "unmanaged", StandardCharsets.UTF_8);

        KList<File> worlds = new KList<>();
        worlds.add(firstWorld);
        worlds.add(secondWorld);
        try {
            DatapackInstall.install(staging, worlds, entry, false);
            fail("Expected unmanaged second target to abort the transaction");
        } catch (Exception expected) {
            assertTrue(expected.getMessage().contains("unmanaged datapack"));
        }

        assertEquals("old", Files.readString(new File(firstTarget, "value.txt").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void exactManagedTargetSkipsPreparedCopyAndScratch() throws Exception {
        DatapackIngestService.Entry entry = entry("exact-managed", "v1", "1", "sha");
        File staging = datapackDirectory("exact-managed-source");
        Files.writeString(new File(staging, "value.txt").toPath(), "same", StandardCharsets.UTF_8);
        DatapackOwnership.writeOwnership(staging, entry);

        File targetRoot = temporaryFolder.newFolder("exact-managed-target-root");
        File worldFolder = new File(targetRoot, "datapacks");
        assertTrue(worldFolder.mkdir());
        File target = new File(worldFolder, entry.id);
        writeManagedDatapack(target, entry, "same");
        File scratch = new File(targetRoot, ".iris-datapack-install");

        InstallPlan plan = DatapackInstallPlanner.prepareInstall(
                staging,
                worldFolder,
                entry,
                ownershipHash(staging),
                false,
                null
        );

        assertFalse(plan.publishRequired());
        assertFalse(plan.contentChanged());
        assertFalse(scratch.exists());
        assertTrue(plan.pending() == null || !plan.pending().exists());
    }

    @Test
    public void stagedMutationBeforePrecommitRejectsAndRollsBackPublishedWorlds() throws Exception {
        PreparedMixedInstall fixture = preparedMixedInstall("staged-precommit-mutation");
        Path stagedValue = new File(fixture.staging(), "value.txt").toPath();
        FileTime originalTime = Files.getLastModifiedTime(stagedValue);
        Files.writeString(stagedValue, "bad", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(stagedValue, originalTime);

        try {
            DatapackInstall.verifyInstallExecution(fixture.execution());
            fail("Expected changed staging to block the prepared install");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("staging changed"));
            DatapackInstall.rollbackInstallExecutions(List.of(fixture.execution()), expected);
            assertEquals(0, expected.getSuppressed().length);
        }

        assertEquals("new", Files.readString(
                new File(fixture.unchangedTarget(), "value.txt").toPath(), StandardCharsets.UTF_8));
        assertEquals("old", Files.readString(
                new File(fixture.changedTarget(), "value.txt").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void unchangedTargetMutationBeforePrecommitRejectsAndRollsBackPublishedWorlds() throws Exception {
        PreparedMixedInstall fixture = preparedMixedInstall("unchanged-precommit-mutation");
        Path unchangedValue = new File(fixture.unchangedTarget(), "value.txt").toPath();
        FileTime originalTime = Files.getLastModifiedTime(unchangedValue);
        Files.writeString(unchangedValue, "bad", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(unchangedValue, originalTime);

        try {
            DatapackInstall.verifyInstallExecution(fixture.execution());
            fail("Expected changed unchanged-target snapshot to block the prepared install");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("unchanged datapack target"));
            DatapackInstall.rollbackInstallExecutions(List.of(fixture.execution()), expected);
            assertEquals(0, expected.getSuppressed().length);
        }

        assertEquals("bad", Files.readString(unchangedValue, StandardCharsets.UTF_8));
        assertEquals("old", Files.readString(
                new File(fixture.changedTarget(), "value.txt").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void verifiedFreshInstallCommitsAfterExtractedDirectoryIsDeleted() throws Exception {
        PreparedVerifiedFreshInstall fixture = preparedVerifiedFreshInstall(
                "verified-fresh-deleted-extraction");
        DatapackInstall.deleteInstallScratch(
                fixture.extractedDir(), "verified fresh datapack extraction");
        assertFalse(fixture.extractedDir().exists());

        DatapackInstall.verifyInstallExecution(fixture.execution());
        writeManifest(fixture.root(), fixture.entry());
        DatapackInstall.finishInstallExecution(fixture.execution());

        for (File target : List.of(fixture.worldTarget(), fixture.canonicalTarget())) {
            assertEquals("new", Files.readString(
                    new File(target, "value.txt").toPath(), StandardCharsets.UTF_8));
            assertTrue(DatapackStagingGuard.isUsableStaging(target, fixture.entry()));
        }
    }

    @Test
    public void publishedTargetMutationRollsBackUnaffectedParticipantsAndRemainsFailClosed() throws Exception {
        PreparedVerifiedFreshInstall fixture = preparedVerifiedFreshInstall(
                "published-precommit-mutation");
        Path publishedValue = new File(fixture.worldTarget(), "value.txt").toPath();
        FileTime originalTime = Files.getLastModifiedTime(publishedValue);
        Files.writeString(publishedValue, "bad", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(publishedValue, originalTime);

        try {
            DatapackInstall.verifyInstallExecution(fixture.execution());
            fail("Expected changed published target to block the prepared install");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("published datapack target"));
            DatapackInstall.rollbackInstallExecutions(List.of(fixture.execution()), expected);
            assertEquals(1, expected.getSuppressed().length);
        }

        assertEquals("bad", Files.readString(publishedValue, StandardCharsets.UTF_8));
        assertFalse(fixture.canonicalTarget().exists());
        File transactionRoot = new File(fixture.root(), ".iris-datapack-transactions");
        File[] transactions = transactionRoot.listFiles(File::isDirectory);
        assertTrue(transactions != null && transactions.length == 1);
    }

    @Test
    public void changedManagedTargetStillPreparesPublication() throws Exception {
        DatapackIngestService.Entry entry = entry("changed-managed", "v1", "1", "sha");
        File staging = datapackDirectory("changed-managed-source");
        Files.writeString(new File(staging, "value.txt").toPath(), "new", StandardCharsets.UTF_8);
        DatapackOwnership.writeOwnership(staging, entry);

        File targetRoot = temporaryFolder.newFolder("changed-managed-target-root");
        File worldFolder = new File(targetRoot, "datapacks");
        assertTrue(worldFolder.mkdir());
        writeManagedDatapack(new File(worldFolder, entry.id), entry, "old");

        InstallPlan plan = DatapackInstallPlanner.prepareInstall(
                staging,
                worldFolder,
                entry,
                ownershipHash(staging),
                false,
                null
        );

        assertTrue(plan.publishRequired());
        assertTrue(plan.contentChanged());
        assertTrue(plan.pending().isDirectory());
        assertTrue(plan.pendingRoot().isDirectory());
    }

    @Test
    public void changedOwnershipStillPreparesPublicationForExactContent() throws Exception {
        DatapackIngestService.Entry entry = entry("changed-ownership", "v2", "2", "new-sha");
        File staging = datapackDirectory("changed-ownership-source");
        Files.writeString(new File(staging, "value.txt").toPath(), "same", StandardCharsets.UTF_8);
        DatapackOwnership.writeOwnership(staging, entry);

        File targetRoot = temporaryFolder.newFolder("changed-ownership-target-root");
        File worldFolder = new File(targetRoot, "datapacks");
        assertTrue(worldFolder.mkdir());
        DatapackIngestService.Entry prior = entry("changed-ownership", "v1", "1", "old-sha");
        File target = new File(worldFolder, entry.id);
        writeManagedDatapack(target, prior, "same");

        InstallPlan plan = DatapackInstallPlanner.prepareInstall(
                staging,
                worldFolder,
                entry,
                ownershipHash(staging),
                false,
                null
        );

        assertTrue(plan.publishRequired());
        assertFalse(plan.contentChanged());
        assertTrue(plan.pending().isDirectory());
    }

    @Test
    public void overrideStrippingStillPreparesPublicationForExactContent() throws Exception {
        DatapackIngestService.Entry entry = entry("strip-managed", "v1", "1", "sha");
        File staging = datapackDirectory("strip-managed-source");
        Files.writeString(new File(staging, "value.txt").toPath(), "same", StandardCharsets.UTF_8);
        DatapackOwnership.writeOwnership(staging, entry);

        File targetRoot = temporaryFolder.newFolder("strip-managed-target-root");
        File worldFolder = new File(targetRoot, "datapacks");
        assertTrue(worldFolder.mkdir());
        writeManagedDatapack(new File(worldFolder, entry.id), entry, "same");

        InstallPlan plan = DatapackInstallPlanner.prepareInstall(
                staging,
                worldFolder,
                entry,
                ownershipHash(staging),
                true,
                null
        );

        assertTrue(plan.publishRequired());
        assertTrue(plan.contentChanged());
        assertTrue(new File(plan.pending(), ".iris-overrides-stripped").isFile());
    }

    @Test
    public void duplicateWorldParticipantsAreRejectedBeforePublication() throws Exception {
        DatapackIngestService.Entry entry = entry("duplicate-world", "v1", "1", "sha");
        File source = datapackDirectory("duplicate-world-source");
        DatapackOwnership.writeOwnership(source, entry);
        File world = temporaryFolder.newFolder("duplicate-world-target");
        KList<File> worlds = new KList<>();
        worlds.add(world);
        worlds.add(world);

        try {
            DatapackInstall.install(source, worlds, entry, false);
            fail("Expected duplicate world install participants to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Duplicate datapack install target"));
        }
        assertFalse(new File(world, entry.id).exists());
    }

    @Test
    public void symbolicLinkWorldParticipantIsRejectedBeforePublication() throws Exception {
        DatapackIngestService.Entry entry = entry("aliased-world", "v1", "1", "sha");
        File source = datapackDirectory("aliased-world-source");
        DatapackOwnership.writeOwnership(source, entry);
        File world = temporaryFolder.newFolder("aliased-world-target");
        Path alias = new File(temporaryFolder.getRoot(), "aliased-world-link").toPath();
        try {
            Files.createSymbolicLink(alias, world.toPath());
        } catch (IOException | UnsupportedOperationException unavailable) {
            Assume.assumeNoException(unavailable);
        }
        KList<File> worlds = new KList<>();
        worlds.add(world);
        worlds.add(alias.toFile());

        try {
            DatapackInstall.install(source, worlds, entry, false);
            fail("Expected symbolic-link world participant to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Invalid datapack install root"));
        }
        assertFalse(new File(world, entry.id).exists());
    }

    @Test
    public void worldParticipantAliasThroughASymbolicParentIsRejected() throws Exception {
        DatapackIngestService.Entry entry = entry("parent-aliased-world", "v1", "1", "sha");
        File source = datapackDirectory("parent-aliased-world-source");
        DatapackOwnership.writeOwnership(source, entry);
        File realParent = temporaryFolder.newFolder("parent-aliased-world-root");
        File realWorld = new File(realParent, "datapacks");
        assertTrue(realWorld.mkdir());
        Path aliasParent = new File(temporaryFolder.getRoot(), "parent-aliased-world-link").toPath();
        try {
            Files.createSymbolicLink(aliasParent, realParent.toPath());
        } catch (IOException | UnsupportedOperationException unavailable) {
            Assume.assumeNoException(unavailable);
        }
        File aliasedWorld = aliasParent.resolve("datapacks").toFile();
        KList<File> worlds = new KList<>();
        worlds.add(realWorld);
        worlds.add(aliasedWorld);

        try {
            DatapackInstall.install(source, worlds, entry, false);
            fail("Expected real-path world participant alias to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Duplicate datapack install target"));
        }
        assertFalse(new File(realWorld, entry.id).exists());
    }

    @Test
    public void changedLegacyTargetIsRejectedImmediatelyBeforePublication() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("changed-target-publication", true, true, true);
        InstallPlan plan = prepareLegacyStagingPlan(fixture);
        Files.writeString(new File(plan.target(), "value.txt").toPath(), "changed", StandardCharsets.UTF_8);

        assertInstallPublicationRejected(plan, "content changed");
        assertEquals("changed", Files.readString(
                new File(plan.target(), "value.txt").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void changedLegacyMarkerIsRejectedImmediatelyBeforePublication() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("changed-marker-publication", true, true, true);
        InstallPlan plan = prepareLegacyStagingPlan(fixture);
        Files.writeString(new File(plan.target(), ".iris-managed.json").toPath(), "{}", StandardCharsets.UTF_8);

        assertInstallPublicationRejected(plan, "content changed");
        assertTrue(new File(plan.target(), ".iris-managed.json").isFile());
    }

    @Test
    public void byteIdenticalLegacyTargetSwapIsRejectedBeforePublication() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("swapped-target-publication", true, true, true);
        InstallPlan plan = prepareLegacyStagingPlan(fixture);
        File displaced = new File(fixture.stagingRoot(), "displaced-target");
        Files.move(plan.target().toPath(), displaced.toPath());
        writeLegacyDatapack(plan.target(), "old");

        assertInstallPublicationRejected(plan, "identity changed");
        assertTrue(displaced.isDirectory());
    }

    @Test
    public void changedPreparedContentIsRejectedBeforePublication() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("changed-pending-publication", true, true, true);
        InstallPlan plan = prepareLegacyStagingPlan(fixture);
        Files.writeString(new File(plan.pending(), "value.txt").toPath(), "changed", StandardCharsets.UTF_8);

        assertInstallPublicationRejected(plan, "content changed");
        assertEquals("old", Files.readString(
                new File(plan.target(), "value.txt").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void changedPreparedMarkerIsRejectedBeforePublication() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("changed-pending-marker", true, true, true);
        InstallPlan plan = prepareLegacyStagingPlan(fixture);
        Files.writeString(new File(plan.pending(), ".iris-managed.json").toPath(), "{}", StandardCharsets.UTF_8);

        assertInstallPublicationRejected(plan, "content changed");
        assertEquals("old", Files.readString(
                new File(plan.target(), "value.txt").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void swappedTargetRootIsRejectedBeforePublication() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("swapped-target-root", true, true, true);
        InstallPlan plan = prepareLegacyStagingPlan(fixture);
        Path displaced = new File(fixture.root(), "displaced-target-root").toPath();
        Files.move(fixture.stagingRoot().toPath(), displaced);
        assertTrue(fixture.stagingRoot().mkdir());

        assertInstallPublicationRejected(plan, "Changed or unsafe datapack target root");
        assertEquals("old", Files.readString(
                displaced.resolve("managed/value.txt"), StandardCharsets.UTF_8));
    }

    @Test
    public void swappedInstallScratchRootIsRejectedBeforePublication() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("swapped-install-scratch", true, true, true);
        InstallPlan plan = prepareLegacyStagingPlan(fixture);
        Path displaced = new File(fixture.root(), "displaced-install-scratch").toPath();
        Files.move(plan.pendingRoot().toPath(), displaced);
        assertTrue(plan.pendingRoot().mkdir());

        assertInstallPublicationRejected(plan, "Changed or unsafe datapack install scratch root");
        assertEquals("old", Files.readString(
                new File(plan.target(), "value.txt").toPath(), StandardCharsets.UTF_8));
    }

    private PreparedMixedInstall preparedMixedInstall(String name) throws Exception {
        File root = temporaryFolder.newFolder(name + "-root").toPath().toRealPath().toFile();
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        writeManifest(root, entry);
        File staging = new File(root, "staging/" + entry.id);
        writeManagedDatapack(staging, entry, "new");

        File unchangedRoot = temporaryFolder.newFolder(name + "-unchanged-root");
        File unchangedWorld = new File(unchangedRoot, "datapacks");
        assertTrue(unchangedWorld.mkdir());
        File unchangedTarget = new File(unchangedWorld, entry.id);
        writeManagedDatapack(unchangedTarget, entry, "new");

        File changedRoot = temporaryFolder.newFolder(name + "-changed-root");
        File changedWorld = new File(changedRoot, "datapacks");
        assertTrue(changedWorld.mkdir());
        File changedTarget = new File(changedWorld, entry.id);
        writeManagedDatapack(changedTarget, entry, "old");

        KList<File> worlds = new KList<>();
        worlds.add(unchangedWorld);
        worlds.add(changedWorld);
        InstallExecution execution =
                DatapackInstall.prepareInstallExecution(staging, worlds, entry, false, root);

        assertTrue(execution.result().changed());
        assertEquals("new", Files.readString(
                new File(changedTarget, "value.txt").toPath(), StandardCharsets.UTF_8));
        return new PreparedMixedInstall(staging, unchangedTarget, changedTarget, execution);
    }

    private PreparedVerifiedFreshInstall preparedVerifiedFreshInstall(String name) throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture(name, false, true, false);
        File world = temporaryFolder.newFolder(name + "-world");
        KList<File> worlds = new KList<>();
        worlds.add(world);
        InstallExecution execution =
                DatapackInstall.prepareInstallExecution(
                        fixture.source(),
                        worlds,
                        fixture.desired(),
                        false,
                        fixture.root(),
                        fixture.authorization());
        File worldTarget = new File(world, fixture.desired().id);

        assertTrue(fixture.source().isDirectory());
        assertEquals("new", Files.readString(
                new File(worldTarget, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertEquals("new", Files.readString(
                new File(fixture.target(), "value.txt").toPath(), StandardCharsets.UTF_8));
        return new PreparedVerifiedFreshInstall(
                fixture.root(),
                fixture.source(),
                fixture.desired(),
                fixture.target(),
                worldTarget,
                execution
        );
    }

    private record PreparedMixedInstall(
            File staging,
            File unchangedTarget,
            File changedTarget,
            InstallExecution execution
    ) {
    }

    private record PreparedVerifiedFreshInstall(
            File root,
            File extractedDir,
            DatapackIngestService.Entry entry,
            File canonicalTarget,
            File worldTarget,
            InstallExecution execution
    ) {
    }

    private void assertInstallPublicationRejected(
            InstallPlan plan,
            String expectedMessage
    ) throws Exception {
        try {
            DatapackInstallPlanner.publishInstallPlan(plan);
            fail("Expected changed install participant to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains(expectedMessage));
        }
    }
}
