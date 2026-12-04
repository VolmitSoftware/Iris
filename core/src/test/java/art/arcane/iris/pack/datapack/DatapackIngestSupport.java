package art.arcane.iris.pack.datapack;

import art.arcane.iris.structure.authoring.StructureBackend;
import art.arcane.iris.structure.authoring.StructureCapability;
import art.arcane.iris.structure.authoring.StructureKey;
import art.arcane.iris.structure.authoring.StructureResourceBundle;
import art.arcane.iris.structure.authoring.StructureSource;
import art.arcane.iris.testsupport.DurabilityMode;
import com.google.gson.Gson;
import com.google.gson.JsonParser;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.assertTrue;

public abstract class DatapackIngestSupport {
    @ClassRule
    public static final DurabilityMode DURABILITY = DurabilityMode.relaxed();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    LegacyStagingFixture legacyStagingFixture(
            String name,
            boolean committed,
            boolean matchingUrl,
            boolean legacyTarget
    ) throws Exception {
        return legacyStagingFixture(name, committed, matchingUrl, legacyTarget, false);
    }

    LegacyStagingFixture legacyStagingFixture(
            String name,
            boolean committed,
            boolean matchingUrl,
            boolean legacyTarget,
            boolean sameMetadata
    ) throws Exception {
        File root = temporaryFolder.newFolder(name).toPath().toRealPath().toFile();
        File stagingRoot = new File(root, "staging");
        assertTrue(stagingRoot.mkdir());
        DatapackIngestService.Entry desired = sameMetadata
                ? entry("managed", "v1", "1", "old-sha")
                : entry("managed", "v2", "2", "new-sha");
        if (committed) {
            DatapackIngestService.Entry prior = entry("managed", "v1", "1", "old-sha");
            if (!matchingUrl) {
                prior.url = "https://example.test/different-owner.zip";
            }
            writeManifest(root, prior);
        } else {
            writeManifest(root, null);
        }
        File target = new File(stagingRoot, desired.id);
        if (legacyTarget) {
            writeLegacyDatapack(target, sameMetadata ? "same" : "old");
        }
        File source = new File(stagingRoot, ".pending-" + desired.id + "-" + UUID.randomUUID());
        writeManagedDatapack(source, desired, sameMetadata ? "same" : "new");
        VerifiedStagingInstall authorization =
                DatapackStagingGuard.authorizeVerifiedStagingInstall(root, stagingRoot, source, desired);
        return new LegacyStagingFixture(
                root, stagingRoot, target, source, desired, ownershipHash(source), authorization);
    }

    void writeLegacyDatapack(File directory, String value) throws Exception {
        assertTrue(directory.mkdirs());
        Files.writeString(new File(directory, "pack.mcmeta").toPath(), """
                {"pack":{"description":"test","pack_format":88}}
                """, StandardCharsets.UTF_8);
        Files.writeString(new File(directory, "value.txt").toPath(), value, StandardCharsets.UTF_8);
        Files.writeString(new File(directory, ".DS_Store").toPath(), "legacy", StandardCharsets.UTF_8);
    }

    InstallPlan prepareLegacyStagingPlan(
            LegacyStagingFixture fixture
    ) throws Exception {
        return DatapackInstallPlanner.prepareInstall(
                fixture.source(),
                fixture.stagingRoot(),
                fixture.desired(),
                fixture.sourceHash(),
                false,
                fixture.authorization()
        );
    }

    File datapackDirectory(String name) throws Exception {
        File directory = temporaryFolder.newFolder(name);
        Files.writeString(new File(directory, "pack.mcmeta").toPath(), """
                {"pack":{"description":"test","pack_format":88}}
                """, StandardCharsets.UTF_8);
        return directory;
    }

    void writeManagedDatapack(File directory, DatapackIngestService.Entry entry) throws Exception {
        assertTrue(directory.mkdirs());
        Files.writeString(new File(directory, "pack.mcmeta").toPath(), """
                {"pack":{"description":"test","pack_format":88}}
                """, StandardCharsets.UTF_8);
        DatapackOwnership.writeOwnership(directory, entry);
    }

    void writeManagedDatapack(
            File directory,
            DatapackIngestService.Entry entry,
            String value
    ) throws Exception {
        assertTrue(directory.mkdirs());
        Files.writeString(new File(directory, "pack.mcmeta").toPath(), """
                {"pack":{"description":"test","pack_format":88}}
                """, StandardCharsets.UTF_8);
        Files.writeString(new File(directory, "value.txt").toPath(), value, StandardCharsets.UTF_8);
        DatapackOwnership.writeOwnership(directory, entry);
    }

