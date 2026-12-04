package art.arcane.iris.pack.datapack;

import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.io.IO;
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
import static org.junit.Assert.fail;

public class DatapackLegacyStagingMigrationTest extends DatapackIngestSupport {
    @Test
    public void exactLegacyUnmarkedWorldInstallCanReceiveManagedOwnership() throws Exception {
        DatapackIngestService.Entry entry = entry("managed", "v2", "2", "sha");
        File staging = datapackDirectory("legacy-ownership-source");
        Files.writeString(new File(staging, "value.txt").toPath(), "same", StandardCharsets.UTF_8);
        DatapackOwnership.writeOwnership(staging, entry);
        File world = temporaryFolder.newFolder("legacy-ownership-world");
        File target = new File(world, entry.id);
        assertTrue(target.mkdirs());
        Files.copy(new File(staging, "pack.mcmeta").toPath(), new File(target, "pack.mcmeta").toPath());
        Files.copy(new File(staging, "value.txt").toPath(), new File(target, "value.txt").toPath());
        KList<File> worlds = new KList<>();
        worlds.add(world);

        InstallResult result =
                DatapackInstall.install(staging, worlds, entry, false);

        assertFalse(result.changed());
        assertTrue(new File(target, ".iris-managed.json").isFile());
        assertTrue(DatapackStagingGuard.isUsableStaging(target, entry));
    }

