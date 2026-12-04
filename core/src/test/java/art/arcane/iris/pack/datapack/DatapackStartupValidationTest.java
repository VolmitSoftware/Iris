package art.arcane.iris.pack.datapack;

import art.arcane.volmlib.util.collection.KList;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DatapackStartupValidationTest extends DatapackIngestSupport {
    @Test
    public void startupValidationCacheRequiresEveryInputAndLocalFingerprint() {
        StartupValidationCache cache = new StartupValidationCache();
        cache.schemaVersion = 1;
        cache.minecraftVersion = "26.2";
        cache.irisVersion = 4000;
        cache.autoIngest = true;
        cache.stripOverrides = false;
        cache.urls = List.of("https://modrinth.com/datapack/example");
        cache.localFingerprint = "fingerprint";

        assertTrue(DatapackStartupValidation.startupValidationCacheMatches(
                cache,
                "26.2",
                4000,
                true,
                false,
                List.of("https://modrinth.com/datapack/example"),
                "fingerprint"));
        assertFalse(DatapackStartupValidation.startupValidationCacheMatches(
                cache,
                "26.3",
                4000,
                true,
                false,
                cache.urls,
                "fingerprint"));
        assertFalse(DatapackStartupValidation.startupValidationCacheMatches(
                cache,
                "26.2",
                4000,
                true,
                true,
                cache.urls,
                "fingerprint"));
        assertFalse(DatapackStartupValidation.startupValidationCacheMatches(
                cache,
                "26.2",
                4000,
                true,
                false,
                List.of("https://modrinth.com/datapack/changed"),
                "fingerprint"));
        assertFalse(DatapackStartupValidation.startupValidationCacheMatches(
                cache,
                "26.2",
                4000,
                true,
                false,
                cache.urls,
                "changed"));
    }

    @Test
    public void startupValidationFingerprintChangesWithStagedContent() throws Exception {
        File root = temporaryFolder.newFolder("startup-validation-fingerprint");
        File staged = new File(root, "staging/managed");
        assertTrue(staged.mkdirs());
        Path content = new File(staged, "value.txt").toPath();
        Files.writeString(content, "alpha", StandardCharsets.UTF_8);
        KList<File> worldFolders = new KList<>();
        String before = DatapackStartupValidation.startupValidationFingerprint(root, worldFolders);

        Files.writeString(content, "bravo", StandardCharsets.UTF_8);
        String after = DatapackStartupValidation.startupValidationFingerprint(root, worldFolders);

        assertFalse(before.equals(after));
    }

    @Test
    public void authorizedStartupMaintenanceRefreshesOnlyTheLocalFingerprint() throws Exception {
        File root = temporaryFolder.newFolder("startup-validation-maintenance");
        File staging = new File(root, "staging/managed");
        assertTrue(staging.mkdirs());
        Path content = new File(staging, "value.txt").toPath();
        Files.writeString(content, "before", StandardCharsets.UTF_8);
        KList<File> worldFolders = new KList<>();

        StartupValidationCache validated = new StartupValidationCache();
        validated.schemaVersion = 1;
        validated.minecraftVersion = "26.2";
        validated.irisVersion = 4000;
        validated.autoIngest = true;
        validated.stripOverrides = false;
        validated.urls = List.of("https://modrinth.com/datapack/example");
        validated.localFingerprint = DatapackStartupValidation.startupValidationFingerprint(root, worldFolders);

        Files.writeString(content, "after", StandardCharsets.UTF_8);
        assertFalse(DatapackStartupValidation.startupValidationCacheMatches(
                validated,
                "26.2",
                4000,
                true,
                false,
                validated.urls,
                DatapackStartupValidation.startupValidationFingerprint(root, worldFolders)));

        StartupValidationCache refreshed =
                DatapackStartupValidation.refreshStartupValidationCache(validated, root, worldFolders);

        assertTrue(DatapackStartupValidation.startupValidationCacheMatches(
                refreshed,
                "26.2",
                4000,
                true,
                false,
                validated.urls,
                DatapackStartupValidation.startupValidationFingerprint(root, worldFolders)));
        assertEquals(validated.urls, refreshed.urls);
    }

    @Test
    public void startupMaintenanceDoesNotAuthorizeChangedValidationInputs() {
        StartupValidationCache validated = new StartupValidationCache();
        validated.schemaVersion = 1;
        validated.minecraftVersion = "26.2";
        validated.irisVersion = 4000;
        validated.autoIngest = true;
        validated.stripOverrides = false;
        validated.urls = List.of("https://modrinth.com/datapack/example");

        assertTrue(DatapackStartupValidation.startupValidationContextMatches(
                validated, "26.2", 4000, true, false, validated.urls));
        assertFalse(DatapackStartupValidation.startupValidationContextMatches(
                validated, "26.2", 4000, true, false,
                List.of("https://modrinth.com/datapack/changed")));
        assertFalse(DatapackStartupValidation.startupValidationContextMatches(
                validated, "26.2", 4000, true, true, validated.urls));
    }

    @Test
    public void startupValidationFingerprintChangesWithLocalSourceBytes() throws Exception {
        File root = temporaryFolder.newFolder("startup-local-source-fingerprint");
        Path source = temporaryFolder.newFile("startup-local.zip").toPath();
        KList<File> worldFolders = new KList<>();
        String sourceUrl = source.toUri().toASCIIString();
        Files.writeString(source, "alpha", StandardCharsets.UTF_8);
        String before = DatapackStartupValidation.startupValidationFingerprint(
                root, worldFolders, List.of(sourceUrl));

        FileTime originalTime = Files.getLastModifiedTime(source);
        Files.writeString(source, "bravo", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(source, originalTime);
        String after = DatapackStartupValidation.startupValidationFingerprint(
                root, worldFolders, List.of(sourceUrl));

        assertFalse(before.equals(after));
    }

    @Test
    public void recoveredCommittedStagingRequiresRestartWhenContentIsUnchanged() {
        assertTrue(DatapackIngestService.freshInstallRequiresRestart(false, true));
        assertFalse(DatapackIngestService.freshInstallRequiresRestart(false, false));
        assertTrue(DatapackIngestService.freshInstallRequiresRestart(true, false));
    }

    @Test
    public void unchangedContentRefreshesRecoverableOwnershipMetadataWithoutRestart() throws Exception {
        DatapackIngestService.Entry current = new DatapackIngestService.Entry();
        current.id = "managed";
        current.url = "https://example.test/current.zip";
        current.versionId = "v2";
        current.versionNumber = "2";
        current.sha1 = "current-hash";
        current.structureKeys = List.of("example:castle");

        File staging = datapackDirectory("metadata-source");
        Files.writeString(new File(staging, "value.txt").toPath(), "same", StandardCharsets.UTF_8);
        DatapackOwnership.writeOwnership(staging, current);

        File world = temporaryFolder.newFolder("metadata-world-datapacks");
        File target = new File(world, current.id);
        assertTrue(target.mkdirs());
        Files.copy(new File(staging, "pack.mcmeta").toPath(), new File(target, "pack.mcmeta").toPath());
        Files.copy(new File(staging, "value.txt").toPath(), new File(target, "value.txt").toPath());
        DatapackIngestService.Entry old = new DatapackIngestService.Entry();
        old.id = current.id;
        old.url = "https://example.test/old.zip";
        old.versionId = "v1";
        old.versionNumber = "1";
        old.sha1 = "old-hash";
        DatapackOwnership.writeOwnership(target, old);

        KList<File> worlds = new KList<>();
        worlds.add(world);
        InstallResult result = DatapackInstall.install(staging, worlds, current, false);
        String marker = Files.readString(new File(target, ".iris-managed.json").toPath(), StandardCharsets.UTF_8);

        assertFalse(result.changed());
        assertTrue(marker.contains("https://example.test/current.zip"));
        assertTrue(marker.contains("example:castle"));
        assertFalse(marker.contains("https://example.test/old.zip"));
    }

    @Test
    public void reapplyRecordsStagingAndInstallMetadataForTheNextPass() throws Exception {
        ReapplyFixture fixture = reapplyFixture("reapply-record");

        assertTrue(DatapackStagingReapply.reapplyStagedDirectories(
                fixture.root(), fixture.stagingRoot(), fixture.worlds(), false));

        assertTrue(new File(fixture.target(), ".iris-managed.json").isFile());
        JsonObject recorded = manifestEntry(fixture.root());
        assertFalse(recorded.get("stagingMetadata").getAsString().isBlank());
        assertTrue(recorded.getAsJsonObject("installMetadata")
                .has(fixture.target().toPath().toAbsolutePath().normalize().toString()));
    }

    @Test
    public void successfulUnchangedIngestKeepsStartupFingerprintStableAcrossNextReapply() throws Exception {
        ReapplyFixture fixture = reapplyFixture("reapply-ingest-cache");
        assertTrue(DatapackStagingReapply.reapplyStagedDirectories(
                fixture.root(), fixture.stagingRoot(), fixture.worlds(), false));
        DatapackIngestService.Entry entry = new Gson().fromJson(
                manifestEntry(fixture.root()), DatapackIngestService.Entry.class);
        DatapackIngestService.Report report = new DatapackIngestService.Report();

        DatapackStagingGuard.recordInstallResult(
                null,
                report,
                fixture.staging(),
                fixture.worlds(),
                entry,
                new InstallResult(false),
                entry.versionNumber
        );
        writePrettyManifest(fixture.root(), entry);
        String cachedFingerprint = DatapackStartupValidation.startupValidationFingerprint(
                fixture.root(), fixture.worlds());

        assertFalse(entry.stagingMetadata.isBlank());
        assertEquals(1, entry.installMetadata.size());
        assertEquals(1, report.getUpToDate().size());
        assertTrue(DatapackStagingReapply.reapplyStagedDirectories(
                fixture.root(), fixture.stagingRoot(), fixture.worlds(), false));
        assertEquals(cachedFingerprint, DatapackStartupValidation.startupValidationFingerprint(
                fixture.root(), fixture.worlds()));
    }

    @Test
    public void reapplyOutcomeDistinguishesRepairFromAnUnchangedPass() throws Exception {
        ReapplyFixture fixture = reapplyFixture("reapply-outcome");

        DatapackIngestService.ReapplyOutcome repaired =
                DatapackStagingReapply.reapplyStagingRootOutcome(
                        fixture.root(),
                        fixture.stagingRoot(),
                        fixture.worlds(),
                        false);
        DatapackIngestService.ReapplyOutcome unchanged =
                DatapackStagingReapply.reapplyStagingRootOutcome(
                        fixture.root(),
                        fixture.stagingRoot(),
                        fixture.worlds(),
                        false);

        assertEquals(DatapackIngestService.ReapplyStatus.REPAIRED, repaired.status());
        assertTrue(repaired.succeeded());
        assertTrue(repaired.changed());
        assertEquals(DatapackIngestService.ReapplyStatus.UNCHANGED, unchanged.status());
        assertTrue(unchanged.succeeded());
        assertFalse(unchanged.changed());
    }

    @Test
    public void unchangedStagingAndTargetSkipContentHashingOnReapply() throws Exception {
        ReapplyFixture fixture = reapplyFixture("reapply-shortcircuit");
        assertTrue(DatapackStagingReapply.reapplyStagedDirectories(
                fixture.root(), fixture.stagingRoot(), fixture.worlds(), false));

        Path staged = fixture.staging().toPath().resolve("value.txt");
        FileTime stamp = Files.getLastModifiedTime(staged);
        Files.writeString(staged, "wxyz", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(staged, stamp);

        assertTrue(DatapackStagingReapply.reapplyStagedDirectories(
                fixture.root(), fixture.stagingRoot(), fixture.worlds(), false));

        assertEquals("abcd", Files.readString(
                new File(fixture.target(), "value.txt").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void changedStagingMetadataForcesFullReapplyVerification() throws Exception {
        ReapplyFixture fixture = reapplyFixture("reapply-staging-change");
        assertTrue(DatapackStagingReapply.reapplyStagedDirectories(
                fixture.root(), fixture.stagingRoot(), fixture.worlds(), false));

        Path staged = fixture.staging().toPath().resolve("value.txt");
        FileTime stamp = Files.getLastModifiedTime(staged);
        Files.writeString(staged, "wxyz", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(staged, FileTime.fromMillis(stamp.toMillis() + 5000L));

        assertFalse(DatapackStagingReapply.reapplyStagedDirectories(
                fixture.root(), fixture.stagingRoot(), fixture.worlds(), false));
    }

    @Test
    public void changedInstallTargetIsRepairedDespiteRecordedMetadata() throws Exception {
        ReapplyFixture fixture = reapplyFixture("reapply-target-change");
        assertTrue(DatapackStagingReapply.reapplyStagedDirectories(
                fixture.root(), fixture.stagingRoot(), fixture.worlds(), false));

        Path installed = fixture.target().toPath().resolve("value.txt");
        Files.writeString(installed, "zzzz", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(installed, FileTime.fromMillis(
                Files.getLastModifiedTime(installed).toMillis() + 5000L));

        assertTrue(DatapackStagingReapply.reapplyStagedDirectories(
                fixture.root(), fixture.stagingRoot(), fixture.worlds(), false));

        assertEquals("abcd", Files.readString(installed, StandardCharsets.UTF_8));
    }

    @Test
    public void flippedOverrideStrippingForcesFullReapplyVerification() throws Exception {
        ReapplyFixture fixture = reapplyFixture("reapply-strip-change");
        assertTrue(DatapackStagingReapply.reapplyStagedDirectories(
                fixture.root(), fixture.stagingRoot(), fixture.worlds(), false));
        assertFalse(new File(fixture.target(), ".iris-overrides-stripped").exists());

        assertTrue(DatapackStagingReapply.reapplyStagedDirectories(
                fixture.root(), fixture.stagingRoot(), fixture.worlds(), true));

        assertTrue(new File(fixture.target(), ".iris-overrides-stripped").isFile());
    }

    private ReapplyFixture reapplyFixture(String name) throws Exception {
        File root = temporaryFolder.newFolder(name + "-root");
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        File stagingRoot = new File(root, "staging");
        File staging = new File(stagingRoot, entry.id);
        writeManagedDatapack(staging, entry, "abcd");
        writeManifest(root, entry);
        File world = temporaryFolder.newFolder(name + "-world");
        KList<File> worlds = new KList<>();
        worlds.add(world);
        return new ReapplyFixture(root, stagingRoot, staging, worlds, new File(world, entry.id));
    }

    private JsonObject manifestEntry(File root) throws Exception {
        JsonObject manifest = JsonParser.parseString(Files.readString(
                new File(root, "manifest.json").toPath(), StandardCharsets.UTF_8)).getAsJsonObject();
        return manifest.getAsJsonArray("entries").get(0).getAsJsonObject();
    }

    private record ReapplyFixture(
            File root,
            File stagingRoot,
            File staging,
            KList<File> worlds,
            File target
    ) {
    }

    private void writePrettyManifest(File root, DatapackIngestService.Entry entry) throws Exception {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("entries", List.of(entry));
        Files.writeString(
                new File(root, "manifest.json").toPath(),
                new GsonBuilder().setPrettyPrinting().create().toJson(manifest),
                StandardCharsets.UTF_8
        );
    }
}