    DatapackIngestService.Entry entry(
            String id,
            String versionId,
            String versionNumber,
            String sha1
    ) {
        DatapackIngestService.Entry entry = new DatapackIngestService.Entry();
        entry.id = id;
        entry.url = "https://example.test/" + id + ".zip";
        entry.versionId = versionId;
        entry.versionNumber = versionNumber;
        entry.sha1 = sha1;
        return entry;
    }

    void writeManifest(File root, DatapackIngestService.Entry entry) throws Exception {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("entries", entry == null ? List.of() : List.of(entry));
        Files.writeString(new File(root, "manifest.json").toPath(), new Gson().toJson(manifest),
                StandardCharsets.UTF_8);
    }

    String ownershipHash(File directory) throws Exception {
        String marker = Files.readString(new File(directory, ".iris-managed.json").toPath(), StandardCharsets.UTF_8);
        return JsonParser.parseString(marker).getAsJsonObject().get("contentHash").getAsString();
    }

    Map<String, Object> installDirectory(
            File target,
            File pending,
            File backup,
            boolean hadTarget,
            String originalHash,
            String desiredHash
    ) throws Exception {
        Map<String, Object> directory = new LinkedHashMap<>();
        directory.put("target", target.getAbsolutePath());
        directory.put("pending", pending.getAbsolutePath());
        directory.put("backup", backup.getAbsolutePath());
        directory.put("hadTarget", hadTarget);
        directory.put("originalHash", originalHash);
        directory.put("desiredHash", desiredHash);
        File original = backup.isDirectory() ? backup : target;
        File desired = pending.isDirectory() ? pending : target;
        directory.put("originalMarkerHash", hadTarget
                ? DatapackOwnership.ownershipMarkerFingerprint(original) : "absent");
        directory.put("desiredMarkerHash", DatapackOwnership.ownershipMarkerFingerprint(desired));
        directory.put("originalIdentity", hadTarget
                ? DatapackSupport.directoryIdentity(original) : "");
        directory.put("desiredIdentity", DatapackSupport.directoryIdentity(desired));
        directory.put("targetRoot", target.getParentFile().toPath().toRealPath().toString());
        directory.put("scratchRoot", backup.getParentFile().toPath().toRealPath().toString());
        directory.put("targetRootIdentity", DatapackSupport.directoryIdentity(target.getParentFile()));
        directory.put("scratchRootIdentity", DatapackSupport.directoryIdentity(backup.getParentFile()));
        return directory;
    }

    File writeCoordinator(
            File root,
            String operation,
            String phase,
            DatapackIngestService.Entry entry,
            boolean manifestAlreadyMatched,
            List<Map<String, Object>> directories,
            List<Map<String, Object>> editables
    ) throws Exception {
        UUID transactionId = UUID.randomUUID();
        File transaction = new File(new File(root, ".iris-datapack-transactions"), transactionId.toString());
        assertTrue(transaction.mkdirs());
        Map<String, Object> journal = new LinkedHashMap<>();
        journal.put("schemaVersion", 2);
        journal.put("transactionId", transactionId.toString());
        journal.put("operation", operation);
        journal.put("phase", phase);
        journal.put("id", entry.id);
        journal.put("url", entry.url);
        journal.put("versionId", entry.versionId);
        journal.put("versionNumber", entry.versionNumber);
        journal.put("sha1", entry.sha1);
        journal.put("manifestAlreadyMatched", manifestAlreadyMatched);
        journal.put("directories", directories);
        journal.put("editables", editables);
        Files.writeString(new File(transaction, "journal.json").toPath(), new Gson().toJson(journal),
                StandardCharsets.UTF_8);
        return transaction;
    }

    StructureResourceBundle importedBundle(
            StructureKey targetKey,
            StructureKey sourceKey,
            String content
    ) {
        return StructureResourceBundle.builder(targetKey)
                .source(StructureSource.of(StructureSource.Kind.DATAPACK, sourceKey))
                .backend(StructureBackend.IRIS_ASSEMBLY)
                .capability(StructureCapability.BLOCKS)
                .resource("objects/" + targetKey.path() + ".iob", content.getBytes(StandardCharsets.UTF_8))
                .textResource("structures/" + targetKey.path() + ".json", content)
                .build();
    }

    record LegacyStagingFixture(
            File root,
            File stagingRoot,
            File target,
            File source,
            DatapackIngestService.Entry desired,
            String sourceHash,
            VerifiedStagingInstall authorization
    ) {
    }
}