    @Test
    public void modifiedLegacyUnmarkedWorldInstallCannotBeAdopted() throws Exception {
        DatapackIngestService.Entry entry = entry("managed", "v2", "2", "sha");
        File staging = datapackDirectory("modified-legacy-source");
        Files.writeString(new File(staging, "value.txt").toPath(), "desired", StandardCharsets.UTF_8);
        DatapackOwnership.writeOwnership(staging, entry);
        File world = temporaryFolder.newFolder("modified-legacy-world");
        File target = new File(world, entry.id);
        assertTrue(target.mkdirs());
        Files.copy(new File(staging, "pack.mcmeta").toPath(), new File(target, "pack.mcmeta").toPath());
        Files.writeString(new File(target, "value.txt").toPath(), "modified", StandardCharsets.UTF_8);
        KList<File> worlds = new KList<>();
        worlds.add(world);

        try {
            DatapackInstall.install(staging, worlds, entry, false);
            fail("Expected modified unmanaged datapack adoption to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("unmanaged datapack"));
        }

        assertEquals("modified", Files.readString(
                new File(target, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertFalse(new File(target, ".iris-managed.json").exists());
    }

    @Test
    public void verifiedFreshInstallPublishesCanonicalManagedStaging() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("verified-first-install", false, true, false);

        InstallPlan plan = prepareLegacyStagingPlan(fixture);
        DatapackInstallPlanner.publishInstallPlan(plan);

        assertEquals("new", Files.readString(
                new File(fixture.target(), "value.txt").toPath(), StandardCharsets.UTF_8));
        assertTrue(new File(fixture.target(), ".iris-managed.json").isFile());
    }

    @Test
    public void verifiedLegacyStagingUpgradeReplacesDifferingUnmarkedTree() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("verified-legacy-upgrade", true, true, true);

        InstallPlan plan = prepareLegacyStagingPlan(fixture);
        DatapackInstallPlanner.publishInstallPlan(plan);

        assertEquals("new", Files.readString(
                new File(fixture.target(), "value.txt").toPath(), StandardCharsets.UTF_8));
        assertFalse(new File(fixture.target(), ".DS_Store").exists());
        assertTrue(DatapackStagingGuard.isUsableStaging(fixture.target(), fixture.desired()));
        assertEquals("old", Files.readString(
                new File(plan.backup(), "value.txt").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void caseVariantCanonicalStagingPathIsAcceptedOnCaseInsensitiveFilesystems() throws Exception {
        File parent = temporaryFolder.newFolder("case-variant-parent").toPath().toRealPath().toFile();
        File root = new File(parent, "iris-storage");
        assertTrue(root.mkdir());
        File stagingRoot = new File(root, "staging");
        assertTrue(stagingRoot.mkdir());
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        writeManifest(root, entry);
        File source = new File(stagingRoot, ".pending-managed-" + UUID.randomUUID());
        writeManagedDatapack(source, entry, "new");
        File caseVariantRoot = new File(parent, "IRIS-STORAGE");
        File caseVariantStagingRoot = new File(caseVariantRoot, "staging");
        File caseVariantSource = new File(caseVariantStagingRoot, source.getName());
        Assume.assumeTrue(Files.exists(caseVariantRoot.toPath()));
        Assume.assumeTrue(Files.isSameFile(root.toPath(), caseVariantRoot.toPath()));

        VerifiedStagingInstall authorization =
                DatapackStagingGuard.authorizeVerifiedStagingInstall(
                        caseVariantRoot, caseVariantStagingRoot, caseVariantSource, entry);

        assertTrue(authorization != null);
    }

    @Test
    public void symbolicLinkAncestorCannotAuthorizeVerifiedStaging() throws Exception {
        File parent = temporaryFolder.newFolder("symbolic-authority-parent").toPath().toRealPath().toFile();
        File container = new File(parent, "container");
        assertTrue(container.mkdir());
        File root = new File(container, "iris-storage");
        assertTrue(root.mkdir());
        File stagingRoot = new File(root, "staging");
        assertTrue(stagingRoot.mkdir());
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        writeManifest(root, entry);
        File source = new File(stagingRoot, ".pending-managed-" + UUID.randomUUID());
        writeManagedDatapack(source, entry, "new");
        Path alias = new File(parent, "container-link").toPath();
        try {
            Files.createSymbolicLink(alias, container.toPath());
        } catch (IOException | UnsupportedOperationException unavailable) {
            Assume.assumeNoException(unavailable);
        }
        File aliasedRoot = alias.resolve("iris-storage").toFile();
        File aliasedStagingRoot = new File(aliasedRoot, "staging");
        File aliasedSource = new File(aliasedStagingRoot, source.getName());

        try {
            DatapackStagingGuard.authorizeVerifiedStagingInstall(
                    aliasedRoot, aliasedStagingRoot, aliasedSource, entry);
            fail("Expected symbolic-link staging authority to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("symbolic-link component"));
        }
    }

    @Test
    public void sameVersionLegacyStagingMetadataForcesManagedRestageAndRestart() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture(
                "same-version-legacy-restage", true, true, true, true);

        InstallPlan plan = prepareLegacyStagingPlan(fixture);
        DatapackInstallPlanner.publishInstallPlan(plan);

        assertFalse(plan.contentChanged());
        assertTrue(DatapackIngestService.freshInstallRequiresRestart(plan.contentChanged(), true));
        assertEquals("same", Files.readString(
                new File(fixture.target(), "value.txt").toPath(), StandardCharsets.UTF_8));
        assertFalse(new File(fixture.target(), ".DS_Store").exists());
        assertTrue(DatapackStagingGuard.isUsableStaging(fixture.target(), fixture.desired()));
    }

    @Test
    public void uncommittedManifestCannotAuthorizeDifferingLegacyStaging() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("uncommitted-legacy-upgrade", false, true, true);

        assertLegacyStagingPreparationRejected(fixture, "unmanaged datapack");
        assertEquals("old", Files.readString(
                new File(fixture.target(), "value.txt").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void mismatchedManifestUrlCannotAuthorizeDifferingLegacyStaging() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("mismatched-legacy-upgrade", true, false, true);

        assertLegacyStagingPreparationRejected(fixture, "authority conflicts");
        assertEquals("old", Files.readString(
                new File(fixture.target(), "value.txt").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void malformedOwnershipMarkerCannotMasqueradeAsLegacyStaging() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("malformed-legacy-marker", true, true, true);
        Files.writeString(new File(fixture.target(), ".iris-managed.json").toPath(), "{broken",
                StandardCharsets.UTF_8);

        assertLegacyStagingPreparationRejected(fixture, "Invalid Iris datapack ownership marker");
    }

    @Test
    public void ownershipMarkerDirectoryCannotMasqueradeAsLegacyStaging() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("directory-legacy-marker", true, true, true);
        assertTrue(new File(fixture.target(), ".iris-managed.json").mkdir());

        assertLegacyStagingPreparationRejected(fixture, "Invalid Iris datapack ownership marker");
    }

    @Test
    public void ownershipMarkerSymlinkCannotMasqueradeAsLegacyStaging() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("symlink-legacy-marker", true, true, true);
        Path markerTarget = new File(fixture.root(), "marker-target.json").toPath();
        Files.writeString(markerTarget, "{}", StandardCharsets.UTF_8);
        try {
            Files.createSymbolicLink(new File(fixture.target(), ".iris-managed.json").toPath(), markerTarget);
        } catch (IOException | UnsupportedOperationException unavailable) {
            Assume.assumeNoException(unavailable);
        }

        assertLegacyStagingPreparationRejected(fixture, "unsupported file");
    }

    @Test
    public void validWrongOwnerMarkerCannotMasqueradeAsLegacyStaging() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("wrong-owner-legacy-marker", true, true, true);
        DatapackIngestService.Entry other = entry("other", "v1", "1", "other-sha");
        DatapackOwnership.writeOwnership(fixture.target(), other);

        assertLegacyStagingPreparationRejected(fixture, "ownership mismatch");
    }

    @Test
    public void verifiedStagingAuthorityNeverAppliesToAModifiedWorldTarget() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("world-authority-boundary", true, true, true);
        File world = new File(fixture.root(), "world-datapacks");
        assertTrue(world.mkdir());
        File worldTarget = new File(world, fixture.desired().id);
        writeLegacyDatapack(worldTarget, "world");

        try {
            DatapackInstallPlanner.prepareInstall(
                    fixture.source(), world, fixture.desired(), fixture.sourceHash(), false,
                    fixture.authorization());
            fail("Expected verified staging authority to reject a world target");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("unmanaged datapack"));
        }
        assertEquals("world", Files.readString(
                new File(worldTarget, "value.txt").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void exactLegacyStagingCopyInAWorldCanMigrateBeforeCanonicalRestage() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("exact-world-legacy-copy", true, true, true);
        File world = temporaryFolder.newFolder("exact-world-legacy-copy-target");
        File worldTarget = new File(world, fixture.desired().id);
        IO.copyDirectory(fixture.target().toPath(), worldTarget.toPath());

        InstallPlan worldPlan = DatapackInstallPlanner.prepareInstall(
                fixture.source(), world, fixture.desired(), fixture.sourceHash(), false,
                fixture.authorization());
        DatapackInstallPlanner.publishInstallPlan(worldPlan);
        InstallPlan stagingPlan = prepareLegacyStagingPlan(fixture);
        DatapackInstallPlanner.publishInstallPlan(stagingPlan);

        assertEquals("new", Files.readString(
                new File(worldTarget, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertTrue(new File(worldTarget, ".iris-managed.json").isFile());
        assertEquals("new", Files.readString(
                new File(fixture.target(), "value.txt").toPath(), StandardCharsets.UTF_8));
        assertTrue(new File(fixture.target(), ".iris-managed.json").isFile());
    }

    @Test
    public void productionExecutionMigratesTwoExactLegacyWorldCopiesBeforeCanonicalStaging() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("multi-world-legacy-copy", true, true, true);
        File firstWorld = temporaryFolder.newFolder("multi-world-legacy-copy-first");
        File secondWorld = temporaryFolder.newFolder("multi-world-legacy-copy-second");
        File firstTarget = new File(firstWorld, fixture.desired().id);
        File secondTarget = new File(secondWorld, fixture.desired().id);
        IO.copyDirectory(fixture.target().toPath(), firstTarget.toPath());
        IO.copyDirectory(fixture.target().toPath(), secondTarget.toPath());
        KList<File> worlds = new KList<>();
        worlds.add(firstWorld);
        worlds.add(secondWorld);

        InstallExecution execution =
                DatapackInstall.prepareInstallExecution(
                        fixture.source(),
                        worlds,
                        fixture.desired(),
                        false,
                        fixture.root(),
                        fixture.authorization());
        DatapackInstall.verifyInstallExecution(execution);
        writeManifest(fixture.root(), fixture.desired());
        DatapackInstall.finishInstallExecution(execution);

        for (File target : List.of(firstTarget, secondTarget, fixture.target())) {
            assertEquals("new", Files.readString(
                    new File(target, "value.txt").toPath(), StandardCharsets.UTF_8));
            assertTrue(new File(target, ".iris-managed.json").isFile());
            assertFalse(new File(target, ".DS_Store").exists());
        }
    }

    @Test
    public void modifiedSecondLegacyWorldPreventsEveryParticipantFromPublishing() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("mixed-world-legacy-copy", true, true, true);
        File firstWorld = temporaryFolder.newFolder("mixed-world-legacy-copy-first");
        File secondWorld = temporaryFolder.newFolder("mixed-world-legacy-copy-second");
        File firstTarget = new File(firstWorld, fixture.desired().id);
        File secondTarget = new File(secondWorld, fixture.desired().id);
        IO.copyDirectory(fixture.target().toPath(), firstTarget.toPath());
        writeLegacyDatapack(secondTarget, "modified");
        KList<File> worlds = new KList<>();
        worlds.add(firstWorld);
        worlds.add(secondWorld);

        try {
            DatapackInstall.prepareInstallExecution(
                    fixture.source(),
                    worlds,
                    fixture.desired(),
                    false,
                    fixture.root(),
                    fixture.authorization());
            fail("Expected a modified legacy world to block the complete install");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("unmanaged datapack"));
        }

        assertEquals("old", Files.readString(
                new File(firstTarget, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertEquals("modified", Files.readString(
                new File(secondTarget, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertEquals("old", Files.readString(
                new File(fixture.target(), "value.txt").toPath(), StandardCharsets.UTF_8));
        assertFalse(new File(firstTarget, ".iris-managed.json").exists());
        assertFalse(new File(secondTarget, ".iris-managed.json").exists());
        assertFalse(new File(fixture.target(), ".iris-managed.json").exists());
    }

    @Test
    public void coordinatorRollbackRestoresLegacyWorldCopiesAndCanonicalStaging() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("rollback-world-legacy-copy", true, true, true);
        File firstWorld = temporaryFolder.newFolder("rollback-world-legacy-copy-first");
        File secondWorld = temporaryFolder.newFolder("rollback-world-legacy-copy-second");
        File firstTarget = new File(firstWorld, fixture.desired().id);
        File secondTarget = new File(secondWorld, fixture.desired().id);
        IO.copyDirectory(fixture.target().toPath(), firstTarget.toPath());
        IO.copyDirectory(fixture.target().toPath(), secondTarget.toPath());
        KList<File> worlds = new KList<>();
        worlds.add(firstWorld);
        worlds.add(secondWorld);
        InstallExecution execution =
                DatapackInstall.prepareInstallExecution(
                        fixture.source(),
                        worlds,
                        fixture.desired(),
                        false,
                        fixture.root(),
                        fixture.authorization());

        IOException failure = new IOException("manifest publication failed");
        DatapackInstall.rollbackInstallExecutions(List.of(execution), failure);

        assertEquals(0, failure.getSuppressed().length);
        for (File target : List.of(firstTarget, secondTarget, fixture.target())) {
            assertEquals("old", Files.readString(
                    new File(target, "value.txt").toPath(), StandardCharsets.UTF_8));
            assertTrue(new File(target, ".DS_Store").isFile());
            assertFalse(new File(target, ".iris-managed.json").exists());
        }
    }

    @Test
    public void changedCanonicalLegacySnapshotBlocksPreparedWorldMigration() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("changed-canonical-world-proof", true, true, true);
        File world = temporaryFolder.newFolder("changed-canonical-world-proof-target");
        File worldTarget = new File(world, fixture.desired().id);
        IO.copyDirectory(fixture.target().toPath(), worldTarget.toPath());
        InstallPlan worldPlan = DatapackInstallPlanner.prepareInstall(
                fixture.source(), world, fixture.desired(), fixture.sourceHash(), false,
                fixture.authorization());
        Files.writeString(new File(fixture.target(), "value.txt").toPath(), "changed", StandardCharsets.UTF_8);

        try {
            DatapackInstallPlanner.publishInstallPlan(worldPlan);
            fail("Expected changed canonical legacy staging to block world migration");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("canonical legacy datapack staging target"));
        }
        assertEquals("old", Files.readString(
                new File(worldTarget, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertFalse(new File(worldTarget, ".iris-managed.json").exists());
    }

    @Test
    public void swappedCanonicalLegacySnapshotBlocksPreparedWorldMigration() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("swapped-canonical-world-proof", true, true, true);
        File world = temporaryFolder.newFolder("swapped-canonical-world-proof-target");
        File worldTarget = new File(world, fixture.desired().id);
        IO.copyDirectory(fixture.target().toPath(), worldTarget.toPath());
        InstallPlan worldPlan = DatapackInstallPlanner.prepareInstall(
                fixture.source(), world, fixture.desired(), fixture.sourceHash(), false,
                fixture.authorization());
        File displaced = new File(fixture.stagingRoot(), "displaced-managed");
        Files.move(fixture.target().toPath(), displaced.toPath());
        IO.copyDirectory(displaced.toPath(), fixture.target().toPath());

        try {
            DatapackInstallPlanner.publishInstallPlan(worldPlan);
            fail("Expected swapped canonical legacy staging to block world migration");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("identity changed"));
        }
        assertEquals("old", Files.readString(
                new File(worldTarget, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertFalse(new File(worldTarget, ".iris-managed.json").exists());
    }

    @Test
    public void changedManifestCannotReuseLegacyStagingAuthority() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("changed-manifest-authority", true, true, true);
        writeManifest(fixture.root(), null);

        assertLegacyStagingPreparationRejected(fixture, "authority changed");
    }

    @Test
    public void sameUrlManifestMetadataChangeBlocksPreparedWorldMigration() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("changed-world-manifest-metadata", true, true, true);
        File world = temporaryFolder.newFolder("changed-world-manifest-metadata-target");
        File worldTarget = new File(world, fixture.desired().id);
        IO.copyDirectory(fixture.target().toPath(), worldTarget.toPath());
        InstallPlan worldPlan = DatapackInstallPlanner.prepareInstall(
                fixture.source(), world, fixture.desired(), fixture.sourceHash(), false,
                fixture.authorization());
        DatapackIngestService.Entry changed = entry("managed", "other-version", "other", "other-sha");
        writeManifest(fixture.root(), changed);

        try {
            DatapackInstallPlanner.publishInstallPlan(worldPlan);
            fail("Expected changed manifest metadata to block world migration");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("authority changed"));
        }
        assertEquals("old", Files.readString(
                new File(worldTarget, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertFalse(new File(worldTarget, ".iris-managed.json").exists());
    }

    @Test
    public void swappedStagingRootCannotReuseVerifiedAuthority() throws Exception {
        LegacyStagingFixture fixture = legacyStagingFixture("swapped-staging-authority", true, true, true);
        Path displaced = new File(fixture.root(), "displaced-staging").toPath();
        Files.move(fixture.stagingRoot().toPath(), displaced);
        assertTrue(fixture.stagingRoot().mkdir());

        assertLegacyStagingPreparationRejected(fixture, "Changed or unsafe datapack staging root");
    }

    private void assertLegacyStagingPreparationRejected(
            LegacyStagingFixture fixture,
            String expectedMessage
    ) throws Exception {
        try {
            prepareLegacyStagingPlan(fixture);
            fail("Expected legacy staging preparation to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains(expectedMessage));
        }
    }
}
